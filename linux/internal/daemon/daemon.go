package daemon

import (
	"context"
	"crypto/rand"
	"fmt"
	"log"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"

	"golang.org/x/oauth2"

	"github.com/thatboringcoder/2sync/linux/internal/config"
	"github.com/thatboringcoder/2sync/linux/internal/drive"
	"github.com/thatboringcoder/2sync/linux/internal/store"
	"github.com/thatboringcoder/2sync/linux/internal/syncer"
	"github.com/thatboringcoder/2sync/linux/internal/watcher"
)

// FolderStatus is the live view of a synced folder exposed to the Web UI and CLI.
type FolderStatus struct {
	config.FolderConfig
	FileCount  int    `json:"file_count"`
	Syncing    bool   `json:"syncing"`
	LastSyncAt int64  `json:"last_sync_at"`
	LastError  string `json:"last_error,omitempty"`
}

// StatusSnapshot is returned by GET /api/status.
type StatusSnapshot struct {
	DeviceName     string            `json:"device_name"`
	HasCredentials bool              `json:"has_credentials"`
	Authenticated  bool              `json:"authenticated"`
	Syncing        bool              `json:"syncing"`
	Folders        []FolderStatus    `json:"folders"`
	RecentEvents   []store.SyncEvent `json:"recent_events"`
}

// Daemon coordinates Google Drive auth, local file watching, periodic Drive polling,
// and in-place 3-way syncing.
type Daemon struct {
	configDir string
	cfg       *config.Config
	store     *store.Store
	watcher   *watcher.Watcher

	mu          sync.Mutex
	driveClient drive.Client
	syncing     bool
	folderSync  map[string]bool
	lastSyncAt  map[string]int64
	lastErr     map[string]string
	syncTrigger chan string // folderID or "" for all folders
	oauthState  string
}

// New initializes the Daemon from configDir (~/.config/2sync).
func New(configDir string) (*Daemon, error) {
	cfg, err := config.Load(configDir)
	if err != nil {
		return nil, err
	}
	st, err := store.Open(config.StateDBPath(configDir))
	if err != nil {
		return nil, err
	}

	d := &Daemon{
		configDir:   configDir,
		cfg:         cfg,
		store:       st,
		folderSync:  make(map[string]bool),
		lastSyncAt:  make(map[string]int64),
		lastErr:     make(map[string]string),
		syncTrigger: make(chan string, 16),
	}

	w, err := watcher.New(800*time.Millisecond, func(folderID string) {
		d.RequestSync(folderID)
	})
	if err != nil {
		_ = st.Close()
		return nil, fmt.Errorf("init watcher: %w", err)
	}
	d.watcher = w

	for _, f := range cfg.Folders {
		if f.Enabled {

			_ = d.watcher.WatchFolder(f.ID, f.LocalPath)
		}
	}

	// Attempt to initialize Drive client if credentials & token already exist.
	_ = d.TryInitDrive(context.Background())

	return d, nil
}

// Close releases daemon resources.
func (d *Daemon) Close() error {
	return d.store.Close()
}

// Config returns a snapshot of the current config.
func (d *Daemon) Config() *config.Config {
	d.mu.Lock()
	defer d.mu.Unlock()
	cp := *d.cfg
	cp.Folders = append([]config.FolderConfig(nil), d.cfg.Folders...)
	return &cp
}

// RedirectURL returns the loopback OAuth callback URL served by the local Web UI.
func (d *Daemon) RedirectURL() string {
	return fmt.Sprintf("http://%s/api/auth/callback", d.cfg.ListenAddr)
}

// HasCredentials returns true if credentials.json is present.
func (d *Daemon) HasCredentials() bool {
	_, err := os.Stat(config.CredentialsFilePath(d.configDir))
	return err == nil
}

// SaveCredentials writes user-provided credentials.json after validating it parses as Google OAuth JSON.
func (d *Daemon) SaveCredentials(raw []byte) error {
	tmp := config.CredentialsFilePath(d.configDir) + ".tmp"
	if err := os.WriteFile(tmp, raw, 0o600); err != nil {
		return err
	}
	if _, err := drive.LoadOAuthConfig(tmp, d.RedirectURL()); err != nil {
		_ = os.Remove(tmp)
		return fmt.Errorf("invalid Google OAuth credentials JSON: %w", err)
	}
	return os.Rename(tmp, config.CredentialsFilePath(d.configDir))
}

// StartAuthURL generates the Google OAuth consent URL for the Web UI button.
func (d *Daemon) StartAuthURL() (string, error) {
	oauthCfg, err := drive.LoadOAuthConfig(config.CredentialsFilePath(d.configDir), d.RedirectURL())
	if err != nil {
		return "", err
	}
	state := rand.Text()
	d.mu.Lock()
	d.oauthState = state
	d.mu.Unlock()
	return oauthCfg.AuthCodeURL(state, oauth2.AccessTypeOffline, oauth2.ApprovalForce), nil
}

