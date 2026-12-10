package desktop

import (
	"embed"
	"io/fs"
)

//go:embed web assets
var embeddedFiles embed.FS

// WebFS returns the embedded web UI filesystem rooted at web/.
func WebFS() fs.FS {
	sub, err := fs.Sub(embeddedFiles, "web")
	if err != nil {
		return nil
	}
	return sub
}

// AssetsFS returns the embedded assets filesystem rooted at assets/.
func AssetsFS() fs.FS {
	sub, err := fs.Sub(embeddedFiles, "assets")
	if err != nil {
		return nil
	}
	return sub
}
