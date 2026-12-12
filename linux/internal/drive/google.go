package drive

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"os"
	"path"
	"strings"
	"time"

	"golang.org/x/oauth2"
	"golang.org/x/oauth2/google"
	gdrive "google.golang.org/api/drive/v3"
	"google.golang.org/api/option"
)

// LoadOAuthConfig reads Google Desktop OAuth credentials from credentialsPath
// and configures the Drive scope + loopback redirect URL.
func LoadOAuthConfig(credentialsPath, redirectURL string) (*oauth2.Config, error) {
	b, err := os.ReadFile(credentialsPath)
	if err != nil {
		return nil, fmt.Errorf("read credentials.json: %w", err)
	}
	cfg, err := google.ConfigFromJSON(b, gdrive.DriveScope)
	if err != nil {
		return nil, fmt.Errorf("parse credentials.json: %w", err)
	}
	if redirectURL != "" {
		cfg.RedirectURL = redirectURL
	}
	return cfg, nil
}

// SaveToken persists an OAuth2 token atomically with 0600 permissions.
func SaveToken(tokenPath string, tok *oauth2.Token) error {
	data, err := json.MarshalIndent(tok, "", "  ")
	if err != nil {
		return err
	}
	tmp := tokenPath + ".tmp"
	if err := os.WriteFile(tmp, data, 0o600); err != nil {
		return err
	}
	return os.Rename(tmp, tokenPath)
}

// LoadToken reads a persisted OAuth2 token from tokenPath.
func LoadToken(tokenPath string) (*oauth2.Token, error) {
	data, err := os.ReadFile(tokenPath)
	if err != nil {
		return nil, err
	}
	var tok oauth2.Token
	if err := json.Unmarshal(data, &tok); err != nil {
		return nil, err
	}
	return &tok, nil
}

// GoogleClient implements Client using the official Google Drive v3 API.
type GoogleClient struct {
	svc *gdrive.Service
}

// NewGoogleClient constructs a GoogleClient from an OAuth2 config and saved token.
func NewGoogleClient(ctx context.Context, oauthCfg *oauth2.Config, tok *oauth2.Token, tokenPath string) (*GoogleClient, error) {
	ts := oauthCfg.TokenSource(ctx, tok)
	// Wrap token source to auto-save refreshed tokens.
	savingTS := &persistingTokenSource{
		base:      ts,
		tokenPath: tokenPath,
		lastToken: tok.AccessToken,
	}
	svc, err := gdrive.NewService(ctx, option.WithTokenSource(savingTS))
	if err != nil {
		return nil, fmt.Errorf("create drive service: %w", err)
	}
	return &GoogleClient{svc: svc}, nil
}

type persistingTokenSource struct {
	base      oauth2.TokenSource
	tokenPath string
	lastToken string
}

func (p *persistingTokenSource) Token() (*oauth2.Token, error) {
	tok, err := p.base.Token()
	if err != nil {
		return nil, err
	}
	if p.tokenPath != "" && tok.AccessToken != p.lastToken {
		p.lastToken = tok.AccessToken
		_ = SaveToken(p.tokenPath, tok)
	}
	return tok, nil
}

