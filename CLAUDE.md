# cowarp

An Android / Android TV VPN app: Cloudflare WARP over MASQUE (HTTP/3), for
networks where WireGuard to WARP is blocked, as in China. The plan, layout,
build and use are in README.md.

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
- Each device registers its own WARP account in the app; a `usque.json`
  pushed with adb to `/sdcard/Android/data/dev.cowarp/files/` is imported
  instead (registering may not reach Cloudflare from China).
- TV: Xiaomi TV Box S 3rd Gen (Google TV). Confirm its Android version and
  ABI with `adb shell getprop ro.build.version.release` and
  `ro.product.cpu.abilist` once connected.
- First version: tunnel, watchdog, China route list, per-app exclusion.
  China DNS comes after.
- No AndroidX or other libraries: framework widgets, Kotlin, the Go AAR.
- The tunnel's UDP socket is `VpnService.protect`ed (the Go side calls back
  into Kotlin), instead of cos's direct route to `162.159.198.0/24`; the
  app's own traffic goes through the VPN, so the watchdog's check does too.
- The LAN (RFC 1918, link-local, multicast) always skips the VPN: casting.
- Route budget: a VPN's routes go to the system in one binder call (1 MB).
  Android 13+ tries all of China's ranges, then falls back to a compact
  list (IPv4 /20 and bigger: 1,672 ranges, 99% of the addresses; all
  2,019 IPv6). Before 13: the complement of the compact IPv4 list (3,329
  routes); IPv6 then skips only the LAN.
- The client certificate is made anew for each connection (it lasts 24 h).

## Code

See README.md (layout, build, use). `tunnel/` is the Go side (usque's
`api` package plus code adapted from its `internal`: see THIRD_PARTY.md);
`app/` the Android app. `./gradlew :app:assembleDebug` runs gomobile first
(task `goBind`); Go tests with `go test ./...` in `tunnel/`, route tests
with `./gradlew :app:testDebugUnitTest`.

## Still open

- App id: `dev.cowarp` for now (hard to change once installed), and a
  release signing key; only debug builds so far.
- Not yet run on a device: needs the box over adb (Wireless debugging).

## Toolchain (this Mac)

Everything is on the Lexar SSD under `/Volumes/Lexar/dev`, not the internal
disk and not Homebrew; `~/.zshrc` sets the paths. No Android Studio.

- JDK 17 (Temurin): `jdk-17/Contents/Home` (`JAVA_HOME`).
- Go 1.27: `go/`; `GOPATH` `gopath/` (`~/go` links there), `GOCACHE`
  `cache/go-build`. gomobile and gobind in `~/go/bin`.
- Android SDK: `android-sdk/` (`ANDROID_HOME`): platform `android-37.0`,
  build-tools 36.0.0 (the Android Gradle plugin's own, which it installed)
  and 37.0.0, NDK 30.0.16248370 (`ANDROID_NDK_HOME`), platform-tools.
- Gradle 9.9.4: `gradle-9.9.4/` (only to create the wrapper); `~/.gradle`
  links to `gradle/`. Use `./gradlew`.
- Maven Central sometimes drops connections from here; Gradle's
  `-Dorg.gradle.internal.repository.max.retries=10` gets through.
- `adb` on the PATH is Homebrew's (same version as the SDK's).

## Rules

- Never commit WARP account configs (`usque.json`): they hold a private key.
- The remote is `origin` (github.com/dickhfchan/cowarp, public): push only
  when asked, and never anything private.
