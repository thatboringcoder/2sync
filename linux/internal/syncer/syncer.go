package syncer

import (
	"context"
	"crypto/md5"
	"encoding/hex"
	"fmt"
	"io"
	"os"
	"path"
	"path/filepath"
	"sort"
	"strings"
	"time"

	"github.com/thatboringcoder/2sync/linux/internal/config"
	"github.com/thatboringcoder/2sync/linux/internal/drive"
	"github.com/thatboringcoder/2sync/linux/internal/store"
)

// SyncResult summarizes the actions performed during a single folder sync pass.
type SyncResult struct {
	FolderID      string        `json:"folder_id"`
	Uploaded      int           `json:"uploaded"`
	Downloaded    int           `json:"downloaded"`
	DeletedLocal  int           `json:"deleted_local"`
	TrashedRemote int           `json:"trashed_remote"`
	Conflicts     int           `json:"conflicts"`
	Errors        []string      `json:"errors,omitempty"`
	Duration      time.Duration `json:"duration_ms"`
}

type localFile struct {
	RelPath string
	AbsPath string
	IsDir   bool
	Size    int64
	ModTime int64
	MD5     string
}

// Engine executes the 3-way sync algorithm directly in-place on local folders
// (no duplicate local copies are ever created).
type Engine struct {
	drive      drive.Client
	store      *store.Store
	deviceName string
	driveRoot  string
}

// New creates a new 3-way sync Engine.
func New(driveClient drive.Client, st *store.Store, deviceName, driveRoot string) *Engine {
	if deviceName == "" {
		deviceName = "linux"
	}
	if driveRoot == "" {
		driveRoot = "2sync"
	}
	return &Engine{
		drive:      driveClient,
		store:      st,
		deviceName: deviceName,
		driveRoot:  driveRoot,
	}
}

