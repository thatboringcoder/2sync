package config

import (
	"encoding/json"
	"fmt"
	"os"
	"path/filepath"
	"regexp"
	"strings"
)

// FolderConfig represents a synced pair between a local directory and a Google Drive subfolder
// under the top-level "2sync/" folder.
type FolderConfig struct {
	ID              string `json:"id"`
	Name            string `json:"name"`
	LocalPath       string `json:"local_path"`
	DriveFolderName string `json:"drive_folder_name"`
	DriveFolderID   string `json:"drive_folder_id,omitempty"`
	Enabled         bool   `json:"enabled"`
}

// Config holds persistent user settings for the Linux 2sync daemon.
type Config struct {
	DeviceName          string         `json:"device_name"`
	ListenAddr          string         `json:"listen_addr"`
	PollIntervalSeconds int            `json:"poll_interval_seconds"`
	DriveRootName       string         `json:"drive_root_name"`
	Folders             []FolderConfig `json:"folders"`
}

// Dir returns the configuration directory (~/.config/2sync).
func Dir() (string, error) {
	base, err := os.UserConfigDir()
	if err != nil {
		home, herr := os.UserHomeDir()
		if herr != nil {
			return "", fmt.Errorf("resolve config dir: %w", err)
		}
		base = filepath.Join(home, ".config")
	}
	dir := filepath.Join(base, "2sync")
	if err := os.MkdirAll(dir, 0o700); err != nil {
		return "", fmt.Errorf("create config dir: %w", err)
	}
	return dir, nil
}

// DefaultMagicDir returns ~/2sync and ensures it exists.
func DefaultMagicDir() (string, error) {
	home, err := os.UserHomeDir()
	if err != nil {
		return "", fmt.Errorf("resolve home dir: %w", err)
	}
	dir := filepath.Join(home, "2sync")
	if err := os.MkdirAll(dir, 0o755); err != nil {
		return "", fmt.Errorf("create default sync dir: %w", err)
	}
	return dir, nil
}

// Path helpers for files inside ~/.config/2sync.
func ConfigFilePath(configDir string) string      { return filepath.Join(configDir, "config.json") }
func CredentialsFilePath(configDir string) string { return filepath.Join(configDir, "credentials.json") }
func TokenFilePath(configDir string) string       { return filepath.Join(configDir, "token.json") }
func StateDBPath(configDir string) string         { return filepath.Join(configDir, "state.db") }

// Default returns a clean initial configuration. Users pick any existing local folders
// directly in the Web UI so files are synced in-place with zero duplicate copies.
func Default() (*Config, error) {
	hostname, _ := os.Hostname()
	deviceName := SanitizeName(hostname)
	if deviceName == "" {
		deviceName = "linux"
	}

	return &Config{
		DeviceName:          deviceName,
		ListenAddr:          "127.0.0.1:8384",
		PollIntervalSeconds: 30,
		DriveRootName:       "2sync",
		Folders:             []FolderConfig{},
	}, nil
}

// Load reads config.json from configDir, creating a default config if none exists yet.
func Load(configDir string) (*Config, error) {
	path := ConfigFilePath(configDir)
	data, err := os.ReadFile(path)
	if os.IsNotExist(err) {
		cfg, derr := Default()
		if derr != nil {
			return nil, derr
		}
		if serr := Save(configDir, cfg); serr != nil {
			return nil, serr
		}
		return cfg, nil
	}
	if err != nil {
		return nil, fmt.Errorf("read config: %w", err)
	}

	var cfg Config
	if err := json.Unmarshal(data, &cfg); err != nil {
		return nil, fmt.Errorf("parse config: %w", err)
	}
	if cfg.ListenAddr == "" {
		cfg.ListenAddr = "127.0.0.1:8384"
	}
	if cfg.PollIntervalSeconds <= 0 {
		cfg.PollIntervalSeconds = 30
	}
	if cfg.DriveRootName == "" {
		cfg.DriveRootName = "2sync"
	}
	if cfg.DeviceName == "" {
		cfg.DeviceName = "linux"
	}
	return &cfg, nil
}

// Save writes config.json atomically.
func Save(configDir string, cfg *Config) error {
	if err := os.MkdirAll(configDir, 0o700); err != nil {
		return err
	}
	data, err := json.MarshalIndent(cfg, "", "  ")
	if err != nil {
		return fmt.Errorf("marshal config: %w", err)
	}
	path := ConfigFilePath(configDir)
	tmp := path + ".tmp"
	if err := os.WriteFile(tmp, data, 0o600); err != nil {
		return fmt.Errorf("write config tmp: %w", err)
	}
	return os.Rename(tmp, path)
}

var unsafeNameRe = regexp.MustCompile(`[^a-zA-Z0-9_-]+`)

// SanitizeName converts a hostname or folder label into a safe identifier.
func SanitizeName(s string) string {
	s = strings.TrimSpace(strings.ToLower(s))
	s = unsafeNameRe.ReplaceAllString(s, "-")
	return strings.Trim(s, "-")
}
