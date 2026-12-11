# Third-party code

## usque

`tunnel/keys.go` and `tunnel/connect.go` contain code adapted from
[usque](https://github.com/Diniboy1123/usque) v1.5.0, and the app links
usque's `api` and `config` packages.

> The MIT License (MIT)
>
> Copyright © 2025, github.com/Diniboy1123
>
> Permission is hereby granted, free of charge, to any person obtaining a copy
> of this software and associated documentation files (the “Software”), to
> deal in the Software without restriction, including without limitation the
> rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
> sell copies of the Software, and to permit persons to whom the Software is
> furnished to do so, subject to the following conditions:
>
> The above copyright notice and this permission notice shall be included in
> all copies or substantial portions of the Software.
>
> THE SOFTWARE IS PROVIDED “AS IS”, WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
> IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
> FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
> AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
> LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
> FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
> IN THE SOFTWARE.

## Go modules compiled into the app

From `go list -deps` on `tunnel/`; each module's licence file is in the Go
module cache.

| Module | Licence |
|---|---|
| github.com/Diniboy1123/usque | MIT |
| github.com/Diniboy1123/connect-ip-go | MIT |
| github.com/quic-go/quic-go | MIT |
| github.com/quic-go/qpack | MIT |
| golang.zx2c4.com/wireguard | MIT |
| github.com/dunglas/httpsfv | BSD-3-Clause |
| github.com/songgao/water | BSD-3-Clause |
| github.com/yosida95/uritemplate/v3 | BSD-3-Clause |
| golang.org/x/crypto, exp, net, sys, text, time | BSD-3-Clause |
| github.com/google/btree | Apache-2.0 |
| gvisor.dev/gvisor | Apache-2.0 |

## China's IP ranges

`app/src/main/assets/china-ipv4.txt` and `china-ipv6.txt`: APNIC's
allocations to CN, copied from the cos project (`pmos/`).
