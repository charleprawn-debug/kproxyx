# ADB activation and Wi-Fi-independent operation

## What changed

Wireless ADB is now used only to bootstrap the existing embedded, detached
Shizuku-compatible server. Pairing or reconnecting on the ADB page does not
report success until the privileged Binder is available. The server runs under
Android's **shell UID (2000)**, not the application's UID.

`WirelessDebuggingManager.checkState()` checks the live, permitted Binder before
checking Developer options or `adb_wifi_enabled`. A paired key or a live TLS
connection alone is **not** considered READY. No "running" flag is persisted
across reboots.

Every active feature shell command enters
`WirelessDebuggingManager.executeCommandResult()` and uses
`AdbShizukuServerSession.execute()` → `EmbeddedShellExecutor` → the embedded
server's permission-checked `newProcess()` Binder API:

* Advanced system proxy: settings changes, verification and restoration.
* SIM operator settings.
* Advanced proxy language and timezone changes and restoration.
* Network broadcast: the existing privileged TetherService UserService.

Stopping network broadcast only terminates its UserService, not the shared
server. Existing root-only firewall protection remains root-only; shell access
does not grant root. Location functionality retains its existing Android
permissions and execution path.

## Why this matches Shizuku's relevant behavior

The upstream starter forks a child, creates an independent session with
`setsid()`, redirects standard descriptors, and runs `app_process`. Clients then
use Binder instead of retaining the starting ADB connection.

Reference inspected:
[RikkaApps/Shizuku, starter.cpp](https://github.com/RikkaApps/Shizuku/blob/b844bc491f1790c72328e1a8e5b2349f8978f0ea/manager/src/main/jni/starter.cpp).

KProxyX already contained the detached server launcher. The missing pieces were
starting it at ADB activation, making it the readiness authority, routing
ordinary feature commands over Binder, and retaining it when broadcast stops.
This change reuses the existing launcher rather than introducing another daemon
or an unauthenticated local command socket.

## Failure behavior

* Commands retain the existing completion-marker and exit-status verification.
* Stdout/stderr are merged and read concurrently with process execution, with a
  2 MiB output cap and a default 15-second command timeout.
* A command failure, timeout, missing completion marker or Binder death is
  reported, **not automatically replayed**. A mutating command may already have
  taken effect before an IPC failure.
* Concurrent server start/stop operations are serialized.
* If the server has died, a subsequent operation can bootstrap it while ADB is
  available. With Wi-Fi/debugging unavailable, the user must re-enable them and
  start the service from the ADB page. The UI does not claim otherwise.

## Device acceptance procedure

1. On Android 11+, enable Wi-Fi, Developer options and Wireless debugging.
2. Pair once from the ADB page, or reconnect if already paired.
3. Wait for **Local service running and ready**; do not switch Wi-Fi off while
   activation is still running.
4. Turn Wi-Fi off. With cellular data available, exercise the Advanced proxy and
   its stop/restore path. The ADB page should remain ready.
5. Exercise SIM settings and the enabled language/timezone options without
   re-pairing. Android and device-specific restrictions still apply.
6. Start/stop network broadcast, then repeat a SIM/proxy operation. Stopping
   broadcast must not stop the shared service.
7. Reopen the app without rebooting. If Android kept the server alive, Binder
   delivery should restore the ready state without a new pairing.
8. Reboot: the page must not claim the old service is alive. Re-enable Wi-Fi and
   Wireless debugging and reconnect; reuse the saved pairing if Android retained
   it.

The embedded-server device test covers a real ADB PTY closing, actual Wi-Fi
disablement, shell UID, Binder settings read/write/cleanup, UserService calls,
merged stderr, nonzero exit, timeout/recovery and UserService shutdown without
stopping the shared service. It runs on emulator APIs 30 and 35. Unit tests cover
bootstrap gating and prevention of unsafe command replays.

## Boundaries

This is not a permanent or root-level ADB daemon. Rebooting, force-stop, uninstall,
OEM process management, revoking permissions or Android terminating the shell
process can require another activation, as with Shizuku-style services.
Pairing may need repeating if the user forgets the device or clears app data.
Wi-Fi-independent privilege does not provide internet connectivity: proxy and
broadcast networking still need a working upstream connection. This does not
promise identical behavior on every OEM or eliminate unrelated feature errors.
