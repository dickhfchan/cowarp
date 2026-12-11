package tunnel

// connect is usque's api.ConnectTunnel (github.com/Diniboy1123/usque,
// api/masque.go; copyright © 2025 github.com/Diniboy1123, MIT licence, see
// THIRD_PARTY.md), changed so that the UDP socket to Cloudflare is handed
// to Android's VpnService.protect before use: it must go straight out,
// never into the VPN it carries.

import (
	"context"
	"crypto/tls"
	"errors"
	"fmt"
	"net"
	"net/http"
	"sync"
	"sync/atomic"
	"syscall"
	"time"

	connectip "github.com/Diniboy1123/connect-ip-go"
	"github.com/quic-go/quic-go"
	"github.com/quic-go/quic-go/http3"
	"github.com/yosida95/uritemplate/v3"
)

// How long a connection attempt may take before it's abandoned.
const connectTimeout = 20 * time.Second

// conn is one MASQUE connection to Cloudflare.
type conn struct {
	udp    *net.UDPConn
	quic   *quic.Conn
	tr     *http3.Transport
	ip     *connectip.Conn
	closed atomic.Bool
	once   sync.Once
}

// close ends the connection; safe to call more than once, from any goroutine.
func (c *conn) close() {
	c.once.Do(func() {
		c.closed.Store(true)
		if c.ip != nil {
			c.ip.Close()
		}
		if c.tr != nil {
			c.tr.Close()
		}
		if c.quic != nil {
			c.quic.CloseWithError(0, "")
		}
		if c.udp != nil {
			c.udp.Close()
		}
	})
}

// protectedUDP opens a UDP socket that bypasses the VPN.
func protectedUDP(ctx context.Context, endpoint *net.UDPAddr, p Protector) (*net.UDPConn, error) {
	network, local := "udp4", "0.0.0.0:0"
	if endpoint.IP.To4() == nil {
		network, local = "udp6", "[::]:0"
	}
	lc := net.ListenConfig{Control: func(_, _ string, rc syscall.RawConn) error {
		ok := false
		if err := rc.Control(func(fd uintptr) { ok = p.Protect(int32(fd)) }); err != nil {
			return err
		}
		if !ok {
			return errors.New("VpnService.protect refused the socket")
		}
		return nil
	}}
	pc, err := lc.ListenPacket(ctx, network, local)
	if err != nil {
		return nil, err
	}
	return pc.(*net.UDPConn), nil
}

// connect sets up a Connect-IP tunnel with Cloudflare's MASQUE endpoint.
func connect(ctx context.Context, tlsConfig *tls.Config, endpoint *net.UDPAddr, keepalive time.Duration, p Protector) (*conn, error) {
	c := &conn{}
	var err error
	if c.udp, err = protectedUDP(ctx, endpoint, p); err != nil {
		return nil, err
	}

	// Give up on an attempt that hangs (Cloudflare unreachable, packets dropped).
	dialCtx, cancel := context.WithTimeout(ctx, connectTimeout)
	defer cancel()
	c.quic, err = quic.Dial(dialCtx, c.udp, endpoint, tlsConfig, quicConfig(keepalive))
	if err != nil {
		c.close()
		return nil, err
	}
	timer := time.AfterFunc(connectTimeout, c.close)
	defer timer.Stop()

	c.tr = &http3.Transport{
		EnableDatagrams: true,
		AdditionalSettings: map[uint64]uint64{
			// SETTINGS_H3_DATAGRAM_00: deprecated, but Cloudflare's own
			// client still sends it.
			0x276: 1,
		},
		DisableCompression: true,
	}
	hconn := c.tr.NewClientConn(c.quic)

	headers := http.Header{"User-Agent": []string{""}}
	template := uritemplate.MustNew(connectURI)
	ipConn, rsp, err := connectip.Dial(ctx, hconn, template, "cf-connect-ip", headers, true)
	if err != nil {
		c.close()
		if err.Error() == "CRYPTO_ERROR 0x131 (remote): tls: access denied" {
			return nil, errors.New("Cloudflare refused the key: the account's key isn't enrolled")
		}
		return nil, fmt.Errorf("connect-ip: %v", err)
	}
	c.ip = ipConn
	if rsp.StatusCode != http.StatusOK {
		c.close()
		return nil, fmt.Errorf("connect-ip: %s", rsp.Status)
	}
	return c, nil
}
