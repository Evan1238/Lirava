//go:build windows

package player

import (
	"fmt"
	"io"
	"os"
	"time"
)

func mpvSocketPath() string {
	return fmt.Sprintf(`\\.\pipe\lirava-mpv-%d-%d`, os.Getpid(), time.Now().UnixNano())
}

func dialMpvIPC(pipePath string) (io.ReadWriteCloser, error) {
	return os.OpenFile(pipePath, os.O_RDWR, 0)
}

func cleanupMpvSocket(pipePath string) {
	// Named pipes on Windows are automatically cleaned up when handles close.
	_ = pipePath
}
