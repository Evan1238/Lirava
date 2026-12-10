//go:build linux

package main

import (
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
)

func findLinuxWindowBinary() string {
	if exe, err := os.Executable(); err == nil {
		dir := filepath.Dir(exe)
		candidates := []string{
			filepath.Join(dir, "lirava-window"),
			filepath.Join(dir, "..", "native", "linux", "lirava-window"),
			filepath.Join(dir, "..", "bin", "lirava-window"),
		}
		for _, c := range candidates {
			if info, err := os.Stat(c); err == nil && !info.IsDir() {
				return c
			}
		}
	}
	if p, err := exec.LookPath("lirava-window"); err == nil {
		return p
	}
	return ""
}

// launchWindow opens the native GTK3/WebKit2GTK window if built, otherwise falls back to xdg-open.
func launchWindow(url string, detachOnly bool) error {
	winBin := findLinuxWindowBinary()
	if winBin != "" {
		cmd := exec.Command(winBin, url)
		cmd.Stdout = os.Stdout
		cmd.Stderr = os.Stderr
		if detachOnly {
			return cmd.Start()
		}
		if err := cmd.Run(); err == nil {
			return nil
		}
		// If native window failed to start (e.g. missing GTK display), fall through to xdg-open
	}

	if xdg, err := exec.LookPath("xdg-open"); err == nil {
		if err := exec.Command(xdg, url).Start(); err == nil {
			if detachOnly {
				return nil
			}
			// Keep server running since browser runs out-of-process
			return fmt.Errorf("opened in default browser")
		}
	}

	return fmt.Errorf("no GUI launcher available; open %s manually", url)
}
