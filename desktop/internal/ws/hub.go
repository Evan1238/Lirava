package ws

import (
	"crypto/rand"
	"encoding/hex"
	"encoding/json"
	"net/http"
	"sync"
	"time"

	"github.com/Evan1238/Lirava/desktop/internal/model"
	"github.com/gorilla/websocket"
)

// AuthResult identifies an authenticated WebSocket or HTTP client.
type AuthResult struct {
	OK         bool
	Kind       string // "desktop" | "phone"
	DeviceName string
	Token      string
}

// Client represents one connected WebSocket peer.
type Client struct {
	ID         string
	Kind       string
	DeviceName string
	Token      string
	conn       *websocket.Conn
	sendMu     sync.Mutex
	closed     bool
}

// SendJSON sends a JSON object frame to this client.
func (c *Client) SendJSON(v any) error {
	payload, err := json.Marshal(v)
	if err != nil {
		return err
	}
	c.sendMu.Lock()
	defer c.sendMu.Unlock()
	if c.closed {
		return nil
	}
	_ = c.conn.SetWriteDeadline(time.Now().Add(5 * time.Second))
	return c.conn.WriteMessage(websocket.TextMessage, payload)
}

// Close closes the WebSocket connection cleanly.
func (c *Client) Close() {
	c.sendMu.Lock()
	if c.closed {
		c.sendMu.Unlock()
		return
	}
	c.closed = true
	_ = c.conn.Close()
	c.sendMu.Unlock()
}

// Hub manages connected desktop and phone WebSocket clients.
type Hub struct {
	mu        sync.RWMutex
	clients   map[string]*Client
	upgrader  websocket.Upgrader
	authorize func(*http.Request) AuthResult
	onConnect func(*Client)
	onMessage func(*Client, map[string]any)
	onClose   func(*Client)
}

// NewHub creates a WebSocket Hub.
func NewHub(
	authorize func(*http.Request) AuthResult,
	onConnect func(*Client),
	onMessage func(*Client, map[string]any),
	onClose func(*Client),
) *Hub {
	return &Hub{
		clients: make(map[string]*Client),
		upgrader: websocket.Upgrader{
			ReadBufferSize:  4096,
			WriteBufferSize: 4096,
			CheckOrigin:     func(r *http.Request) bool { return true },
		},
		authorize: authorize,
		onConnect: onConnect,
		onMessage: onMessage,
		onClose:   onClose,
	}
}

func randomID() string {
	b := make([]byte, 12)
	_, _ = rand.Read(b)
	return hex.EncodeToString(b)
}

// ServeHTTP handles WebSocket upgrades at /ws.
func (h *Hub) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	auth := h.authorize(r)
	if !auth.OK {
		http.Error(w, "Unauthorized", http.StatusUnauthorized)
		return
	}
	conn, err := h.upgrader.Upgrade(w, r, nil)
	if err != nil {
		return
	}

	devName := auth.DeviceName
	if devName == "" {
		if auth.Kind == "phone" {
			devName = "Android Phone"
		} else {
			devName = "Desktop UI"
		}
	}

	client := &Client{
		ID:         randomID(),
		Kind:       auth.Kind,
		DeviceName: devName,
		Token:      auth.Token,
		conn:       conn,
	}

	h.mu.Lock()
	h.clients[client.ID] = client
	h.mu.Unlock()

	if h.onConnect != nil {
		h.onConnect(client)
	}

	go h.readPump(client)
}

func (h *Hub) readPump(client *Client) {
	defer func() {
		client.Close()
		h.mu.Lock()
		delete(h.clients, client.ID)
		h.mu.Unlock()
		if h.onClose != nil {
			h.onClose(client)
		}
	}()

	for {
		_, data, err := client.conn.ReadMessage()
		if err != nil {
			return
		}
		var msg map[string]any
		if err := json.Unmarshal(data, &msg); err != nil {
			continue
		}
		if h.onMessage != nil {
			h.onMessage(client, msg)
		}
	}
}

// BroadcastJSON sends a JSON message to all clients matching predicate (or all if nil).
func (h *Hub) BroadcastJSON(v any, predicate func(*Client) bool) {
	payload, err := json.Marshal(v)
	if err != nil {
		return
	}
	h.mu.RLock()
	targets := make([]*Client, 0, len(h.clients))
	for _, c := range h.clients {
		if predicate != nil && !predicate(c) {
			continue
		}
		targets = append(targets, c)
	}
	h.mu.RUnlock()

	for _, c := range targets {
		c.sendMu.Lock()
		if !c.closed {
			_ = c.conn.SetWriteDeadline(time.Now().Add(5 * time.Second))
			if err := c.conn.WriteMessage(websocket.TextMessage, payload); err != nil {
				c.closed = true
				_ = c.conn.Close()
			}
		}
		c.sendMu.Unlock()
	}
}

// ListConnectedPhones returns active phone WebSocket sessions.
func (h *Hub) ListConnectedPhones() []model.ConnectedPhone {
	h.mu.RLock()
	defer h.mu.RUnlock()
	out := make([]model.ConnectedPhone, 0)
	for _, c := range h.clients {
		if c.Kind == "phone" && !c.closed {
			out = append(out, model.ConnectedPhone{
				ID:         c.ID,
				DeviceName: c.DeviceName,
				Token:      c.Token,
			})
		}
	}
	return out
}

// CloseToken disconnects all WebSocket clients using token.
func (h *Hub) CloseToken(token string) {
	h.mu.RLock()
	var toClose []*Client
	for _, c := range h.clients {
		if c.Token == token {
			toClose = append(toClose, c)
		}
	}
	h.mu.RUnlock()
	for _, c := range toClose {
		c.Close()
	}
}

// CloseAll closes every connected client.
func (h *Hub) CloseAll() {
	h.mu.RLock()
	all := make([]*Client, 0, len(h.clients))
	for _, c := range h.clients {
		all = append(all, c)
	}
	h.mu.RUnlock()
	for _, c := range all {
		c.Close()
	}
}
