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

## Layout

- `tunnel/`: Go (module `cowarp/tunnel`), built with gomobile into
  `app/libs/tunnel.aar`. Wraps usque: `Start` / `Stop` / `Reconnect` a
  session on the VPN's tun device, `Register` a WARP account,
  `CheckConfig` a `usque.json`.
- `app/`: the Android app, Kotlin with no libraries besides the tunnel.
  `WarpVpnService` (the VPN, its routes and the watchdog), `MainActivity`
  (the TV screen), `AppsActivity` (apps that skip the VPN), `BootReceiver`,
  `Routes` / `Cidrs` (China direct).

## Build

Needs Go, a JDK 17 and the Android SDK with NDK 30.0.16248370
(`ANDROID_HOME`). gomobile is pinned in `tunnel/go.mod`.

    ./gradlew :app:assembleDebug       # builds tunnel.aar first (minutes, the first time)
    ./gradlew :app:testDebugUnitTest   # route arithmetic
    (cd tunnel && go test ./...)

    adb install -r app/build/outputs/apk/debug/app-debug.apk

## Use

Open cowarp, register a WARP account (or push one: see below), turn the VPN
on and allow it. It comes back on at boot while the switch is on.

To use a `usque.json` from `usque register` instead of registering on the
TV: open the app once, then

    adb push usque.json /sdcard/Android/data/dev.cowarp/files/

and open it again: it takes the account and deletes the pushed file.

The log on the right of the screen, or `adb logcat -s cowarp GoLog`, shows
what the tunnel and the watchdog do.
