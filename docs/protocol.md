# Miralier Sync Protocol Specification

This document defines the shared sync protocol implemented by both the **Linux (Go)** and **Android (Kotlin)** clients so they can safely sync through the same Google Drive folder without stepping on each other.

---

## 1. Google Drive Folder Layout

All synced folders live under a single top-level folder in the user's Google Drive:

```text
My Drive/
└── 2sync/
    ├── Notes/            # Paired with the local folders you selected
    │   ├── notes.md
    │   └── books/
    │       └── guide.pdf
    └── <custom-folder>/  # Any additional synced folders added by the user
```

- Files are stored as **plain Google Drive files** with standard MIME types so users can inspect, preview, or edit them directly on Google Drive web/mobile.
- Folders are standard Google Drive folders (`application/vnd.google-apps.folder`).
- Native Google Docs/Sheets/Slides (which have no `md5Checksum` and cannot be downloaded raw without export) are **ignored** by Miralier.

---

## 2. Local Sync State (Base Snapshot)

Each device maintains a local SQLite database with a `sync_entries` table keyed by folder pair and relative path:

| Column | Type | Description |
| :--- | :--- | :--- |
| `folder_id` | TEXT | Local folder pair ID (e.g. `default`) |
| `rel_path` | TEXT | POSIX-style relative path using `/` separators (e.g. `books/guide.pdf`) |
| `drive_id` | TEXT | Google Drive file ID |
| `is_dir` | BOOL | `true` for directories, `false` for regular files |
| `local_md5` | TEXT | Hex MD5 hash of the file at last sync (empty for directories) |
| `local_mtime` | INT64 | Unix timestamp (seconds) of local file at last sync |
| `local_size` | INT64 | File size in bytes at last sync |
| `remote_md5` | TEXT | Drive `md5Checksum` at last sync |
| `remote_mtime` | INT64 | Drive `modifiedTime` (Unix seconds) at last sync |
| `synced_at` | INT64 | Unix timestamp of last successful sync |

---

## 3. Path Normalization & Ignore Rules

- All relative paths are normalized to **forward slashes (`/`)** with no leading or trailing slash.
- Paths are UTF-8 NFC normalized.
- The following files/directories are **always ignored**:
  - `.git`, `.2sync`, `.DS_Store`, `Thumbs.db`, `desktop.ini`
  - Temporary/partial files: `*.tmp`, `*.part`, `*.swp`, `*.swo`, `*~`, `.~lock.*`
  - Symlinks (skipped to prevent cycles and cross-device path issues)
- Linux also reads glob patterns from a `.2syncignore` file in the linked folder. Android uses the built-in exclusions only.

---

## 4. Three-Way Sync Algorithm

On each sync pass for a folder pair, the client builds three maps keyed by `rel_path`:

- **`Base`**: Last-known synced state from local SQLite DB.
- **`Local`**: Current files on local disk (with fast-path MD5: if `size` and `mtime` match `Base`, reuse `Base.local_md5` without re-reading the file).
- **`Remote`**: Current non-trashed files under the Drive folder.

For every `rel_path` in `Base ∪ Local ∪ Remote`:

| In Base? | Local state | Remote state | Action |
| :--- | :--- | :--- | :--- |
| No | Exists | Missing | **Upload** local file to Drive |
| No | Missing | Exists | **Download** remote file to local |
| No | Exists | Exists (same MD5) | **Adopt** (record in Base, no transfer) |
| No | Exists | Exists (diff MD5) | **Conflict** (keep both) |
| Yes | Unchanged | Unchanged | **No-op** |
| Yes | Modified | Unchanged | **Upload** local file (update Drive file in-place) |
| Yes | Unchanged | Modified | **Download** remote file (atomic replace local) |
| Yes | Modified | Modified (same MD5) | **Adopt** (update Base metadata, no transfer) |
| Yes | Modified | Modified (diff MD5) | **Conflict** (keep both) |
| Yes | Deleted | Unchanged | **Trash remote** (move to Drive Trash, remove from Base) |
| Yes | Unchanged | Deleted | **Delete local** (remove from disk & Base) |
| Yes | Deleted | Modified | **Download** remote file (edit wins over delete) |
| Yes | Modified | Deleted | **Upload** local file (edit wins over delete) |
| Yes | Deleted | Deleted | **Prune** entry from Base |

### Atomic Local Writes
Downloads are always written to a temporary file (`<dir>/.2sync.tmp.<random>`) and atomically renamed into place so neither the user nor the file watcher ever sees a half-written file.

### Safe Remote Deletes
When a file is deleted locally, Miralier moves the remote file to **Google Drive Trash** (`trashed = true`) rather than permanently deleting it, so accidental deletions can always be recovered from Google Drive Trash.

---

## 5. Conflict Resolution

Miralier **never silently overwrites data**. When both local and remote changed with different MD5 hashes:

1. Rename the local file to:
   ```text
   <stem>.conflict-<device-name>-<YYYYMMDD-HHMMSS><ext>
   ```
   Example: `notes.md` → `notes.conflict-linux-20261130-143022.md`
2. Download the remote version to the original path (`notes.md`).
3. Upload the renamed conflict copy to Drive so both devices can see both versions and merge at their leisure.
4. Record the conflict event in the sync log so the UI highlights it.

---

## 6. Device Naming & Identity

Each client generates a persistent `device_name` (sanitized hostname on Linux, device model on Android, editable in settings) used only in conflict filenames and UI logs.
