package syncer

import (
	"context"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"github.com/thatboringcoder/2sync/linux/internal/config"
	"github.com/thatboringcoder/2sync/linux/internal/drive"
	"github.com/thatboringcoder/2sync/linux/internal/store"
)

func setupDevice(t *testing.T, name string, mockDrive drive.Client) (*Engine, *config.FolderConfig, func()) {
	t.Helper()
	tmp := t.TempDir()
	localDir := filepath.Join(tmp, "docs")
	if err := os.MkdirAll(localDir, 0o755); err != nil {
		t.Fatal(err)
	}
	st, err := store.Open(filepath.Join(tmp, "state.db"))
	if err != nil {
		t.Fatal(err)
	}
	eng := New(mockDrive, st, name, "2sync")
	fc := &config.FolderConfig{
		ID:              "docs",
		Name:            "Documents",
		LocalPath:       localDir,
		DriveFolderName: "docs",
		Enabled:         true,
	}
	return eng, fc, func() { _ = st.Close() }
}

func writeFile(t *testing.T, path, content string) {
	t.Helper()
	if err := os.MkdirAll(filepath.Dir(path), 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(path, []byte(content), 0o644); err != nil {
		t.Fatal(err)
	}
}

func readFile(t *testing.T, path string) string {
	t.Helper()
	b, err := os.ReadFile(path)
	if err != nil {
		t.Fatal(err)
	}
	return string(b)
}

func TestTwoDeviceSyncLifecycle(t *testing.T) {
	ctx := context.Background()
	mockDrive := drive.NewMockClient()

	linuxEng, linuxDir, closeLinux := setupDevice(t, "linux", mockDrive)
	defer closeLinux()
	androidEng, androidDir, closeAndroid := setupDevice(t, "android", mockDrive)
	defer closeAndroid()

	// 1. Linux creates files (including nested subdir + ignored temp file).
	writeFile(t, filepath.Join(linuxDir.LocalPath, "hello.txt"), "hello from linux")
	writeFile(t, filepath.Join(linuxDir.LocalPath, "notes/todo.md"), "- build 2sync")
	writeFile(t, filepath.Join(linuxDir.LocalPath, "draft.tmp"), "should be ignored")

	res, err := linuxEng.SyncFolder(ctx, linuxDir)
	if err != nil {
		t.Fatalf("linux initial sync failed: %v", err)
	}
	if res.Uploaded != 2 || len(res.Errors) != 0 {
		t.Fatalf("expected 2 uploads & 0 errors, got %+v", res)
	}

	// 2. Android syncs and should receive both files, NOT draft.tmp.
	res, err = androidEng.SyncFolder(ctx, androidDir)
	if err != nil {
		t.Fatalf("android initial sync failed: %v", err)
	}
	if res.Downloaded != 2 || len(res.Errors) != 0 {
		t.Fatalf("expected 2 downloads & 0 errors, got %+v", res)
	}
	if got := readFile(t, filepath.Join(androidDir.LocalPath, "hello.txt")); got != "hello from linux" {
		t.Fatalf("unexpected hello.txt on android: %q", got)
	}
	if got := readFile(t, filepath.Join(androidDir.LocalPath, "notes/todo.md")); got != "- build 2sync" {
		t.Fatalf("unexpected todo.md on android: %q", got)
	}
	if _, err := os.Stat(filepath.Join(androidDir.LocalPath, "draft.tmp")); !os.IsNotExist(err) {
		t.Fatalf("ignored file draft.tmp should not have synced")
	}

	// 3. Android edits hello.txt -> syncs -> Linux gets the update.
	writeFile(t, filepath.Join(androidDir.LocalPath, "hello.txt"), "edited on android!")
	res, err = androidEng.SyncFolder(ctx, androidDir)
	if err != nil || res.Uploaded != 1 {
		t.Fatalf("android edit sync: res=%+v err=%v", res, err)
	}

	res, err = linuxEng.SyncFolder(ctx, linuxDir)
	if err != nil || res.Downloaded != 1 {
		t.Fatalf("linux pull edit: res=%+v err=%v", res, err)
	}
	if got := readFile(t, filepath.Join(linuxDir.LocalPath, "hello.txt")); got != "edited on android!" {
		t.Fatalf("expected updated hello.txt on linux, got %q", got)
	}

	// 4. Linux deletes notes/todo.md -> trashed on Drive -> deleted on Android.
	if err := os.Remove(filepath.Join(linuxDir.LocalPath, "notes/todo.md")); err != nil {
		t.Fatal(err)
	}
	res, err = linuxEng.SyncFolder(ctx, linuxDir)
	if err != nil || res.TrashedRemote != 1 {
		t.Fatalf("linux delete sync: res=%+v err=%v", res, err)
	}

	res, err = androidEng.SyncFolder(ctx, androidDir)
	if err != nil || res.DeletedLocal != 1 {
		t.Fatalf("android delete propagation: res=%+v err=%v", res, err)
	}
	if _, err := os.Stat(filepath.Join(androidDir.LocalPath, "notes/todo.md")); !os.IsNotExist(err) {
		t.Fatalf("notes/todo.md should have been deleted on android")
	}
}

func TestConflictPreservesBothVersions(t *testing.T) {
	ctx := context.Background()
	mockDrive := drive.NewMockClient()

	linuxEng, linuxDir, closeLinux := setupDevice(t, "linux", mockDrive)
	defer closeLinux()
	androidEng, androidDir, closeAndroid := setupDevice(t, "android", mockDrive)
	defer closeAndroid()

	// Seed shared file on both devices.
	writeFile(t, filepath.Join(linuxDir.LocalPath, "plan.md"), "v1")
	if _, err := linuxEng.SyncFolder(ctx, linuxDir); err != nil {
		t.Fatal(err)
	}
	if _, err := androidEng.SyncFolder(ctx, androidDir); err != nil {
		t.Fatal(err)
	}

	// Both devices edit plan.md differently before syncing.
	writeFile(t, filepath.Join(androidDir.LocalPath, "plan.md"), "v2 from android")
	if _, err := androidEng.SyncFolder(ctx, androidDir); err != nil {
		t.Fatal(err)
	}

	writeFile(t, filepath.Join(linuxDir.LocalPath, "plan.md"), "v2 from linux")
	res, err := linuxEng.SyncFolder(ctx, linuxDir)
	if err != nil {
		t.Fatalf("linux conflict sync failed: %v", err)
	}
	if res.Conflicts != 1 {
		t.Fatalf("expected 1 conflict, got %+v", res)
	}

	// plan.md on linux should now have remote ("v2 from android") and a conflict copy with "v2 from linux".
	if got := readFile(t, filepath.Join(linuxDir.LocalPath, "plan.md")); got != "v2 from android" {
		t.Fatalf("expected remote version at plan.md, got %q", got)
	}

	entries, err := os.ReadDir(linuxDir.LocalPath)
	if err != nil {
		t.Fatal(err)
	}
	foundConflict := false
	for _, ent := range entries {
		if strings.HasPrefix(ent.Name(), "plan.conflict-linux-") && strings.HasSuffix(ent.Name(), ".md") {
			foundConflict = true
			if got := readFile(t, filepath.Join(linuxDir.LocalPath, ent.Name())); got != "v2 from linux" {
				t.Fatalf("unexpected conflict copy content: %q", got)
			}
		}
	}
	if !foundConflict {
		t.Fatalf("expected plan.conflict-linux-*.md to exist")
	}
}

func TestMissingFolderDoesNotPropagateDeletion(t *testing.T) {
	remote := drive.NewMockClient()
	eng, fc, closeDB := setupDevice(t, "laptop", remote)
	defer closeDB()
	writeFile(t, filepath.Join(fc.LocalPath, "keep"), "hello")
	if _, err := eng.SyncFolder(t.Context(), fc); err != nil {
		t.Fatal(err)
	}
	if err := os.Rename(fc.LocalPath, fc.LocalPath+".offline"); err != nil {
		t.Fatal(err)
	}
	if _, err := eng.SyncFolder(t.Context(), fc); err == nil {
		t.Fatal("synced absent folder")
	}
	if _, err := os.Stat(fc.LocalPath); !os.IsNotExist(err) {
		t.Fatal("recreated folder")
	}
	files, err := remote.ListTree(t.Context(), fc.DriveFolderID)
	if err != nil || files["keep"].ID == "" {
		t.Fatal("remote file lost")
	}
}
func TestFastEdits(t *testing.T) {
	eng, fc, closeDB := setupDevice(t, "laptop", drive.NewMockClient())
	defer closeDB()
	p := filepath.Join(fc.LocalPath, "file")
	for i, v := range []string{"one", "two"} {
		writeFile(t, p, v)
		stamp := time.Unix(1700000000, int64(i)*1e6)
		if err := os.Chtimes(p, stamp, stamp); err != nil {
			t.Fatal(err)
		}
		res, err := eng.SyncFolder(t.Context(), fc)
		if err != nil || res.Uploaded != 1 {
			t.Fatalf("%v: %+v", err, res)
		}
	}
}