// SyncFolder performs one full 3-way sync pass for folderCfg in-place.
// It returns the updated DriveFolderID (if newly resolved) along with SyncResult.
func (e *Engine) SyncFolder(ctx context.Context, folderCfg *config.FolderConfig) (SyncResult, error) {
	start := time.Now()
	res := SyncResult{FolderID: folderCfg.ID}

	root, err := os.Lstat(folderCfg.LocalPath)
	if err != nil || !root.IsDir() {
		return res, fmt.Errorf("waiting for local folder %q to return", folderCfg.LocalPath)
	}

	// Ensure remote root folder exists: My Drive/<driveRoot>/<driveFolderName>
	driveFolderID := folderCfg.DriveFolderID
	if driveFolderID == "" {
		var err error
		driveFolderID, err = e.drive.EnsureFolderPath(ctx, []string{e.driveRoot, folderCfg.DriveFolderName})
		if err != nil {
			return res, fmt.Errorf("ensure drive folder: %w", err)
		}
		folderCfg.DriveFolderID = driveFolderID
	}

	// 1. Load Base snapshot from SQLite.
	baseMap, err := e.store.GetEntries(folderCfg.ID)
	if err != nil {
		return res, fmt.Errorf("load base state: %w", err)
	}

	// 2. Scan Local filesystem in-place (reusing Base MD5 when size+mtime match).
	matcher := LoadIgnoreMatcher(folderCfg.LocalPath)
	localMap, err := scanLocal(folderCfg.LocalPath, baseMap, matcher)
	if err != nil {
		return res, fmt.Errorf("scan local %q: %w", folderCfg.LocalPath, err)
	}

	// 3. List Remote Drive tree.
	rawRemote, err := e.drive.ListTree(ctx, driveFolderID)
	if err != nil {
		return res, fmt.Errorf("list remote tree: %w", err)
	}
	remoteMap := make(map[string]drive.RemoteFile, len(rawRemote))
	for rel, rf := range rawRemote {
		if matcher.ShouldIgnore(rel) {
			continue
		}
		remoteMap[rel] = rf
	}

	// Track known remote directory IDs by relPath ("" => root folder).
	dirIDs := map[string]string{"": driveFolderID}
	for rel, rf := range remoteMap {
		if rf.IsDir {
			dirIDs[rel] = rf.ID
		}
	}

	// Collect all paths across Base ∪ Local ∪ Remote.
	pathSet := make(map[string]struct{})
	for p := range baseMap {
		pathSet[p] = struct{}{}
	}
	for p := range localMap {
		pathSet[p] = struct{}{}
	}
	for p := range remoteMap {
		pathSet[p] = struct{}{}
	}

	allPaths := make([]string, 0, len(pathSet))
	for p := range pathSet {
		if matcher.ShouldIgnore(p) {
			continue
		}
		if !filepath.IsLocal(p) || path.Clean(p) != p || p == "." {
			return res, fmt.Errorf("invalid sync path %q", p)
		}
		// Never follow a local symlink in a path supplied by Drive.
		if _, ok := localMap[p]; !ok {
			for part := p; part != "."; part = path.Dir(part) {
				if _, ok := localMap[part]; ok {
					break
				}
				info, err := os.Lstat(filepath.Join(folderCfg.LocalPath, part))
				if err == nil && (info.Mode()&os.ModeSymlink != 0 || !info.Mode().IsRegular() && !info.IsDir()) {
					return res, fmt.Errorf("unsafe local path %q", part)
				}
				if err != nil && !os.IsNotExist(err) {
					return res, err
				}
			}
		}
		allPaths = append(allPaths, p)
	}
	current, err := os.Lstat(folderCfg.LocalPath)
	if err != nil || !os.SameFile(root, current) {
		return res, fmt.Errorf("local folder changed during scan")
	}
	// Process parents before children (shorter depth first, then alphabetical).
	sort.Slice(allPaths, func(i, j int) bool {
		di := strings.Count(allPaths[i], "/")
		dj := strings.Count(allPaths[j], "/")
		if di != dj {
			return di < dj
		}
		return allPaths[i] < allPaths[j]
	})

	// Track deleted directories so we can clean them up bottom-up at the end.
	var localDirsToDelete []string
	var remoteDirsToTrash []struct {
		rel string
		id  string
	}

	for _, rel := range allPaths {
		if ctx.Err() != nil {
			res.Duration = time.Since(start)
			return res, ctx.Err()
		}

		base, inBase := baseMap[rel]
		loc, inLocal := localMap[rel]
		rem, inRemote := remoteMap[rel]

		// Handle directories separately from regular files.
		isDir := (inLocal && loc.IsDir) || (inRemote && rem.IsDir) || (inBase && base.IsDir)
		if isDir {
			if inLocal && !inRemote {
				if inBase {
					// Deleted remotely -> schedule local dir delete (if empty after files synced).
					localDirsToDelete = append(localDirsToDelete, rel)
				} else {
					// New local dir -> create on Drive.
					id, err := e.ensureRemoteDir(ctx, rel, dirIDs)
					if err != nil {
						res.Errors = append(res.Errors, fmt.Sprintf("mkdir remote %s: %v", rel, err))
						continue
					}
					_ = e.store.UpsertEntry(store.SyncEntry{
						FolderID: folderCfg.ID, RelPath: rel, DriveID: id, IsDir: true,
					})
				}
			} else if !inLocal && inRemote {
				if inBase {
					// Deleted locally -> schedule remote dir trash.
					remoteDirsToTrash = append(remoteDirsToTrash, struct{ rel, id string }{rel, rem.ID})
				} else {
					// New remote dir -> create locally.
					abs := filepath.Join(folderCfg.LocalPath, filepath.FromSlash(rel))
					if err := os.MkdirAll(abs, 0o755); err != nil {
						res.Errors = append(res.Errors, fmt.Sprintf("mkdir local %s: %v", rel, err))
						continue
					}
					_ = e.store.UpsertEntry(store.SyncEntry{
						FolderID: folderCfg.ID, RelPath: rel, DriveID: rem.ID, IsDir: true,
					})
				}
			} else if inLocal && inRemote {
				dirIDs[rel] = rem.ID
				if !inBase || base.DriveID != rem.ID {
					_ = e.store.UpsertEntry(store.SyncEntry{
						FolderID: folderCfg.ID, RelPath: rel, DriveID: rem.ID, IsDir: true,
					})
				}
			} else {
				// Deleted on both sides.
				_ = e.store.DeleteEntry(folderCfg.ID, rel)
			}
			continue
		}

		// Regular file 3-way diff.
		switch {
		case !inBase && inLocal && !inRemote:
			// New local file -> Upload.
			if err := e.uploadFile(ctx, folderCfg, rel, loc, "", dirIDs); err != nil {
				res.Errors = append(res.Errors, fmt.Sprintf("upload %s: %v", rel, err))
			} else {
				res.Uploaded++
				_ = e.store.AddEvent(folderCfg.ID, rel, "upload", "Uploaded new file")
			}

		case !inBase && !inLocal && inRemote:
			// New remote file -> Download.
			if err := e.downloadFile(ctx, folderCfg, rel, rem); err != nil {
				res.Errors = append(res.Errors, fmt.Sprintf("download %s: %v", rel, err))
			} else {
				res.Downloaded++
				_ = e.store.AddEvent(folderCfg.ID, rel, "download", "Downloaded new file")
			}

		case !inBase && inLocal && inRemote:
			if loc.MD5 == rem.MD5 {
				// Identical content on both sides -> Adopt without transfer.
				_ = e.store.UpsertEntry(store.SyncEntry{
					FolderID: folderCfg.ID, RelPath: rel, DriveID: rem.ID,
					LocalMD5: loc.MD5, LocalMtime: loc.ModTime, LocalSize: loc.Size,
					RemoteMD5: rem.MD5, RemoteMtime: rem.ModTime,
				})
			} else {
				// Both exist with different content -> Conflict (keep both).
				if err := e.resolveConflict(ctx, folderCfg, rel, loc, rem, dirIDs); err != nil {
					res.Errors = append(res.Errors, fmt.Sprintf("conflict %s: %v", rel, err))
				} else {
					res.Conflicts++
					res.Downloaded++
					res.Uploaded++
				}
			}

		case inBase && inLocal && inRemote:
			localChanged := loc.MD5 != base.LocalMD5
			remoteChanged := rem.MD5 != base.RemoteMD5

			switch {
			case !localChanged && !remoteChanged:
				// No-op.
			case localChanged && !remoteChanged:
				// Local edited -> Upload update in-place.
				if err := e.uploadFile(ctx, folderCfg, rel, loc, rem.ID, dirIDs); err != nil {
					res.Errors = append(res.Errors, fmt.Sprintf("upload %s: %v", rel, err))
				} else {
					res.Uploaded++
					_ = e.store.AddEvent(folderCfg.ID, rel, "upload", "Uploaded updated file")
				}
			case !localChanged && remoteChanged:
				// Remote edited -> Download update atomically.
				if err := e.downloadFile(ctx, folderCfg, rel, rem); err != nil {
					res.Errors = append(res.Errors, fmt.Sprintf("download %s: %v", rel, err))
				} else {
					res.Downloaded++
					_ = e.store.AddEvent(folderCfg.ID, rel, "download", "Downloaded updated file")
				}
			case localChanged && remoteChanged:
				if loc.MD5 == rem.MD5 {
					// Both converged to the exact same bytes -> Adopt.
					_ = e.store.UpsertEntry(store.SyncEntry{
						FolderID: folderCfg.ID, RelPath: rel, DriveID: rem.ID,
						LocalMD5: loc.MD5, LocalMtime: loc.ModTime, LocalSize: loc.Size,
						RemoteMD5: rem.MD5, RemoteMtime: rem.ModTime,
					})
				} else {
					// True conflict -> Keep both versions!
					if err := e.resolveConflict(ctx, folderCfg, rel, loc, rem, dirIDs); err != nil {
						res.Errors = append(res.Errors, fmt.Sprintf("conflict %s: %v", rel, err))
					} else {
						res.Conflicts++
						res.Downloaded++
						res.Uploaded++
					}
				}
			}

		case inBase && !inLocal && inRemote:
			remoteChanged := rem.MD5 != base.RemoteMD5
			if remoteChanged {
				// Edit wins over delete -> Download remote version.
				if err := e.downloadFile(ctx, folderCfg, rel, rem); err != nil {
					res.Errors = append(res.Errors, fmt.Sprintf("download %s: %v", rel, err))
				} else {
					res.Downloaded++
					_ = e.store.AddEvent(folderCfg.ID, rel, "download", "Restored remotely edited file")
				}
			} else {
				// Deleted locally -> Move remote to Trash (recoverable).
				if err := e.drive.TrashFile(ctx, rem.ID); err != nil {
					res.Errors = append(res.Errors, fmt.Sprintf("trash remote %s: %v", rel, err))
				} else {
					_ = e.store.DeleteEntry(folderCfg.ID, rel)
					res.TrashedRemote++
					_ = e.store.AddEvent(folderCfg.ID, rel, "trash_remote", "Moved to Google Drive Trash")
				}
			}

		case inBase && inLocal && !inRemote:
			localChanged := loc.MD5 != base.LocalMD5
			if localChanged {
				// Edit wins over delete -> Re-upload local version.
				if err := e.uploadFile(ctx, folderCfg, rel, loc, "", dirIDs); err != nil {
					res.Errors = append(res.Errors, fmt.Sprintf("upload %s: %v", rel, err))
				} else {
					res.Uploaded++
					_ = e.store.AddEvent(folderCfg.ID, rel, "upload", "Re-uploaded locally edited file")
				}
			} else {
				// Deleted remotely -> Delete locally.
				abs := filepath.Join(folderCfg.LocalPath, filepath.FromSlash(rel))
				if err := os.Remove(abs); err != nil && !os.IsNotExist(err) {
					res.Errors = append(res.Errors, fmt.Sprintf("delete local %s: %v", rel, err))
				} else {
					_ = e.store.DeleteEntry(folderCfg.ID, rel)
					res.DeletedLocal++
					_ = e.store.AddEvent(folderCfg.ID, rel, "delete_local", "Deleted locally (removed on Drive)")
				}
			}

		case inBase && !inLocal && !inRemote:
			// Deleted on both sides -> Prune from Base.
			_ = e.store.DeleteEntry(folderCfg.ID, rel)
		}
	}

	// Clean up deleted directories deepest-first.
	sort.Slice(localDirsToDelete, func(i, j int) bool {
		return strings.Count(localDirsToDelete[i], "/") > strings.Count(localDirsToDelete[j], "/")
	})
	for _, rel := range localDirsToDelete {
		abs := filepath.Join(folderCfg.LocalPath, filepath.FromSlash(rel))
		if err := os.Remove(abs); err == nil || os.IsNotExist(err) {
			_ = e.store.DeleteEntry(folderCfg.ID, rel)
		}
	}

	sort.Slice(remoteDirsToTrash, func(i, j int) bool {
		return strings.Count(remoteDirsToTrash[i].rel, "/") > strings.Count(remoteDirsToTrash[j].rel, "/")
	})
	for _, d := range remoteDirsToTrash {
		if err := e.drive.TrashFile(ctx, d.id); err == nil {
			_ = e.store.DeleteEntry(folderCfg.ID, d.rel)
		}
	}

	res.Duration = time.Since(start)
	return res, nil
}

