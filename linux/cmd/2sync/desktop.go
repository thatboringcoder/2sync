package main

import (
	"crypto/sha256"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"os"
	"os/exec"
	"path/filepath"
	"strconv"
	"strings"
	"time"

	"github.com/thatboringcoder/2sync/linux/internal/config"
	"github.com/thatboringcoder/2sync/linux/internal/web"
)

// Linux releases have their own monotonically increasing GitHub Actions build number.
var build = "dev"

const assetName = "2sync-linux-amd64"
const releases = "https://api.github.com/repos/thatboringcoder/2sync/releases"

const service = `[Unit]
Description=Miralier in-place folder sync

[Service]
ExecStart=%h/.local/bin/2sync serve
Restart=on-failure
RestartSec=10
UMask=0077

[Install]
WantedBy=default.target
`
const timer = `[Unit]
Description=Check for Miralier updates daily

[Timer]
OnStartupSec=10min
OnCalendar=daily
RandomizedDelaySec=15min
Persistent=true

[Install]
WantedBy=timers.target
`
const updater = `[Unit]
Description=Update Miralier from GitHub Releases

[Service]
Type=oneshot
ExecStart=%h/.local/bin/2sync update
TimeoutStartSec=6min
`

func systemctl(args ...string) error {
	out, err := exec.Command("systemctl", append([]string{"--user"}, args...)...).CombinedOutput()
	if err != nil {
		return fmt.Errorf("systemctl %v: %w %s", args, err, out)
	}
	return nil
}

func install(home, src string) error {
	cfg, err := os.UserConfigDir()
	if err != nil {
		return err
	}
	data := os.Getenv("XDG_DATA_HOME")
	if data == "" {
		data = filepath.Join(home, ".local/share")
	}
	target := filepath.Join(home, ".local/bin/2sync")
	if src != target {
		f, err := os.Open(src)
		if err != nil {
			return err
		}
		defer f.Close()
		if err = replace(target, f, ""); err != nil {
			return err
		}
	}
	icon, err := web.LauncherIcon()
	if err != nil {
		return err
	}
	iconDir := filepath.Join(data, "icons/hicolor/scalable/apps")
	if err := os.MkdirAll(iconDir, 0755); err != nil {
		return err
	}
	if err := os.WriteFile(filepath.Join(iconDir, "miralier.svg"), icon, 0644); err != nil {
		return err
	}
	unit := filepath.Join(cfg, "systemd/user")
	launcher := `[Desktop Entry]
Type=Application
Name=Miralier
Comment=Sync existing folders with Google Drive
Icon=miralier
Terminal=false
Categories=Utility;FileTools;
Exec="` + strings.NewReplacer("%", "%%", `"`, `\"`, "$", `\$`, "`", "\\`").Replace(target) + `" open
`
	for path, content := range map[string]string{
		filepath.Join(unit, "2sync.service"):              service,
		filepath.Join(unit, "2sync-update.service"):       updater,
		filepath.Join(unit, "2sync-update.timer"):         timer,
		filepath.Join(data, "applications/2sync.desktop"): launcher,
	} {
		if err := os.MkdirAll(filepath.Dir(path), 0755); err != nil {
			return err
		}
		if err := os.WriteFile(path, []byte(content), 0644); err != nil {
			return err
		}
	}
	if err := systemctl("daemon-reload"); err != nil {
		return err
	}
	if err := systemctl("enable", "--now", "2sync.service", "2sync-update.timer"); err != nil {
		return err
	}
	return systemctl("restart", "2sync.service")
}

func openApp(dir string) error {
	cfg, err := config.Load(dir)
	if err != nil {
		return err
	}
	if err = systemctl("start", "2sync.service"); err != nil {
		return err
	}
	url := "http://" + cfg.ListenAddr + "/"
	c := http.Client{Timeout: time.Second}
	for range 100 {
		if r, err := c.Get(url + "api/status"); err == nil {
			r.Body.Close()
			if r.StatusCode == 200 && r.Header.Get("X-2sync") != "" {
				for _, browser := range []string{"chromium", "google-chrome", "brave", "brave-browser"} {
					if path, err := exec.LookPath(browser); err == nil {
						return exec.Command(path, "--app="+url, "--class=2sync", "--window-size=880,740").Start()
					}
				}
				return exec.Command("xdg-open", url).Run()
			}
		}
		time.Sleep(100 * time.Millisecond)
	}
	return fmt.Errorf("Miralier could not start at %s. Close any older Miralier process and reopen the app", url)
}

// Stage beside the installed binary so a failed or partial download leaves it intact.
func replace(target string, src io.Reader, digest string) error {
	dir := filepath.Dir(target)
	if err := os.MkdirAll(dir, 0755); err != nil {
		return err
	}
	f, err := os.CreateTemp(dir, ".2sync-*")
	if err != nil {
		return err
	}
	defer os.Remove(f.Name())
	defer f.Close()
	h := sha256.New()
	const limit = 96 << 20
	n, err := io.Copy(io.MultiWriter(f, h), io.LimitReader(src, limit+1))
	if err != nil {
		return err
	}
	if n == 0 || n > limit {
		return fmt.Errorf("invalid binary size")
	}
	if digest != "" && digest != fmt.Sprintf("sha256:%x", h.Sum(nil)) {
		return fmt.Errorf("release checksum mismatch")
	}
	if err = f.Chmod(0755); err != nil {
		return err
	}
	if err = f.Sync(); err != nil {
		return err
	}
	if err = f.Close(); err != nil {
		return err
	}
	return os.Rename(f.Name(), target)
}

type release struct {
	Tag    string `json:"tag_name"`
	Draft  bool
	Assets []struct {
		Name, Digest string
		URL          string `json:"browser_download_url"`
	}
}

func latest(list []release, current int) (string, string) {
	var url, digest string
	for _, r := range list {
		n, err := strconv.Atoi(strings.TrimPrefix(r.Tag, "linux-"))
		if err != nil || n <= current || r.Draft || r.Tag != "linux-"+strconv.Itoa(n) {
			continue
		}
		for _, a := range r.Assets {
			if a.Name == assetName && a.URL == "https://github.com/thatboringcoder/2sync/releases/download/"+r.Tag+"/"+assetName && strings.HasPrefix(a.Digest, "sha256:") {
				current, url, digest = n, a.URL, a.Digest
			}
		}
	}
	return url, digest
}

func update(home string) error {
	current, err := strconv.Atoi(build)
	if err != nil {
		return err
	}
	c := http.Client{Timeout: 2 * time.Minute}
	res, err := c.Get(releases)
	if err != nil {
		return err
	}
	defer res.Body.Close()
	if res.StatusCode != 200 {
		return fmt.Errorf("release check: %s", res.Status)
	}
	var list []release
	if err = json.NewDecoder(io.LimitReader(res.Body, 4<<20)).Decode(&list); err != nil {
		return err
	}
	url, digest := latest(list, current)
	if url == "" {
		return nil
	}
	res, err = c.Get(url)
	if err != nil {
		return err
	}
	defer res.Body.Close()
	if res.StatusCode != 200 {
		return fmt.Errorf("download: %s", res.Status)
	}
	if err = replace(filepath.Join(home, ".local/bin/2sync"), res.Body, digest); err != nil {
		return err
	}
	return systemctl("try-restart", "2sync.service")
}
