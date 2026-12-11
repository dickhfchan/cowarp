# cowarp

Cloudflare WARP over MASQUE (HTTP/3) as an Android / Android TV VPN app,
for networks where WireGuard to WARP is blocked, as in China.

Ported from cos's VPN on the OnePlus 6T (postmarketOS), which runs
[usque](https://github.com/Diniboy1123/usque) as a service.

Plan:

- **Tunnel**: usque's Go code built with gomobile into an Android library,
  carrying the traffic of the tun device Android's `VpnService` gives the app.
- **Watchdog**: every 30 s, check that traffic really goes through WARP
  (`https://1.1.1.1/cdn-cgi/trace` says `warp=on`); after 3 failures, reconnect.
- **China direct**: China's IP ranges (APNIC) bypass the VPN; on Android
  older than 13, by routing everything else into it.
- **China DNS**: Chinese domains looked up with AliDNS.
- **TV**: D-pad UI with one switch, launcher banner, start at boot;
  APK for `armeabi-v7a` and `arm64-v8a`.
- **Account**: registered in the app, so each device gets its own key.
