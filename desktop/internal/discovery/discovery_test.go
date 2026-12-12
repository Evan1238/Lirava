package discovery_test

import (
	"encoding/json"
	"net"
	"testing"
	"time"

	"github.com/Evan1238/Lirava/desktop/internal/discovery"
)

func TestUdpDiscoveryResponder(t *testing.T) {
	probeConn, err := net.ListenUDP("udp4", &net.UDPAddr{IP: net.IPv4(127, 0, 0, 1), Port: 0})
	if err != nil {
		t.Fatal(err)
	}
	probeConn.Close()

	// Pick a high ephemeral UDP port for isolated testing
	ln, err := net.ListenUDP("udp4", &net.UDPAddr{IP: net.IPv4zero, Port: 0})
	if err != nil {
		t.Fatal(err)
	}
	testPort := ln.LocalAddr().(*net.UDPAddr).Port
	ln.Close()

	resp := discovery.StartUdpDiscovery(48731, func() string { return "TestHost" }, "2.3.0", testPort)
	defer resp.Close()

	client, err := net.DialUDP("udp4", nil, &net.UDPAddr{IP: net.IPv4(127, 0, 0, 1), Port: testPort})
	if err != nil {
		t.Fatal(err)
	}
	defer client.Close()
	_ = client.SetDeadline(time.Now().Add(2 * time.Second))

	if _, err := client.Write([]byte(discovery.DiscoverMagicReq)); err != nil {
		t.Fatal(err)
	}
	buf := make([]byte, 1024)
	n, err := client.Read(buf)
	if err != nil {
		t.Fatalf("expected UDP discovery response, got err: %v", err)
	}
	var reply struct {
		Magic   string `json:"magic"`
		Name    string `json:"name"`
		Port    int    `json:"port"`
		Version string `json:"version"`
	}
	if err := json.Unmarshal(buf[:n], &reply); err != nil {
		t.Fatal(err)
	}
	if reply.Magic != discovery.DiscoverMagicHost || reply.Name != "TestHost" || reply.Port != 48731 || reply.Version != "2.3.0" {
		t.Fatalf("unexpected discovery reply: %+v", reply)
	}
}
