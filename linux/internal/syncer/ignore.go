package syncer

import (
	"bufio"
	"os"
	"path"
	"path/filepath"
	"strings"
)

var defaultIgnoredNames = map[string]bool{
	".git":        true,
	".2sync":      true,
	".DS_Store":   true,
	"Thumbs.db":   true,
	"desktop.ini": true,
}

var defaultIgnoredGlobs = []string{
	"*.tmp",
	"*.part",
	"*.swp",
	"*.swo",
	"*~",
	".~lock.*",
	".2sync.tmp.*",
}

// IgnoreMatcher decides whether a normalized relative path should be excluded from sync.
type IgnoreMatcher struct {
	patterns []string
}

// LoadIgnoreMatcher loads default ignore rules plus any patterns from <root>/.2syncignore.
func LoadIgnoreMatcher(localRoot string) *IgnoreMatcher {
	m := &IgnoreMatcher{}
	f, err := os.Open(filepath.Join(localRoot, ".2syncignore"))
	if err != nil {
		return m
	}
	defer f.Close()

	sc := bufio.NewScanner(f)
	for sc.Scan() {
		line := strings.TrimSpace(sc.Text())
		if line == "" || strings.HasPrefix(line, "#") {
			continue
		}
		m.patterns = append(m.patterns, strings.TrimPrefix(line, "/"))
	}
	return m
}

// ShouldIgnore returns true if relPath (POSIX-style, e.g. "notes/draft.tmp") should be skipped.
func (m *IgnoreMatcher) ShouldIgnore(relPath string) bool {
	if relPath == "" || relPath == "." {
		return false
	}
	parts := strings.Split(relPath, "/")
	for _, seg := range parts {
		if defaultIgnoredNames[seg] {
			return true
		}
		for _, g := range defaultIgnoredGlobs {
			if ok, _ := path.Match(g, seg); ok {
				return true
			}
		}
	}

	base := parts[len(parts)-1]
	for _, p := range m.patterns {
		pClean := strings.TrimSuffix(p, "/")
		if ok, _ := path.Match(pClean, relPath); ok {
			return true
		}
		if ok, _ := path.Match(pClean, base); ok {
			return true
		}
		for _, seg := range parts {
			if ok, _ := path.Match(pClean, seg); ok {
				return true
			}
		}
	}
	return false
}
