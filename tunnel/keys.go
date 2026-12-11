package tunnel

// Helpers from usque's internal package (github.com/Diniboy1123/usque,
// internal/utils.go and internal/consts.go), which Go doesn't let other
// modules import. Copyright © 2025 github.com/Diniboy1123, MIT licence
// (see THIRD_PARTY.md).

import (
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/x509"
	"encoding/base64"
	"encoding/pem"
	"errors"
	"fmt"
	"math/big"
	"time"

	"github.com/quic-go/quic-go"
)

const (
	connectSNI = "consumer-masque.cloudflareclient.com"
	connectURI = "https://cloudflareaccess.com"
)

// generateEcKeyPair makes a P-256 key pair: the private key as ASN.1 DER,
// the public key as PKIX DER.
func generateEcKeyPair() ([]byte, []byte, error) {
	privKey, err := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	if err != nil {
		return nil, nil, err
	}
	priv, err := x509.MarshalECPrivateKey(privKey)
	if err != nil {
		return nil, nil, err
	}
	pub, err := x509.MarshalPKIXPublicKey(&privKey.PublicKey)
	if err != nil {
		return nil, nil, err
	}
	return priv, pub, nil
}

// generateCert makes the self-signed client certificate Cloudflare expects,
// valid for 24 hours: a new one is made for every connection.
func generateCert(privKey *ecdsa.PrivateKey) ([][]byte, error) {
	cert, err := x509.CreateCertificate(rand.Reader, &x509.Certificate{
		SerialNumber: big.NewInt(0),
		NotBefore:    time.Now(),
		NotAfter:     time.Now().Add(24 * time.Hour),
	}, &x509.Certificate{}, &privKey.PublicKey, privKey)
	if err != nil {
		return nil, err
	}
	return [][]byte{cert}, nil
}

// quicConfig is usque's default QUIC configuration, with path MTU discovery.
func quicConfig(keepalive time.Duration) *quic.Config {
	return &quic.Config{
		EnableDatagrams: true,
		KeepAlivePeriod: keepalive,
	}
}

// parsePrivateKey reads usque.json's private_key: base64 of ASN.1 DER.
func parsePrivateKey(b64 string) (*ecdsa.PrivateKey, error) {
	der, err := base64.StdEncoding.DecodeString(b64)
	if err != nil {
		return nil, fmt.Errorf("private key: %v", err)
	}
	key, err := x509.ParseECPrivateKey(der)
	if err != nil {
		return nil, fmt.Errorf("private key: %v", err)
	}
	return key, nil
}

// parseEndpointKey reads usque.json's endpoint_pub_key: PEM of PKIX.
func parseEndpointKey(pemText string) (*ecdsa.PublicKey, error) {
	block, _ := pem.Decode([]byte(pemText))
	if block == nil {
		return nil, errors.New("endpoint public key: not PEM")
	}
	key, err := x509.ParsePKIXPublicKey(block.Bytes)
	if err != nil {
		return nil, fmt.Errorf("endpoint public key: %v", err)
	}
	ec, ok := key.(*ecdsa.PublicKey)
	if !ok {
		return nil, errors.New("endpoint public key: not ECDSA")
	}
	return ec, nil
}
