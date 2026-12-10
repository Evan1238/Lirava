package discovery

import (
	"encoding/json"
	"fmt"
	"net"
	"os"
	"runtime"
	"sort"
	"strconv"
	"strings"

	"github.com/Evan1238/Lirava/desktop/internal/model"
)

const (
	DefaultDiscoveryPort = 48732
	DiscoverMagicReq     = "LIRAVA_DISCOVER_V1"
	DiscoverMagicHost    = "LIRAVA_HOST_V1"
)

// DiscoveryPort returns the configured UDP discovery port (default 48732).
func DiscoveryPort() int {
	if raw := strings.TrimSpace(os.Getenv("LIRAVA_DISCOVERY_PORT")); raw != "" {
		if p, err := strconv.Atoi(raw); err == nil && p > 0 && p <= 65535 {
			return p
		}
	}
	return DefaultDiscoveryPort
}

// ListLanAddresses returns sorted non-loopback IPv4 interface addresses, prioritizing Wi-Fi/Ethernet LAN IPs.
func ListLanAddresses() []model.LanAddress {
	ifaces, err := net.Interfaces()
	if err != nil {
		return nil
	}
	var out []model.LanAddress
	for _, iface := range ifaces {
		if (iface.Flags & net.FlagUp) == 0 {
			continue
		}
		if (iface.Flags & net.FlagLoopback) != 0 {
			continue
		}
		addrs, err := iface.Addrs()
		if err != nil {
			continue
		}
		for _, addr := range addrs {
			var ip net.IP
			switch v := addr.(type) {
			case *net.IPNet:
				ip = v.IP
			case *net.IPAddr:
				ip = v.IP
			}
			if ip == nil || ip.IsLoopback() {
				continue
			}
			v4 := ip.To4()
			if v4 == nil {
				continue
			}
			out = append(out, model.LanAddress{
				Interface: iface.Name,
				Address:   v4.String(),
			})
		}
	}
	sort.SliceStable(out, func(i, j int) bool {
		return scoreLanAddress(out[i]) < scoreLanAddress(out[j])
	})
	return out
}

func scoreLanAddress(a model.LanAddress) int {
	lower := strings.ToLower(a.Interface)
	for _, prefix := range []string{"docker", "veth", "virbr", "br-", "tun", "wg", "tailscale", "vethernet", "wsl"} {
		if strings.HasPrefix(lower, prefix) || strings.Contains(lower, prefix) {
			return 9
		}
	}
	if strings.HasPrefix(a.Address, "192.168.") {
		return 0
	}
	if strings.HasPrefix(a.Address, "10.") {
		return 1
	}
	if strings.HasPrefix(a.Address, "172.") {
		return 2
	}
	return 5
}

type discoveryReply struct {
	Magic    string `json:"magic"`
	Name     string `json:"name"`
	Port     int    `json:"port"`
	Version  string `json:"version"`
	Platform string `json:"platform"`
}

// Responder listens for UDP LIRAVA_DISCOVER_V1 broadcasts on discoveryPort.
type Responder struct {
	conn *net.UDPConn
}

// StartUdpDiscovery starts the UDP discovery responder and returns a closable Responder.
// If binding fails (e.g. port already in use), it returns a no-op Responder and nil error so startup stays non-fatal.
func StartUdpDiscovery(httpPort int, getDeviceName func() string, version string, discoveryPort int) *Responder {
	if discoveryPort <= 0 {
		return &Responder{}
	}
	addr := &net.UDPAddr{IP: net.IPv4zero, Port: discoveryPort}
	conn, err := net.ListenUDP("udp4", addr)
	if err != nil {
		return &Responder{}
	}
	r := &Responder{conn: conn}
	go r.serve(httpPort, getDeviceName, version)
	return r
}

func (r *Responder) serve(httpPort int, getDeviceName func() string, version string) {
	buf := make([]byte, 2048)
	for {
		n, remoteAddr, err := r.conn.ReadFromUDP(buf)
		if err != nil {
			return
		}
		text := strings.TrimSpace(string(buf[:n]))
		if !strings.HasPrefix(text, DiscoverMagicReq) {
			continue
		}
		name := ""
		if getDeviceName != nil {
			name = strings.TrimSpace(getDeviceName())
		}
		if name == "" {
			if h, err := os.Hostname(); err == nil {
				name = h
			}
		}
		if name == "" {
			name = fmt.Sprintf("Lirava %s", runtime.GOOS)
		}
		payload, err := json.Marshal(discoveryReply{
			Magic:    DiscoverMagicHost,
			Name:     name,
			Port:     httpPort,
			Version:  version,
			Platform: runtime.GOOS,
		})
		if err != nil {
			continue
		}
		_, _ = r.conn.WriteToUDP(payload, remoteAddr)
	}
}

// Close stops the UDP discovery listener.
func (r *Responder) Close() {
	if r != nil && r.conn != nil {
		_ = r.conn.Close()
	}
}