func (e *Engine) ensureRemoteDir(ctx context.Context, relDir string, dirIDs map[string]string) (string, error) {
	if relDir == "" || relDir == "." {
		return dirIDs[""], nil
	}
	if id, ok := dirIDs[relDir]; ok {
		return id, nil
	}
	parentRel := path.Dir(relDir)
	if parentRel == "." {
		parentRel = ""
	}
	parentID, err := e.ensureRemoteDir(ctx, parentRel, dirIDs)
	if err != nil {
		return "", err
	}
	created, err := e.drive.CreateFolder(ctx, parentID, path.Base(relDir))
	if err != nil {
		return "", err
	}
	dirIDs[relDir] = created.ID
	return created.ID, nil
}

func (e *Engine) uploadFile(ctx context.Context, folderCfg *config.FolderConfig, rel string, loc localFile, existingID string, dirIDs map[string]string) error {
	parentRel := path.Dir(rel)
	if parentRel == "." {
		parentRel = ""
	}
	parentID, err := e.ensureRemoteDir(ctx, parentRel, dirIDs)
	if err != nil {
		return err
	}

	f, err := os.Open(loc.AbsPath)
	if err != nil {
		return err
	}
	defer f.Close()

	rf, err := e.drive.UploadFile(ctx, parentID, path.Base(rel), existingID, f, time.Unix(0, loc.ModTime))
	if err != nil {
		return err
	}

	return e.store.UpsertEntry(store.SyncEntry{
		FolderID:    folderCfg.ID,
		RelPath:     rel,
		DriveID:     rf.ID,
		IsDir:       false,
		LocalMD5:    loc.MD5,
		LocalMtime:  loc.ModTime,
		LocalSize:   loc.Size,
		RemoteMD5:   rf.MD5,
		RemoteMtime: rf.ModTime,
	})
}

