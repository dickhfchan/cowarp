package tunnel

import (
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/x509"
	"encoding/base64"
	"encoding/json"
	"encoding/pem"
	"strings"
	"testing"

	"github.com/Diniboy1123/usque/config"
)

// testConfig makes a usque.json like `usque register` writes, with fresh keys.
func testConfig(t *testing.T) config.Config {
	t.Helper()
	priv, _, err := generateEcKeyPair()
	if err != nil {
		t.Fatal(err)
	}
	peer, err := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	if err != nil {
		t.Fatal(err)
	}
	peerDER, err := x509.MarshalPKIXPublicKey(&peer.PublicKey)
	if err != nil {
		t.Fatal(err)
	}
	return config.Config{
		PrivateKey:     base64.StdEncoding.EncodeToString(priv),
		EndpointV4:     "162.159.198.1",
		EndpointV6:     "2606:4700:103::1",
		EndpointPubKey: string(pem.EncodeToMemory(&pem.Block{Type: "PUBLIC KEY", Bytes: peerDER})),
		IPv4:           "172.16.0.2",
		IPv6:           "2606:4700:110:8a36::1",
	}
}

func encode(t *testing.T, cfg config.Config) string {
	t.Helper()
	b, err := json.Marshal(cfg)
	if err != nil {
		t.Fatal(err)
	}
	return string(b)
}

func TestParseConfig(t *testing.T) {
	acct, err := parseConfig(encode(t, testConfig(t)))
	if err != nil {
		t.Fatal(err)
	}
	if got := acct.endpoint.String(); got != "162.159.198.1:443" {
		t.Errorf("endpoint %s, want 162.159.198.1:443", got)
	}
	// A client certificate can be made from the key.
	if _, err := generateCert(acct.privKey); err != nil {
		t.Error(err)
	}
}

func TestCheckConfigRejects(t *testing.T) {
	for name, change := range map[string]func(*config.Config){
		"private key":  func(c *config.Config) { c.PrivateKey = "bm90IGEga2V5" },
		"endpoint key": func(c *config.Config) { c.EndpointPubKey = "nope" },
		"endpoint":     func(c *config.Config) { c.EndpointV4 = "" },
		"address":      func(c *config.Config) { c.IPv4 = "" },
	} {
		cfg := testConfig(t)
		change(&cfg)
		if err := CheckConfig(encode(t, cfg)); err == nil {
			t.Errorf("%s: bad config accepted", name)
		}
	}
	if err := CheckConfig("{"); err == nil || !strings.HasPrefix(err.Error(), "config:") {
		t.Errorf("broken JSON: %v", err)
	}
}

func TestStopWithoutSession(t *testing.T) {
	Stop()
	Reconnect()
}
