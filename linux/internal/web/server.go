package web

import (
	"context"
	"embed"
	"encoding/json"
	"io"
	"io/fs"
	"net/http"
	"os"
	"path/filepath"
	"sort"
	"strings"

	"github.com/thatboringcoder/2sync/linux/internal/daemon"
)

//go:embed static/*
var staticFS embed.FS

// LauncherIcon provides the same artwork as the dashboard favicon.
func LauncherIcon() ([]byte, error) {
	return staticFS.ReadFile("static/miralier.svg")
}

// Server exposes the local Syncthing-style Web UI and JSON API.
type Server struct {
	daemon *daemon.Daemon
	mux    *http.ServeMux
	build  string
}

// New creates a new local Web UI HTTP server.
func New(d *daemon.Daemon, build string) *Server {
	s := &Server{
		daemon: d, build: build,
		mux: http.NewServeMux(),
	}
	s.registerRoutes()
	return s
}

func (s *Server) Handler() http.Handler {
	addr := s.daemon.Config().ListenAddr
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Host != addr || (r.Method != "GET" && r.Method != "HEAD" && r.Header.Get("X-2sync-Request") != "1") {
			http.Error(w, "Local Miralier requests only", http.StatusForbidden)
			return
		}
		w.Header().Set("X-2sync", s.build)
		w.Header().Set("X-Frame-Options", "DENY")
		w.Header().Set("Cache-Control", "no-store")
		w.Header().Set("Referrer-Policy", "no-referrer")
		s.mux.ServeHTTP(w, r)
	})
}

func (s *Server) registerRoutes() {
	sub, _ := fs.Sub(staticFS, "static")
	s.mux.Handle("/", http.FileServer(http.FS(sub)))

	s.mux.HandleFunc("/api/status", s.handleStatus)
	s.mux.HandleFunc("/api/credentials", s.handleCredentials)
	s.mux.HandleFunc("/api/auth/start", s.handleAuthStart)
	s.mux.HandleFunc("/api/auth/callback", s.handleAuthCallback)
	s.mux.HandleFunc("/api/browse", s.handleBrowse)
	s.mux.HandleFunc("/api/folders", s.handleFolders)
	s.mux.HandleFunc("/api/folders/", s.handleFolderAction)
	s.mux.HandleFunc("/api/sync", s.handleSync)
}

func writeJSON(w http.ResponseWriter, code int, v any) {
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(code)
	_ = json.NewEncoder(w).Encode(v)
}

func writeErr(w http.ResponseWriter, code int, msg string) {
	writeJSON(w, code, map[string]string{"error": msg})
}

func (s *Server) handleStatus(w http.ResponseWriter, r *http.Request) {
	writeJSON(w, http.StatusOK, s.daemon.Status())
}

func (s *Server) handleCredentials(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		writeErr(w, http.StatusMethodNotAllowed, "POST required")
		return
	}
	body, err := io.ReadAll(io.LimitReader(r.Body, 1<<20))
	if err != nil {
		writeErr(w, http.StatusBadRequest, err.Error())
		return
	}
	if err := s.daemon.SaveCredentials(body); err != nil {
		writeErr(w, http.StatusBadRequest, err.Error())
		return
	}
	writeJSON(w, http.StatusOK, map[string]bool{"ok": true})
}

func (s *Server) handleAuthStart(w http.ResponseWriter, r *http.Request) {
	url, err := s.daemon.StartAuthURL()
	if err != nil {
		writeErr(w, http.StatusBadRequest, err.Error())
		return
	}
	http.Redirect(w, r, url, http.StatusFound)
}

