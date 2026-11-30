package watcher

import (
	"context"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"

	"github.com/fsnotify/fsnotify"
)

// Watcher recursively watches one or more local directories in-place and calls
// onChange(folderID) after a short debounce window whenever files change.
type Watcher struct {
	fw       *fsnotify.Watcher
	debounce time.Duration
	onChange func(folderID string)

	mu        sync.Mutex
	roots     map[string]string // folderID -> absPath
	suppressed bool
}

// New creates a new recursive filesystem Watcher.
func New(debounce time.Duration, onChange func(folderID string)) (*Watcher, error) {
	fw, err := fsnotify.NewWatcher()
	if err != nil {
		return nil, err
	}
	if debounce <= 0 {
		debounce = 800 * time.Millisecond
	}
	return &Watcher{
		fw:       fw,
		debounce: debounce,
		onChange: onChange,
		roots:    make(map[string]string),
	}, nil
}

// SetSuppressed pauses/resumes firing change callbacks (used while 2sync itself writes downloaded files).
func (w *Watcher) SetSuppressed(v bool) {
	w.mu.Lock()
	w.suppressed = v
	w.mu.Unlock()
}

// WatchFolder registers a local root directory and all its subdirectories.
func (w *Watcher) WatchFolder(folderID, absPath string) error {
	clean := filepath.Clean(absPath)
	w.mu.Lock()
	w.roots[folderID] = clean
	w.mu.Unlock()

	return w.addRecursive(clean)
}

func (w *Watcher) addRecursive(root string) error {
	return filepath.WalkDir(root, func(p string, d os.DirEntry, err error) error {
		if err != nil {
			return nil
		}
		if d.IsDir() {
			base := filepath.Base(p)
			if base == ".git" || base == ".2sync" {
				return filepath.SkipDir
			}
			_ = w.fw.Add(p)
		}
		return nil
	})
}

func (w *Watcher) folderForPath(p string) string {
	clean := filepath.Clean(p)
	w.mu.Lock()
	defer w.mu.Unlock()
	for id, root := range w.roots {
		if clean == root || strings.HasPrefix(clean, root+string(os.PathSeparator)) {
			return id
		}
	}
	return ""
}

// Run blocks until ctx is cancelled, dispatching debounced folder change notifications.
func (w *Watcher) Run(ctx context.Context) error {
	defer w.fw.Close()

	timers := make(map[string]*time.Timer)
	var tmu sync.Mutex

	trigger := func(folderID string) {
		tmu.Lock()
		defer tmu.Unlock()
		if t, ok := timers[folderID]; ok {
			t.Reset(w.debounce)
			return
		}
		timers[folderID] = time.AfterFunc(w.debounce, func() {
			tmu.Lock()
			delete(timers, folderID)
			tmu.Unlock()
			w.onChange(folderID)
		})
	}

	for {
		select {
		case <-ctx.Done():
			return nil
		case ev, ok := <-w.fw.Events:
			if !ok {
				return nil
			}
			// Ignore temporary files created by 2sync itself.
			if strings.Contains(filepath.Base(ev.Name), ".2sync.tmp.") {
				continue
			}
			// If a new directory was created, start watching it too.
			if ev.Has(fsnotify.Create) {
				if info, err := os.Stat(ev.Name); err == nil && info.IsDir() {
					_ = w.addRecursive(ev.Name)
				}
			}
			w.mu.Lock()
			sup := w.suppressed
			w.mu.Unlock()
			if sup {
				continue
			}
			if folderID := w.folderForPath(ev.Name); folderID != "" {
				trigger(folderID)
			}
		case _, ok := <-w.fw.Errors:
			if !ok {
				return nil
			}
		}
	}
}
