# VLESS support

The Android client accepts standard `vless://` share links through **My proxies → Add → VLESS**. The complete link is stored in the encrypted credential fields (on-device and, for signed-in profile sync, encrypted by the API); the server address and port are kept separately for endpoint checks.

Supported link options are TCP (default), WebSocket, gRPC, HTTPUpgrade, H2/HTTP transports, TLS and REALITY security, including SNI, uTLS fingerprint, ALPN, REALITY public key/short ID, transport path/host or gRPC service name, and VLESS flow. The sing-box engine creates the VLESS outbound used by both VPN/TUN and local mixed-proxy modes. Existing HTTP and SOCKS5 profiles remain unchanged.

For existing deployments, apply `database/16_vless_saved_proxy.sql` to allow VLESS values in the saved-profile protocol constraint. New installs can use the updated `database/08_free_trials_and_saved_proxies.sql`.

The endpoint test checks TCP reachability for VLESS; full protocol handshake and traffic validation happen when sing-box starts the tunnel. Android unit tests are in `VlessShareLinkTest.kt`.