// FinishAuth exchanges the OAuth callback code for a token, saves it, and initializes Drive.
func (d *Daemon) FinishAuth(ctx context.Context, state, code string) error {
	d.mu.Lock()
	expected := d.oauthState
	if expected == state {
		d.oauthState = ""
	}
	d.mu.Unlock()
	if expected == "" || state != expected {
		return fmt.Errorf("invalid OAuth state")
	}
	oauthCfg, err := drive.LoadOAuthConfig(config.CredentialsFilePath(d.configDir), d.RedirectURL())
	if err != nil {
		return err
	}
	tok, err := oauthCfg.Exchange(ctx, code)
	if err != nil {
		return fmt.Errorf("exchange auth code: %w", err)
	}
	if err := drive.SaveToken(config.TokenFilePath(d.configDir), tok); err != nil {
		return err
	}
	if err := d.TryInitDrive(ctx); err != nil {
		return err
	}
	d.RequestSync("")
	return nil
}

// TryInitDrive initializes the Google Drive API client if credentials and token exist.
func (d *Daemon) TryInitDrive(ctx context.Context) error {
	oauthCfg, err := drive.LoadOAuthConfig(config.CredentialsFilePath(d.configDir), d.RedirectURL())
	if err != nil {
		return err
	}
	tok, err := drive.LoadToken(config.TokenFilePath(d.configDir))
	if err != nil {
		return err
	}
	client, err := drive.NewGoogleClient(ctx, oauthCfg, tok, config.TokenFilePath(d.configDir))
	if err != nil {
		return err
	}
	d.mu.Lock()
	d.driveClient = client
	d.mu.Unlock()
	return nil
}

// AddFolder registers an existing local directory for in-place syncing (no copies made).
func (d *Daemon) AddFolder(localPath, name string) (config.FolderConfig, error) {
	if !filepath.IsAbs(localPath) {
		return config.FolderConfig{}, fmt.Errorf("choose an absolute folder path")
	}
	abs, err := filepath.EvalSymlinks(localPath)
	if err != nil {
		return config.FolderConfig{}, err
	}
	info, err := os.Stat(abs)
	if err != nil || !info.IsDir() {
		return config.FolderConfig{}, fmt.Errorf("%q is not an existing directory", abs)
	}
	if overlaps(abs, d.configDir) {
		return config.FolderConfig{}, fmt.Errorf("choose a folder outside the Miralier configuration and its parents")
	}
	if name == "" {
		name = filepath.Base(abs)
	}
	id := config.SanitizeName(name)
	if id == "" {
		id = fmt.Sprintf("folder-%d", time.Now().Unix())
	}

	d.mu.Lock()
	for _, existing := range d.cfg.Folders {
		other, err := filepath.EvalSymlinks(existing.LocalPath)
		if err != nil {
			other = existing.LocalPath
		}
		if overlaps(other, abs) {
			d.mu.Unlock()
			return config.FolderConfig{}, fmt.Errorf("folder overlaps %q", other)
		}
		if existing.ID == id {
			id = fmt.Sprintf("%s-%d", id, time.Now().Unix()%10000)
		}
	}
	fc := config.FolderConfig{
		ID:              id,
		Name:            name,
		LocalPath:       abs,
		DriveFolderName: id,
		Enabled:         true,
	}
	d.cfg.Folders = append(d.cfg.Folders, fc)
	err = config.Save(d.configDir, d.cfg)
	d.mu.Unlock()
	if err != nil {
		return config.FolderConfig{}, err
	}

	_ = d.watcher.WatchFolder(fc.ID, fc.LocalPath)
	d.RequestSync(fc.ID)
	return fc, nil
}

// RemoveFolder stops syncing a folder (never deletes any local or Drive files).
func (d *Daemon) RemoveFolder(folderID string) error {
	d.mu.Lock()
	idx := -1
	for i, f := range d.cfg.Folders {
		if f.ID == folderID {
			idx = i
			break
		}
	}
	if idx == -1 {
		d.mu.Unlock()
		return fmt.Errorf("folder %q not found", folderID)
	}
	d.cfg.Folders = append(d.cfg.Folders[:idx], d.cfg.Folders[idx+1:]...)
	err := config.Save(d.configDir, d.cfg)
	d.mu.Unlock()
	if err != nil {
		return err
	}
	d.watcher.Forget(folderID)
	return d.store.DeleteFolder(folderID)
}

