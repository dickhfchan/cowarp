package tunnel

import (
	"encoding/base64"
	"encoding/json"
	"errors"
	"fmt"
	"net"

	"github.com/Diniboy1123/usque/api"
	"github.com/Diniboy1123/usque/config"
)

// Register makes a new WARP account for this device, as `usque register`
// does (which accepts Cloudflare's terms of service,
// https://www.cloudflare.com/application/terms/), and returns its config
// in usque's usque.json format. The config holds the account's private key.
func Register(deviceName string) (string, error) {
	acct, err := api.Register("PC", "en_US", "", true)
	if err != nil {
		return "", fmt.Errorf("register: %v", err)
	}
	privKey, pubKey, err := generateEcKeyPair()
	if err != nil {
		return "", err
	}
	enrolled, apiErr, err := api.EnrollKey(acct, pubKey, deviceName)
	if err != nil {
		if apiErr != nil {
			return "", fmt.Errorf("enroll key: %v (%s)", err, apiErr.ErrorsAsString("; "))
		}
		return "", fmt.Errorf("enroll key: %v", err)
	}
	if len(enrolled.Config.Peers) == 0 {
		return "", errors.New("enroll key: no endpoint in Cloudflare's answer")
	}
	peer := enrolled.Config.Peers[0]
	// Endpoints come as "162.159.198.1:0" and "[2606:4700:103::1]:0".
	v4, _, err := net.SplitHostPort(peer.Endpoint.V4)
	if err != nil {
		return "", fmt.Errorf("endpoint %q: %v", peer.Endpoint.V4, err)
	}
	v6, _, _ := net.SplitHostPort(peer.Endpoint.V6)

	cfg := config.Config{
		PrivateKey:     base64.StdEncoding.EncodeToString(privKey),
		EndpointV4:     v4,
		EndpointV6:     v6,
		EndpointPubKey: peer.PublicKey,
		License:        enrolled.Account.License,
		ID:             enrolled.ID,
		AccessToken:    acct.Token,
		IPv4:           enrolled.Config.Interface.Addresses.V4,
		IPv6:           enrolled.Config.Interface.Addresses.V6,
	}
	out, err := json.MarshalIndent(cfg, "", "  ")
	if err != nil {
		return "", err
	}
	if err := CheckConfig(string(out)); err != nil {
		return "", err
	}
	return string(out), nil
}
