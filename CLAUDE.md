# cowarp

An Android / Android TV VPN app: Cloudflare WARP over MASQUE (HTTP/3), for
networks where WireGuard to WARP is blocked, as in China. The plan is in
README.md. No app code exists yet.

## Where it comes from

A port of the VPN in the cos project (`/Volumes/Lexar/projects/cos`, branch
`6T`), which runs on a OnePlus 6T with postmarketOS. The originals, in
`/Volumes/Lexar/projects/cos/pmos/`, are the reference for behaviour:

- `setup-warp-masque.sh`: installs usque and its config (`/etc/cos/usque.json`,
  from `usque register`), makes the NetworkManager tun connection: tunnel
  addresses from the config, routes `0.0.0.0/1, 128.0.0.0/1` (and `::/1, 8000::/1`),
  DNS 1.1.1.1 / 2606:4700:4700::1111.
- `cos-warp.service`: `usque nativetun -c /etc/cos/usque.json -n cos-warp
  --no-iproute2 --always-reconnect`.
- `71-cos-warp`: starts/stops usque with the connection; MTU 1280; asks for
  the direct route to Cloudflare's MASQUE endpoint first.
- `70-cos-china-direct`: China's ranges (`china-ipv4.txt`, `china-ipv6.txt`,
  APNIC allocations to CN) and Cloudflare's MASQUE endpoint `162.159.198.0/24`
  go straight out, not into the tunnel. Can be switched off.
- `cos-china-dns.conf`: `.cn`, qq.com, wechat.com, weixin.com, tencent.com,
  tenpay.com, ... looked up with AliDNS 223.5.5.5.
- `cos-warp-watchdog`: every 30 s while the VPN is on, checks
  `https://1.1.1.1/cdn-cgi/trace` says `warp=on`; after 3 failures in a row,
  reconnects. usque can stay "connected" while nothing gets through.

usque: https://github.com/Diniboy1123/usque (Go).

## The working reference device

The 6T runs this VPN and can be used to compare behaviour:
`ssh oneplus6t` (user `cos`, key `~/.ssh/cos_6t`, 172.16.42.1 over USB
networking; the alias is in `~/.ssh/config`). The VPN is switched on and off
in cos; on the phone, `systemctl status cos-warp cos-warp-watchdog` and
`journalctl -u cos-warp-watchdog` show its state.

## Decisions so far

- Tunnel: usque's Go code built with gomobile into an Android library,
  driving the tun fd from `VpnService`.
- TVs: D-pad UI with one switch, launcher banner, start at boot (always-on
  VPN settings are usually hidden on Android TV); APK for `armeabi-v7a` and
  `arm64-v8a`.
- China direct: `excludeRoute` needs Android 13; older devices get the
  complement of China's ranges as included routes (or per-app exclusion).
- Each device registers its own WARP account in the app.

## Still open

- Which TV(s) and Android version(s) (`adb shell getprop ro.build.version.release`).
- What goes in the first version: tunnel + per-app exclusion only, or China
  route list and China DNS from the start.
- Whether the Android SDK / Android Studio and Go are installed on this Mac.

## Rules

- Never commit WARP account configs (`usque.json`): they hold a private key.
- The repo has no remote; don't push or add one unless asked.