func (s *Server) handleAuthCallback(w http.ResponseWriter, r *http.Request) {
	if errParam := r.URL.Query().Get("error"); errParam != "" {
		http.Error(w, "Google sign-in cancelled or failed: "+errParam, http.StatusBadRequest)
		return
	}
	code := r.URL.Query().Get("code")
	state := r.URL.Query().Get("state")
	if code == "" {
		http.Error(w, "missing OAuth code", http.StatusBadRequest)
		return
	}
	if err := s.daemon.FinishAuth(context.Background(), state, code); err != nil {
		http.Error(w, "OAuth sign-in failed: "+err.Error(), http.StatusInternalServerError)
		return
	}
	http.Redirect(w, r, "/", http.StatusFound)
}

type browseEntry struct {
	Name string `json:"name"`
	Path string `json:"path"`
}

func (s *Server) handleBrowse(w http.ResponseWriter, r *http.Request) {
	dir := r.URL.Query().Get("path")
	if dir == "" {
		var err error
		dir, err = os.UserHomeDir()
		if err != nil {
			dir = "/"
		}
	}
	dir = filepath.Clean(dir)
	entries, err := os.ReadDir(dir)
	if err != nil {
		writeErr(w, http.StatusBadRequest, err.Error())
		return
	}
	var dirs []browseEntry
	for _, ent := range entries {
		if !ent.IsDir() || strings.HasPrefix(ent.Name(), ".") {
			continue
		}
		dirs = append(dirs, browseEntry{
			Name: ent.Name(),
			Path: filepath.Join(dir, ent.Name()),
		})
	}
	sort.Slice(dirs, func(i, j int) bool {
		return strings.ToLower(dirs[i].Name) < strings.ToLower(dirs[j].Name)
	})
	parent := filepath.Dir(dir)
	writeJSON(w, http.StatusOK, map[string]any{
		"current": dir,
		"parent":  parent,
		"dirs":    dirs,
	})
}

func (s *Server) handleFolders(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		writeErr(w, http.StatusMethodNotAllowed, "POST required")
		return
	}
	var req struct {
		LocalPath string `json:"local_path"`
		Name      string `json:"name"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		writeErr(w, http.StatusBadRequest, err.Error())
		return
	}
	fc, err := s.daemon.AddFolder(req.LocalPath, req.Name)
	if err != nil {
		writeErr(w, http.StatusBadRequest, err.Error())
		return
	}
	writeJSON(w, http.StatusCreated, fc)
}

func (s *Server) handleFolderAction(w http.ResponseWriter, r *http.Request) {
	rest := strings.TrimPrefix(r.URL.Path, "/api/folders/")
	parts := strings.Split(strings.Trim(rest, "/"), "/")
	if len(parts) == 0 || parts[0] == "" {
		writeErr(w, http.StatusBadRequest, "missing folder id")
		return
	}
	folderID := parts[0]

	if len(parts) == 1 && r.Method == http.MethodDelete {
		if err := s.daemon.RemoveFolder(folderID); err != nil {
			writeErr(w, http.StatusBadRequest, err.Error())
			return
		}
		writeJSON(w, http.StatusOK, map[string]bool{"ok": true})
		return
	}

	if len(parts) == 2 && parts[1] == "toggle" && r.Method == http.MethodPost {
		var req struct {
			Enabled bool `json:"enabled"`
		}
		if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
			writeErr(w, http.StatusBadRequest, err.Error())
			return
		}
		if err := s.daemon.ToggleFolder(folderID, req.Enabled); err != nil {
			writeErr(w, http.StatusBadRequest, err.Error())
			return
		}
		writeJSON(w, http.StatusOK, map[string]bool{"ok": true})
		return
	}

	writeErr(w, http.StatusNotFound, "unknown folder action")
}

func (s *Server) handleSync(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		writeErr(w, http.StatusMethodNotAllowed, "POST required")
		return
	}
	var req struct {
		FolderID string `json:"folder_id"`
	}
	_ = json.NewDecoder(r.Body).Decode(&req)
	s.daemon.RequestSync(req.FolderID)
	writeJSON(w, http.StatusOK, map[string]bool{"queued": true})
}
