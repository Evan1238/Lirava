//go:build !windows

package player

import (
	"fmt"
	"net"
	"os"
	"path/filepath"
	"time"
)

func mpvSocketPath() string {
	return filepath.Join(os.TempDir(), fmt.Sprintf("lirava-mpv-%d-%d.sock", os.Getpid(), time.Now().UnixNano()))
}

func dialMpvIPC(sockPath string) (net.Conn, error) {
	return net.DialTimeout("unix", sockPath, time.Second)
}

func cleanupMpvSocket(sockPath string) {
	if sockPath != "" {
		_ = os.Remove(sockPath)
	}
}