func (e *Engine) downloadFile(ctx context.Context, folderCfg *config.FolderConfig, rel string, rem drive.RemoteFile) error {
	abs := filepath.Join(folderCfg.LocalPath, filepath.FromSlash(rel))
	dir := filepath.Dir(abs)
	if err := os.MkdirAll(dir, 0o755); err != nil {
		return err
	}

	// Write to a temporary file in the same directory and atomically rename.
	tmpFile, err := os.CreateTemp(dir, ".2sync.tmp.*")
	if err != nil {
		return err
	}
	tmpPath := tmpFile.Name()
	cleanup := true
	defer func() {
		if cleanup {
			_ = os.Remove(tmpPath)
		}
	}()

	h := md5.New()
	mw := io.MultiWriter(tmpFile, h)
	if err := e.drive.DownloadFile(ctx, rem.ID, mw); err != nil {
		_ = tmpFile.Close()
		return err
	}
	if err := tmpFile.Close(); err != nil {
		return err
	}

	if rem.ModTime > 0 {
		t := time.Unix(rem.ModTime, 0)
		_ = os.Chtimes(tmpPath, t, t)
	}

	if err := os.Rename(tmpPath, abs); err != nil {
		return err
	}
	cleanup = false

	info, err := os.Stat(abs)
	if err != nil {
		return err
	}
	localMD5 := hex.EncodeToString(h.Sum(nil))

	return e.store.UpsertEntry(store.SyncEntry{
		FolderID:    folderCfg.ID,
		RelPath:     rel,
		DriveID:     rem.ID,
		IsDir:       false,
		LocalMD5:    localMD5,
		LocalMtime:  info.ModTime().UnixNano(),
		LocalSize:   info.Size(),
		RemoteMD5:   rem.MD5,
		RemoteMtime: rem.ModTime,
	})
}

