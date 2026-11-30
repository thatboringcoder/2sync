package drive

import (
	"context"
	"io"
	"time"
)

const FolderMimeType = "application/vnd.google-apps.folder"

// RemoteFile represents a file or folder in Google Drive.
type RemoteFile struct {
	ID       string
	Name     string
	RelPath  string // Normalized POSIX relative path from the synced folder root.
	ParentID string
	IsDir    bool
	MD5      string
	Size     int64
	ModTime  int64 // Unix timestamp in seconds.
}

// Client abstracts Google Drive operations so the sync engine can run against
// both the real Google Drive v3 API and an in-memory mock in tests.
type Client interface {
	// EnsureFolderPath ensures a chain of nested folder names (e.g. ["2sync", "default"])
	// exists starting from Drive's "root" and returns the leaf folder's ID.
	EnsureFolderPath(ctx context.Context, parts []string) (string, error)

	// ListTree recursively lists all non-trashed files and subfolders under rootFolderID,
	// keyed by normalized POSIX relative path (e.g. "notes/todo.md").
	ListTree(ctx context.Context, rootFolderID string) (map[string]RemoteFile, error)

	// CreateFolder creates a subfolder inside parentID.
	CreateFolder(ctx context.Context, parentID, name string) (RemoteFile, error)

	// UploadFile creates a new file (if existingID == "") or updates an existing file in-place.
	UploadFile(ctx context.Context, parentID, name, existingID string, r io.Reader, modTime time.Time) (RemoteFile, error)

	// DownloadFile downloads a file's raw contents into w.
	DownloadFile(ctx context.Context, fileID string, w io.Writer) error

	// TrashFile moves a file or folder to Google Drive Trash (recoverable).
	TrashFile(ctx context.Context, fileID string) error
}
