package drive

import (
	"bytes"
	"context"
	"crypto/md5"
	"encoding/hex"
	"fmt"
	"io"
	"path"
	"sync"
	"time"
)

type mockNode struct {
	id       string
	name     string
	parentID string
	isDir    bool
	data     []byte
	md5      string
	modTime  int64
	trashed  bool
}

// MockClient is a thread-safe in-memory Google Drive backend for fast, deterministic tests.
type MockClient struct {
	mu     sync.Mutex
	nextID int
	nodes  map[string]*mockNode
}

// NewMockClient creates a fresh in-memory MockClient with a "root" folder.
func NewMockClient() *MockClient {
	return &MockClient{
		nextID: 1,
		nodes: map[string]*mockNode{
			"root": {id: "root", name: "root", isDir: true},
		},
	}
}

func (m *MockClient) allocID() string {
	id := fmt.Sprintf("mock-%d", m.nextID)
	m.nextID++
	return id
}

func (m *MockClient) EnsureFolderPath(_ context.Context, parts []string) (string, error) {
	m.mu.Lock()
	defer m.mu.Unlock()

	parentID := "root"
	for _, name := range parts {
		if name == "" {
			continue
		}
		found := ""
		for _, n := range m.nodes {
			if !n.trashed && n.isDir && n.parentID == parentID && n.name == name {
				found = n.id
				break
			}
		}
		if found != "" {
			parentID = found
			continue
		}
		id := m.allocID()
		m.nodes[id] = &mockNode{
			id:       id,
			name:     name,
			parentID: parentID,
			isDir:    true,
			modTime:  time.Now().Unix(),
		}
		parentID = id
	}
	return parentID, nil
}

func (m *MockClient) ListTree(_ context.Context, rootFolderID string) (map[string]RemoteFile, error) {
	m.mu.Lock()
	defer m.mu.Unlock()

	out := make(map[string]RemoteFile)
	m.walkLocked(rootFolderID, "", out)
	return out, nil
}

func (m *MockClient) walkLocked(parentID, prefix string, out map[string]RemoteFile) {
	for _, n := range m.nodes {
		if n.trashed || n.parentID != parentID {
			continue
		}
		rel := n.name
		if prefix != "" {
			rel = path.Join(prefix, n.name)
		}
		out[rel] = RemoteFile{
			ID:       n.id,
			Name:     n.name,
			RelPath:  rel,
			ParentID: parentID,
			IsDir:    n.isDir,
			MD5:      n.md5,
			Size:     int64(len(n.data)),
			ModTime:  n.modTime,
		}
		if n.isDir {
			m.walkLocked(n.id, rel, out)
		}
	}
}

func (m *MockClient) CreateFolder(_ context.Context, parentID, name string) (RemoteFile, error) {
	m.mu.Lock()
	defer m.mu.Unlock()

	id := m.allocID()
	now := time.Now().Unix()
	m.nodes[id] = &mockNode{
		id:       id,
		name:     name,
		parentID: parentID,
		isDir:    true,
		modTime:  now,
	}
	return RemoteFile{
		ID:       id,
		Name:     name,
		ParentID: parentID,
		IsDir:    true,
		ModTime:  now,
	}, nil
}

func (m *MockClient) UploadFile(_ context.Context, parentID, name, existingID string, r io.Reader, modTime time.Time) (RemoteFile, error) {
	data, err := io.ReadAll(r)
	if err != nil {
		return RemoteFile{}, err
	}
	sum := md5.Sum(data)
	hexSum := hex.EncodeToString(sum[:])

	m.mu.Lock()
	defer m.mu.Unlock()

	var node *mockNode
	if existingID != "" {
		var ok bool
		node, ok = m.nodes[existingID]
		if !ok {
			return RemoteFile{}, fmt.Errorf("file %s not found", existingID)
		}
		node.data = data
		node.md5 = hexSum
		node.modTime = modTime.Unix()
		node.trashed = false
	} else {
		id := m.allocID()
		node = &mockNode{
			id:       id,
			name:     name,
			parentID: parentID,
			isDir:    false,
			data:     data,
			md5:      hexSum,
			modTime:  modTime.Unix(),
		}
		m.nodes[id] = node
	}

	return RemoteFile{
		ID:       node.id,
		Name:     node.name,
		ParentID: node.parentID,
		IsDir:    false,
		MD5:      node.md5,
		Size:     int64(len(node.data)),
		ModTime:  node.modTime,
	}, nil
}

func (m *MockClient) DownloadFile(_ context.Context, fileID string, w io.Writer) error {
	m.mu.Lock()
	node, ok := m.nodes[fileID]
	if !ok || node.trashed || node.isDir {
		m.mu.Unlock()
		return fmt.Errorf("file %s not found", fileID)
	}
	cp := append([]byte(nil), node.data...)
	m.mu.Unlock()

	_, err := io.Copy(w, bytes.NewReader(cp))
	return err
}

func (m *MockClient) TrashFile(_ context.Context, fileID string) error {
	m.mu.Lock()
	defer m.mu.Unlock()

	node, ok := m.nodes[fileID]
	if !ok {
		return nil
	}
	node.trashed = true
	return nil
}

// IsTrashed is a test helper to inspect whether a node was moved to Trash.
func (m *MockClient) IsTrashed(fileID string) bool {
	m.mu.Lock()
	defer m.mu.Unlock()
	n, ok := m.nodes[fileID]
	return ok && n.trashed
}
