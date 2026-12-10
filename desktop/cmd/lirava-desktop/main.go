package main

import (
	"encoding/json"
	"flag"
	"fmt"
	"net/http"
	"os"
	"os/signal"
	"strconv"
	"strings"
	"syscall"
	"time"

	"github.com/Evan1238/Lirava/desktop"
	"github.com/Evan1238/Lirava/desktop/internal/server"
)

func envPort() int {
	if raw := strings.TrimSpace(os.Getenv("PORT")); raw != "" {
		if p, err := strconv.Atoi(raw); err == nil && p > 0 && p <= 65535 {
			return p
		}
	}
	return server.DefaultHTTPPort
}

func checkExistingInstance(port int) bool {
	client := &http.Client{Timeout: 450 * time.Millisecond}
	resp, err := client.Get(fmt.Sprintf("http://127.0.0.1:%d/api/health", port))
	if err != nil {
		return false
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return false
	}
	var health struct {
		OK  bool   `json:"ok"`
		App string `json:"app"`
	}
	if err := json.NewDecoder(resp.Body).Decode(&health); err != nil {
		return false
	}
	return health.OK && health.App == "Lirava"
}

func main() {
	portFlag := flag.Int("port", envPort(), "HTTP and WebSocket listen port")
	headlessFlag := flag.Bool("headless", os.Getenv("LIRAVA_HEADLESS") == "1", "Run server without opening a desktop window")
	noWindowFlag := flag.Bool("no-window", false, "Alias for --headless")
	noScanFlag := flag.Bool("no-scan", false, "Skip initial local music folder scan on startup")
	flag.Parse()

	headless := *headlessFlag || *noWindowFlag
	port := *portFlag

	// Single-instance check: if Lirava Desktop is already listening on port, open/focus UI and exit.
	if port > 0 && checkExistingInstance(port) {
		url := fmt.Sprintf("http://127.0.0.1:%d", port)
		fmt.Printf("Lirava Desktop already running at %s\n", url)
		if !headless {
			_ = launchWindow(url, true)
		}
		return
	}

	srv, err := server.Start(server.Options{
		Port:     port,
		AutoScan: !*noScanFlag,
		WebFS:    desktop.WebFS(),
		AssetsFS: desktop.AssetsFS(),
	})
	if err != nil {
		fmt.Fprintf(os.Stderr, "Failed to start Lirava Desktop: %v\n", err)
		os.Exit(1)
	}
	defer srv.Close()

	appURL := fmt.Sprintf("http://127.0.0.1:%d", srv.Port())
	fmt.Printf("Lirava Desktop v%s listening on %s\n", server.AppVersion, appURL)

	sigCh := make(chan os.Signal, 2)
	signal.Notify(sigCh, os.Interrupt, syscall.SIGTERM)

	if headless {
		<-sigCh
		return
	}

	winDone := make(chan error, 1)
	go func() {
		winDone <- launchWindow(appURL, false)
	}()

	select {
	case <-sigCh:
		return
	case err := <-winDone:
		if err != nil {
			fmt.Fprintf(os.Stderr, "Window exited (%v); keeping server alive until Ctrl+C\n", err)
			<-sigCh
		}
	}
}
