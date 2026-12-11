// Package tunnel is cowarp's Go side, bound into the Android app with
// gomobile: Cloudflare WARP over MASQUE (HTTP/3), using usque
// (github.com/Diniboy1123/usque), carrying the packets of the tun device
// Android's VpnService gives the app.
//
// One session at a time: Start takes the tun device and keeps a MASQUE
// connection to Cloudflare up until Stop, reconnecting whenever it drops.
// Reconnect drops the current connection on purpose (the app's watchdog
// calls it when traffic stops getting through).
package tunnel

import (
	"context"
	"crypto/ecdsa"
	"encoding/json"
	"errors"
	"fmt"
	"log"
	"net"
	"os"
	"sync"
	"sync/atomic"
	"syscall"
	"time"

	connectip "github.com/Diniboy1123/connect-ip-go"
	"github.com/Diniboy1123/usque/api"
	"github.com/Diniboy1123/usque/config"
)

// Protector keeps a socket out of the VPN: VpnService.protect.
type Protector interface {
	Protect(fd int32) bool
}

// Listener hears the session's state and log lines. Called from Go's
// threads, not Android's main thread.
type Listener interface {
	OnState(state string)
	OnLog(line string)
}

// The session's states, as Listener.OnState gives them.
const (
	StateConnecting = "connecting"
	StateConnected  = "connected"
	StateStopped    = "stopped"
)

const (
	keepalive    = 30 * time.Second
	maxBackoff   = 15 * time.Second
	stopWait     = 5 * time.Second
	endpointPort = 443
)

var (
	mu      sync.Mutex
	current *session
)

// account is what a session needs from usque.json.
type account struct {
	privKey  *ecdsa.PrivateKey
	peerKey  *ecdsa.PublicKey
	endpoint *net.UDPAddr
}

func parseConfig(configJSON string) (*account, error) {
	var cfg config.Config
	if err := json.Unmarshal([]byte(configJSON), &cfg); err != nil {
		return nil, fmt.Errorf("config: %v", err)
	}
	privKey, err := parsePrivateKey(cfg.PrivateKey)
	if err != nil {
		return nil, err
	}
	peerKey, err := parseEndpointKey(cfg.EndpointPubKey)
	if err != nil {
		return nil, err
	}
	ip := net.ParseIP(cfg.EndpointV4)
	if ip == nil {
		return nil, fmt.Errorf("config: endpoint_v4 %q isn't an address", cfg.EndpointV4)
	}
	if net.ParseIP(cfg.IPv4) == nil {
		return nil, fmt.Errorf("config: ipv4 %q isn't an address", cfg.IPv4)
	}
	return &account{privKey, peerKey, &net.UDPAddr{IP: ip, Port: endpointPort}}, nil
}

// CheckConfig says whether a usque.json can be used, and if not, why.
func CheckConfig(configJSON string) error {
	_, err := parseConfig(configJSON)
	return err
}

// Start runs a session on the tun device tunFd (from
// ParcelFileDescriptor.detachFd: the session owns it and closes it),
// stopping any session already running. It returns once the session has
// started; the connection comes up in the background.
func Start(configJSON string, tunFd int32, mtu int32, p Protector, l Listener) error {
	Stop()
	acct, err := parseConfig(configJSON)
	if err != nil {
		syscall.Close(int(tunFd))
		return err
	}
	// Non-blocking, so that Go's poller runs it and closing it ends a read.
	if err := syscall.SetNonblock(int(tunFd), true); err != nil {
		syscall.Close(int(tunFd))
		return fmt.Errorf("tun: %v", err)
	}
	ctx, cancel := context.WithCancel(context.Background())
	s := &session{
		ctx:    ctx,
		cancel: cancel,
		dev:    os.NewFile(uintptr(tunFd), "tun"),
		mtu:    int(mtu),
		acct:   acct,
		p:      p,
		l:      l,
		done:   make(chan struct{}),
	}
	mu.Lock()
	current = s
	mu.Unlock()
	go s.run()
	return nil
}

