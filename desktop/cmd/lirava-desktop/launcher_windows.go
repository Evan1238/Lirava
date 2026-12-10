//go:build windows

package main

import (
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
)

func findEdgeExecutable() string {
	var candidates []string
	if pf86 := os.Getenv("ProgramFiles(x86)"); pf86 != "" {
		candidates = append(candidates, filepath.Join(pf86, "Microsoft", "Edge", "Application", "msedge.exe"))
	}
	if pf := os.Getenv("ProgramFiles"); pf != "" {
		candidates = append(candidates, filepath.Join(pf, "Microsoft", "Edge", "Application", "msedge.exe"))
	}
	if local := os.Getenv("LocalAppData"); local != "" {
		candidates = append(candidates, filepath.Join(local, "Microsoft", "Edge", "Application", "msedge.exe"))
	}
	for _, c := range candidates {
		if info, err := os.Stat(c); err == nil && !info.IsDir() {
			return c
		}
	}
	if p, err := exec.LookPath("msedge.exe"); err == nil {
		return p
	}
	return ""
}

// launchWindow opens Microsoft Edge WebView2 chromeless --app window, falling back to default browser.
func launchWindow(url string, detachOnly bool) error {
	if edge := findEdgeExecutable(); edge != "" {
		profileDir := filepath.Join(os.TempDir(), "LiravaDesktopWebView2")
		if local := os.Getenv("LocalAppData"); local != "" {
			profileDir = filepath.Join(local, "LiravaDesktop", "WebView2")
		}
		_ = os.MkdirAll(profileDir, 0o755)
		args := []string{
			"--app=" + url,
			"--user-data-dir=" + profileDir,
			"--class=LiravaMusic",
			"--window-size=1360,860",
			"--no-first-run",
			"--disable-features=msEdgeOnboardedDefaultBrowserPrompt",
		}
		cmd := exec.Command(edge, args...)
		if err := cmd.Start(); err == nil {
			if detachOnly {
				return nil
			}
			// Edge --app may exit immediately if delegating to existing Edge process; keep backend alive.
			_ = cmd.Wait()
			return fmt.Errorf("Edge window detached")
		}
	}

	// Fallback to Windows default browser
	if err := exec.Command("rundll32", "url.dll,FileProtocolHandler", url).Start(); err == nil {
		if detachOnly {
			return nil
		}
		return fmt.Errorf("opened in default browser")
	}

	return fmt.Errorf("no Windows browser launcher available; open %s manually", url)
}