func escapeQuery(s string) string {
	return strings.ReplaceAll(strings.ReplaceAll(s, `\`, `\\`), `'`, `\'`)
}

// EnsureFolderPath finds or creates each folder segment starting at "root".
func (g *GoogleClient) EnsureFolderPath(ctx context.Context, parts []string) (string, error) {
	parentID := "root"
	for _, name := range parts {
		if name == "" {
			continue
		}
		q := fmt.Sprintf("name = '%s' and '%s' in parents and mimeType = '%s' and trashed = false",
			escapeQuery(name), parentID, FolderMimeType)
		res, err := g.svc.Files.List().Context(ctx).
			Q(q).
			Fields("files(id, name)").
			PageSize(1).
			Do()
		if err != nil {
			return "", fmt.Errorf("find folder %q: %w", name, err)
		}
		if len(res.Files) > 0 {
			parentID = res.Files[0].Id
			continue
		}
		created, err := g.CreateFolder(ctx, parentID, name)
		if err != nil {
			return "", fmt.Errorf("create folder %q: %w", name, err)
		}
		parentID = created.ID
	}
	return parentID, nil
}

// ListTree recursively lists all non-trashed files and subfolders under rootFolderID.
func (g *GoogleClient) ListTree(ctx context.Context, rootFolderID string) (map[string]RemoteFile, error) {
	root, err := g.svc.Files.Get(rootFolderID).Context(ctx).Fields("trashed,mimeType").Do()
	if err != nil {
		return nil, err
	}
	if root.Trashed || root.MimeType != FolderMimeType {
		return nil, fmt.Errorf("Drive folder unavailable")
	}
	result := make(map[string]RemoteFile)
	if err := g.listChildren(ctx, rootFolderID, "", result); err != nil {
		return nil, err
	}
	return result, nil
}

func (g *GoogleClient) listChildren(ctx context.Context, parentID, prefix string, out map[string]RemoteFile) error {
	pageToken := ""
	for {
		q := fmt.Sprintf("'%s' in parents and trashed = false", parentID)
		call := g.svc.Files.List().Context(ctx).
			Q(q).
			Fields("nextPageToken, files(id, name, mimeType, md5Checksum, size, modifiedTime, parents)").
			PageSize(1000)
		if pageToken != "" {
			call = call.PageToken(pageToken)
		}
		res, err := call.Do()
		if err != nil {
			return fmt.Errorf("list children of %s: %w", parentID, err)
		}

		for _, f := range res.Files {
			isDir := f.MimeType == FolderMimeType
			// Skip native Google Workspace documents (Google Docs/Sheets/Slides have no md5Checksum).
			if !isDir && strings.HasPrefix(f.MimeType, "application/vnd.google-apps.") {
				continue
			}

			if f.Name == "" || f.Name == "." || f.Name == ".." || strings.Contains(f.Name, "/") {
				return fmt.Errorf("unsupported Drive name %q", f.Name)
			}
			rel := f.Name
			if prefix != "" {
				rel = path.Join(prefix, f.Name)
			}

			if _, ok := out[rel]; ok {
				return fmt.Errorf("duplicate Drive path %q", rel)
			}
			var modUnix int64
			if t, err := time.Parse(time.RFC3339, f.ModifiedTime); err == nil {
				modUnix = t.Unix()
			}

			rf := RemoteFile{
				ID:       f.Id,
				Name:     f.Name,
				RelPath:  rel,
				ParentID: parentID,
				IsDir:    isDir,
				MD5:      f.Md5Checksum,
				Size:     f.Size,
				ModTime:  modUnix,
			}
			out[rel] = rf

			if isDir {
				if err := g.listChildren(ctx, f.Id, rel, out); err != nil {
					return err
				}
			}
		}

		pageToken = res.NextPageToken
		if pageToken == "" {
			break
		}
	}
	return nil
}

// CreateFolder creates a subfolder inside parentID.
func (g *GoogleClient) CreateFolder(ctx context.Context, parentID, name string) (RemoteFile, error) {
	f, err := g.svc.Files.Create(&gdrive.File{
		Name:     name,
		MimeType: FolderMimeType,
		Parents:  []string{parentID},
	}).Context(ctx).Fields("id, name, modifiedTime").Do()
	if err != nil {
		return RemoteFile{}, fmt.Errorf("create drive folder %q: %w", name, err)
	}
	var modUnix int64
	if t, err := time.Parse(time.RFC3339, f.ModifiedTime); err == nil {
		modUnix = t.Unix()
	}
	return RemoteFile{
		ID:       f.Id,
		Name:     f.Name,
		ParentID: parentID,
		IsDir:    true,
		ModTime:  modUnix,
	}, nil
}

// UploadFile creates a new file or updates an existing file in-place on Google Drive.
func (g *GoogleClient) UploadFile(ctx context.Context, parentID, name, existingID string, r io.Reader, modTime time.Time) (RemoteFile, error) {
	meta := &gdrive.File{
		ModifiedTime: modTime.UTC().Format(time.RFC3339),
	}

	var f *gdrive.File
	var err error
	if existingID != "" {
		f, err = g.svc.Files.Update(existingID, meta).
			Context(ctx).
			Media(r).
			Fields("id, name, md5Checksum, size, modifiedTime").
			Do()
	} else {
		meta.Name = name
		meta.Parents = []string{parentID}
		f, err = g.svc.Files.Create(meta).
			Context(ctx).
			Media(r).
			Fields("id, name, md5Checksum, size, modifiedTime").
			Do()
	}
	if err != nil {
		return RemoteFile{}, fmt.Errorf("upload %q: %w", name, err)
	}

	var modUnix int64
	if t, err := time.Parse(time.RFC3339, f.ModifiedTime); err == nil {
		modUnix = t.Unix()
	}
	return RemoteFile{
		ID:       f.Id,
		Name:     f.Name,
		ParentID: parentID,
		IsDir:    false,
		MD5:      f.Md5Checksum,
		Size:     f.Size,
		ModTime:  modUnix,
	}, nil
}

// DownloadFile downloads a file's raw contents into w.
func (g *GoogleClient) DownloadFile(ctx context.Context, fileID string, w io.Writer) error {
	resp, err := g.svc.Files.Get(fileID).Context(ctx).Download()
	if err != nil {
		return fmt.Errorf("download file %s: %w", fileID, err)
	}
	defer resp.Body.Close()
	_, err = io.Copy(w, resp.Body)
	return err
}

// TrashFile moves a file or folder to Google Drive Trash.
func (g *GoogleClient) TrashFile(ctx context.Context, fileID string) error {
	_, err := g.svc.Files.Update(fileID, &gdrive.File{Trashed: true}).
		Context(ctx).
		Fields("id, trashed").
		Do()
	if err != nil {
		return fmt.Errorf("trash file %s: %w", fileID, err)
	}
	return nil
}