// Stop ends the session, if one is running, and closes its tun device.
func Stop() {
	mu.Lock()
	s := current
	current = nil
	mu.Unlock()
	if s == nil {
		return
	}
	s.cancel()
	if c := s.conn.Load(); c != nil {
		c.close()
	}
	s.dev.Close()
	select {
	case <-s.done:
	case <-time.After(stopWait):
		log.Printf("cowarp: session still stopping after %v", stopWait)
	}
}

// Reconnect drops the session's current connection to Cloudflare; the
// session then connects again.
func Reconnect() {
	mu.Lock()
	s := current
	mu.Unlock()
	if s == nil {
		return
	}
	if c := s.conn.Load(); c != nil {
		s.logf("reconnecting")
		c.close()
	}
}

type session struct {
	ctx    context.Context
	cancel context.CancelFunc
	dev    *os.File
	mtu    int
	acct   *account
	p      Protector
	l      Listener
	conn   atomic.Pointer[conn] // nil while connecting
	done   chan struct{}
}

func (s *session) logf(format string, args ...any) {
	line := fmt.Sprintf(format, args...)
	log.Print("cowarp: " + line)
	s.l.OnLog(line)
}

// sleep waits d, or less if the session ends.
func (s *session) sleep(d time.Duration) {
	select {
	case <-s.ctx.Done():
	case <-time.After(d):
	}
}

func (s *session) run() {
	defer close(s.done)
	defer s.l.OnState(StateStopped)
	go s.readDevice()

	backoff := time.Second
	for s.ctx.Err() == nil {
		s.l.OnState(StateConnecting)
		c, err := s.connect()
		if err != nil {
			if s.ctx.Err() != nil {
				break
			}
			s.logf("can't connect to %v: %v (again in %v)", s.acct.endpoint, err, backoff)
			s.sleep(backoff)
			backoff = min(2*backoff, maxBackoff)
			continue
		}
		backoff = time.Second
		s.conn.Store(c)
		s.logf("connected to %v", s.acct.endpoint)
		s.l.OnState(StateConnected)
		err = s.readConn(c)
		s.conn.Store(nil)
		c.close()
		if s.ctx.Err() != nil {
			break
		}
		s.logf("connection lost: %v", err)
		s.sleep(time.Second)
	}
}

func (s *session) connect() (*conn, error) {
	// A new certificate each time: they last 24 hours.
	cert, err := generateCert(s.acct.privKey)
	if err != nil {
		return nil, err
	}
	tlsConfig, err := api.PrepareTlsConfig(s.acct.privKey, s.acct.peerKey, cert, connectSNI)
	if err != nil {
		return nil, err
	}
	return connect(s.ctx, tlsConfig, s.acct.endpoint, keepalive, s.p)
}

// readDevice sends what apps send (the tun device's packets) to Cloudflare,
// for the whole session. While there's no connection, packets are dropped.
func (s *session) readDevice() {
	buf := make([]byte, max(s.mtu, 1500)+64)
	for {
		n, err := s.dev.Read(buf)
		if err != nil {
			if s.ctx.Err() == nil {
				s.logf("tun device: %v", err)
				s.cancel()
				if c := s.conn.Load(); c != nil {
					c.close()
				}
			}
			return
		}
		c := s.conn.Load()
		if c == nil {
			continue
		}
		icmp, err := c.ip.WritePacket(buf[:n])
		if err != nil {
			if errors.As(err, new(*connectip.CloseError)) {
				c.close()
			}
			continue
		}
		if len(icmp) > 0 {
			s.dev.Write(icmp)
		}
	}
}

// readConn sends what comes back from Cloudflare to the tun device, until
// the connection ends.
func (s *session) readConn(c *conn) error {
	buf := make([]byte, max(s.mtu, 1500)+64)
	errs := 0
	for {
		n, err := c.ip.ReadPacket(buf, true)
		if err != nil {
			if c.closed.Load() || errors.As(err, new(*connectip.CloseError)) {
				return err
			}
			// A bad packet: skip it, unless nothing but errors come.
			if errs++; errs > 100 {
				return err
			}
			continue
		}
		errs = 0
		if _, err := s.dev.Write(buf[:n]); err != nil {
			return fmt.Errorf("tun device: %v", err)
		}
	}
}
