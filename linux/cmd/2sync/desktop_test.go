package main

import (
	"crypto/sha256"
	"encoding/json"
	"fmt"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestReplace(t *testing.T) {
	target := filepath.Join(t.TempDir(), "bin/2sync")
	if err := replace(target, strings.NewReader("old"), ""); err != nil {
		t.Fatal(err)
	}
	digest := fmt.Sprintf("sha256:%x", sha256.Sum256([]byte("new")))
	if err := replace(target, strings.NewReader("corrupt"), digest); err == nil {
		t.Fatal("bad checksum accepted")
	}
	if b, _ := os.ReadFile(target); string(b) != "old" {
		t.Fatal("lost current version")
	}
	if err := replace(target, strings.NewReader("new"), digest); err != nil {
		t.Fatal(err)
	}
	if b, _ := os.ReadFile(target); string(b) != "new" {
		t.Fatal("update failed")
	}
}
func TestReleaseSelection(t *testing.T) {
	var list []release
	if err := json.Unmarshal([]byte(`[{"tag_name":"linux-8","assets":[{"name":"2sync-linux-amd64","digest":"sha256:abc","browser_download_url":"https://github.com/thatboringcoder/2sync/releases/download/linux-8/2sync-linux-amd64"}]}]`), &list); err != nil {
		t.Fatal(err)
	}
	if url, _ := latest(list, 7); url == "" {
		t.Fatal("missed upgrade")
	}
	if url, _ := latest(list, 9); url != "" {
		t.Fatal("downgrade")
	}
	list[0].Assets[0].Digest = ""
	if url, _ := latest(list, 7); url != "" {
		t.Fatal("missing checksum")
	}
}
func TestInstall(t *testing.T) {
	home := t.TempDir()
	t.Setenv("XDG_DATA_HOME", "")
	t.Setenv("XDG_CONFIG_HOME", filepath.Join(home, ".config"))
	t.Setenv("PATH", home)
	src := filepath.Join(home, "systemctl")
	if err := os.WriteFile(src, []byte("#!/bin/sh\necho \"$@\" >> "+home+"/calls\n"), 0755); err != nil {
		t.Fatal(err)
	}
	if err := install(home, src); err != nil {
		t.Fatal(err)
	}
	for _, p := range []string{".local/bin/2sync", ".local/share/icons/hicolor/scalable/apps/miralier.svg", ".config/systemd/user/2sync.service", ".config/systemd/user/2sync-update.timer", ".config/systemd/user/2sync-update.service"} {
		if _, err := os.Stat(filepath.Join(home, p)); err != nil {
			t.Fatal(err)
		}
	}
	launcher, err := os.ReadFile(filepath.Join(home, ".local/share/applications/2sync.desktop"))
	if err != nil || !strings.Contains(string(launcher), "Name=Miralier\n") || !strings.Contains(string(launcher), "Icon=miralier\n") {
		t.Fatalf("unexpected launcher: %s (%v)", launcher, err)
	}
	if b, _ := os.ReadFile(filepath.Join(home, "calls")); !strings.Contains(string(b), "--user enable --now 2sync.service 2sync-update.timer") {
		t.Fatal(string(b))
	}
}