func (e *Engine) resolveConflict(ctx context.Context, folderCfg *config.FolderConfig, rel string, loc localFile, rem drive.RemoteFile, dirIDs map[string]string) error {
	// 1. Rename local file to <stem>.conflict-<device>-<timestamp><ext>.
	ext := path.Ext(rel)
	stem := strings.TrimSuffix(rel, ext)
	stamp := time.Now().UTC().Format("20060102-150405")
	conflictRel := fmt.Sprintf("%s.conflict-%s-%s%s", stem, e.deviceName, stamp, ext)
	conflictAbs := filepath.Join(folderCfg.LocalPath, filepath.FromSlash(conflictRel))

	if err := os.Rename(loc.AbsPath, conflictAbs); err != nil {
		return fmt.Errorf("rename conflict copy: %w", err)
	}

	// 2. Download remote version to original path.
	if err := e.downloadFile(ctx, folderCfg, rel, rem); err != nil {
		return fmt.Errorf("download remote during conflict: %w", err)
	}

	// 3. Upload renamed conflict copy to Drive so both devices can see both versions.
	conflictLoc := loc
	conflictLoc.RelPath = conflictRel
	conflictLoc.AbsPath = conflictAbs
	if err := e.uploadFile(ctx, folderCfg, conflictRel, conflictLoc, "", dirIDs); err != nil {
		return fmt.Errorf("upload conflict copy: %w", err)
	}

	_ = e.store.AddEvent(folderCfg.ID, rel, "conflict", fmt.Sprintf("Saved local copy as %s", conflictRel))
	return nil
}

func scanLocal(root string, baseMap map[string]store.SyncEntry, matcher *IgnoreMatcher) (map[string]localFile, error) {
	result := make(map[string]localFile)
	err := filepath.WalkDir(root, func(p string, d os.DirEntry, err error) error {
		if err != nil {
			return err
		}
		if p == root {
			return nil
		}
		// Skip symlinks to prevent cycles.
		if d.Type()&os.ModeSymlink != 0 {
			return nil
		}

		relOS, err := filepath.Rel(root, p)
		if err != nil {
			return err
		}
		rel := filepath.ToSlash(relOS)

		if matcher.ShouldIgnore(rel) {
			if d.IsDir() {
				return filepath.SkipDir
			}
			return nil
		}

		info, err := d.Info()
		if err != nil {
			return err
		}

		if d.IsDir() {
			result[rel] = localFile{
				RelPath: rel,
				AbsPath: p,
				IsDir:   true,
				ModTime: info.ModTime().UnixNano(),
			}
			return nil
		}

		if !info.Mode().IsRegular() {
			return nil
		}
		// Fast path: reuse cached MD5 if size and mtime match Base snapshot.
		var sum string
		if base, ok := baseMap[rel]; ok && !base.IsDir &&
			base.LocalSize == info.Size() && base.LocalMtime == info.ModTime().UnixNano() && base.LocalMD5 != "" {
			sum = base.LocalMD5
		} else {
			sum, err = hashFileMD5(p)
			if err != nil {
				return fmt.Errorf("hash %s: %w", rel, err)
			}
		}

		result[rel] = localFile{
			RelPath: rel,
			AbsPath: p,
			IsDir:   false,
			Size:    info.Size(),
			ModTime: info.ModTime().UnixNano(),
			MD5:     sum,
		}
		return nil
	})
	return result, err
}

func hashFileMD5(p string) (string, error) {
	f, err := os.Open(p)
	if err != nil {
		return "", err
	}
	defer f.Close()
	h := md5.New()
	if _, err := io.Copy(h, f); err != nil {
		return "", err
	}
	return hex.EncodeToString(h.Sum(nil)), nil
}