// ToggleFolder pauses or resumes syncing for a folder.
func (d *Daemon) ToggleFolder(folderID string, enabled bool) error {
	d.mu.Lock()
	found := false
	for i := range d.cfg.Folders {
		if d.cfg.Folders[i].ID == folderID {
			d.cfg.Folders[i].Enabled = enabled
			found = true
			if enabled {
				_ = d.watcher.WatchFolder(d.cfg.Folders[i].ID, d.cfg.Folders[i].LocalPath)
			}
			break
		}
	}
	if !found {
		d.mu.Unlock()
		return fmt.Errorf("folder %q not found", folderID)
	}
	err := config.Save(d.configDir, d.cfg)
	d.mu.Unlock()
	if err == nil && enabled {
		d.RequestSync(folderID)
	}
	return err
}

// RequestSync queues an asynchronous sync pass (empty folderID syncs all enabled folders).
func (d *Daemon) RequestSync(folderID string) {
	select {
	case d.syncTrigger <- folderID:
	default:
	}
}

// SyncAllOnce synchronously runs one sync pass across all enabled folders (or a single folderID if non-empty).
func (d *Daemon) SyncAllOnce(ctx context.Context, onlyFolderID string) []syncer.SyncResult {
	d.mu.Lock()
	client := d.driveClient
	if client == nil {
		d.mu.Unlock()
		return nil
	}
	d.syncing = true
	folders := append([]config.FolderConfig(nil), d.cfg.Folders...)
	deviceName := d.cfg.DeviceName
	driveRoot := d.cfg.DriveRootName
	d.mu.Unlock()

	defer func() {
		d.mu.Lock()
		d.syncing = false
		d.mu.Unlock()
	}()

	eng := syncer.New(client, d.store, deviceName, driveRoot)
	var results []syncer.SyncResult
	configDirty := false

	for i := range folders {
		f := &folders[i]
		if !f.Enabled {
			continue
		}
		if onlyFolderID != "" && f.ID != onlyFolderID {
			continue
		}

		d.mu.Lock()
		d.folderSync[f.ID] = true
		d.mu.Unlock()

		oldDriveID := f.DriveFolderID
		res, err := eng.SyncFolder(ctx, f)

		d.mu.Lock()
		d.folderSync[f.ID] = false
		if err != nil {
			d.lastErr[f.ID] = err.Error()
			log.Printf("[Miralier] folder %s error: %v", f.ID, err)
		} else {
			if d.lastErr[f.ID] != "" {
				_ = d.watcher.WatchFolder(f.ID, f.LocalPath)
			}
			d.lastErr[f.ID] = ""
			if len(res.Errors) == 0 {
				d.lastSyncAt[f.ID] = time.Now().Unix()
			}
			if len(res.Errors) > 0 {
				d.lastErr[f.ID] = res.Errors[0]
			}
			if f.DriveFolderID != oldDriveID {
				for j := range d.cfg.Folders {
					if d.cfg.Folders[j].ID == f.ID {
						d.cfg.Folders[j].DriveFolderID = f.DriveFolderID
						configDirty = true
					}
				}
			}
		}
		d.mu.Unlock()

		results = append(results, res)
	}

	if configDirty {
		d.mu.Lock()
		_ = config.Save(d.configDir, d.cfg)
		d.mu.Unlock()
	}
	return results
}

// Run starts the background file watcher and periodic Drive polling loop until ctx is cancelled.
func (d *Daemon) Run(ctx context.Context) {
	go func() {
		_ = d.watcher.Run(ctx)
	}()

	interval := time.Duration(d.cfg.PollIntervalSeconds) * time.Second
	if interval < 10*time.Second {
		interval = 10 * time.Second
	}
	ticker := time.NewTicker(interval)
	defer ticker.Stop()

	// Kick off an initial sync on startup if authenticated.
	d.RequestSync("")

	for {
		select {
		case <-ctx.Done():
			return
		case folderID := <-d.syncTrigger:
			d.SyncAllOnce(ctx, folderID)
		case <-ticker.C:
			d.SyncAllOnce(ctx, "")
		}
	}
}

// Status builds a full live snapshot for the Web UI.
func (d *Daemon) Status() StatusSnapshot {
	d.mu.Lock()
	snap := StatusSnapshot{
		DeviceName:     d.cfg.DeviceName,
		HasCredentials: d.HasCredentials(),
		Authenticated:  d.driveClient != nil,
		Syncing:        d.syncing,
	}
	for _, f := range d.cfg.Folders {
		cnt, _ := d.store.CountEntries(f.ID)
		snap.Folders = append(snap.Folders, FolderStatus{
			FolderConfig: f,
			FileCount:    cnt,
			Syncing:      d.folderSync[f.ID],
			LastSyncAt:   d.lastSyncAt[f.ID],
			LastError:    d.lastErr[f.ID],
		})
	}
	d.mu.Unlock()

	events, _ := d.store.ListEvents(40)
	snap.RecentEvents = events
	return snap
}

func overlaps(a, b string) bool {
	return a == b || a == "/" || b == "/" || strings.HasPrefix(a, b+"/") || strings.HasPrefix(b, a+"/")
}
