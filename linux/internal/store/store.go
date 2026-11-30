package store

import (
	"database/sql"
	"fmt"
	"time"

	_ "modernc.org/sqlite"
)

// SyncEntry represents the last-known synced snapshot of a single file or directory.
type SyncEntry struct {
	FolderID    string
	RelPath     string
	DriveID     string
	IsDir       bool
	LocalMD5    string
	LocalMtime  int64
	LocalSize   int64
	RemoteMD5   string
	RemoteMtime int64
	SyncedAt    int64
}

// SyncEvent records a user-visible sync action (upload, download, delete, conflict, error).
type SyncEvent struct {
	ID        int64  `json:"id"`
	FolderID  string `json:"folder_id"`
	RelPath   string `json:"rel_path"`
	Action    string `json:"action"`
	Detail    string `json:"detail"`
	CreatedAt int64  `json:"created_at"`
}

// Store persists sync state and activity logs in SQLite.
type Store struct {
	db *sql.DB
}

// Open opens (or creates) the SQLite database at dbPath and ensures the schema exists.
func Open(dbPath string) (*Store, error) {
	db, err := sql.Open("sqlite", dbPath)
	if err != nil {
		return nil, fmt.Errorf("open sqlite: %w", err)
	}
	db.SetMaxOpenConns(1) // SQLite works best with a single writer connection.

	if _, err := db.Exec(`
		PRAGMA journal_mode = WAL;
		PRAGMA busy_timeout = 5000;

		CREATE TABLE IF NOT EXISTS sync_entries (
			folder_id    TEXT NOT NULL,
			rel_path     TEXT NOT NULL,
			drive_id     TEXT NOT NULL,
			is_dir       INTEGER NOT NULL DEFAULT 0,
			local_md5    TEXT NOT NULL DEFAULT '',
			local_mtime  INTEGER NOT NULL DEFAULT 0,
			local_size   INTEGER NOT NULL DEFAULT 0,
			remote_md5   TEXT NOT NULL DEFAULT '',
			remote_mtime INTEGER NOT NULL DEFAULT 0,
			synced_at    INTEGER NOT NULL DEFAULT 0,
			PRIMARY KEY (folder_id, rel_path)
		);

		CREATE TABLE IF NOT EXISTS sync_events (
			id         INTEGER PRIMARY KEY AUTOINCREMENT,
			folder_id  TEXT NOT NULL,
			rel_path   TEXT NOT NULL,
			action     TEXT NOT NULL,
			detail     TEXT NOT NULL DEFAULT '',
			created_at INTEGER NOT NULL
		);
	`); err != nil {
		_ = db.Close()
		return nil, fmt.Errorf("init schema: %w", err)
	}

	return &Store{db: db}, nil
}

// Close closes the underlying database connection.
func (s *Store) Close() error {
	return s.db.Close()
}

// GetEntries returns all synced entries for folderID keyed by normalized rel_path.
func (s *Store) GetEntries(folderID string) (map[string]SyncEntry, error) {
	rows, err := s.db.Query(`
		SELECT folder_id, rel_path, drive_id, is_dir, local_md5, local_mtime, local_size, remote_md5, remote_mtime, synced_at
		FROM sync_entries
		WHERE folder_id = ?
	`, folderID)
	if err != nil {
		return nil, fmt.Errorf("query sync_entries: %w", err)
	}
	defer rows.Close()

	result := make(map[string]SyncEntry)
	for rows.Next() {
		var e SyncEntry
		var isDir int
		if err := rows.Scan(
			&e.FolderID, &e.RelPath, &e.DriveID, &isDir,
			&e.LocalMD5, &e.LocalMtime, &e.LocalSize,
			&e.RemoteMD5, &e.RemoteMtime, &e.SyncedAt,
		); err != nil {
			return nil, fmt.Errorf("scan sync_entry: %w", err)
		}
		e.IsDir = isDir != 0
		result[e.RelPath] = e
	}
	return result, rows.Err()
}

// UpsertEntry inserts or updates a sync entry.
func (s *Store) UpsertEntry(e SyncEntry) error {
	if e.SyncedAt == 0 {
		e.SyncedAt = time.Now().Unix()
	}
	isDir := 0
	if e.IsDir {
		isDir = 1
	}
	_, err := s.db.Exec(`
		INSERT INTO sync_entries (
			folder_id, rel_path, drive_id, is_dir, local_md5, local_mtime, local_size, remote_md5, remote_mtime, synced_at
		) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
		ON CONFLICT(folder_id, rel_path) DO UPDATE SET
			drive_id     = excluded.drive_id,
			is_dir       = excluded.is_dir,
			local_md5    = excluded.local_md5,
			local_mtime  = excluded.local_mtime,
			local_size   = excluded.local_size,
			remote_md5   = excluded.remote_md5,
			remote_mtime = excluded.remote_mtime,
			synced_at    = excluded.synced_at
	`, e.FolderID, e.RelPath, e.DriveID, isDir, e.LocalMD5, e.LocalMtime, e.LocalSize, e.RemoteMD5, e.RemoteMtime, e.SyncedAt)
	return err
}

// DeleteEntry removes a single entry from sync_entries.
func (s *Store) DeleteEntry(folderID, relPath string) error {
	_, err := s.db.Exec(`DELETE FROM sync_entries WHERE folder_id = ? AND rel_path = ?`, folderID, relPath)
	return err
}

// DeleteFolder removes all sync entries for a removed folder pair.
func (s *Store) DeleteFolder(folderID string) error {
	_, err := s.db.Exec(`DELETE FROM sync_entries WHERE folder_id = ?`, folderID)
	return err
}

// CountEntries returns the number of tracked files (excluding directories) for a folder.
func (s *Store) CountEntries(folderID string) (int, error) {
	var count int
	err := s.db.QueryRow(`SELECT COUNT(*) FROM sync_entries WHERE folder_id = ? AND is_dir = 0`, folderID).Scan(&count)
	return count, err
}

// AddEvent appends a sync activity event and prunes old events beyond 500 rows.
func (s *Store) AddEvent(folderID, relPath, action, detail string) error {
	_, err := s.db.Exec(
		`INSERT INTO sync_events (folder_id, rel_path, action, detail, created_at) VALUES (?, ?, ?, ?, ?)`,
		folderID, relPath, action, detail, time.Now().Unix(),
	)
	if err != nil {
		return err
	}
	_, _ = s.db.Exec(`
		DELETE FROM sync_events WHERE id NOT IN (
			SELECT id FROM sync_events ORDER BY id DESC LIMIT 500
		)
	`)
	return nil
}

// ListEvents returns the most recent sync events (newest first).
func (s *Store) ListEvents(limit int) ([]SyncEvent, error) {
	if limit <= 0 {
		limit = 50
	}
	rows, err := s.db.Query(`
		SELECT id, folder_id, rel_path, action, detail, created_at
		FROM sync_events
		ORDER BY id DESC
		LIMIT ?
	`, limit)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	var events []SyncEvent
	for rows.Next() {
		var ev SyncEvent
		if err := rows.Scan(&ev.ID, &ev.FolderID, &ev.RelPath, &ev.Action, &ev.Detail, &ev.CreatedAt); err != nil {
			return nil, err
		}
		events = append(events, ev)
	}
	return events, rows.Err()
}
