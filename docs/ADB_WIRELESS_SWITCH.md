# Wireless debugging is a bootstrap, not the feature transport

Turning **Wireless debugging OFF in Developer Options** changes
`adb_wifi_enabled`. It is not equivalent to simply turning Wi-Fi off. Both cases
must be tested separately.

## Lifecycle hardening

The launcher creates a separate session with `setsid`, ignores HUP and redirects
all standard descriptors **before ART/app_process starts**. Previously session
detachment happened inside Java, after VM startup. The daemon's own PID marker
is used, since a setsid wrapper is allowed to fork. Session validation handles
process names containing spaces/parentheses and avoids a second setsid on a
session leader.

Once the shell-UID Binder is ready, the application closes its bootstrap ADB TLS
connection and verifies a command through Binder before reporting activation
success. Shell commands, SIM operations and UserServices continue to use Binder.
No historical “connected” boolean is used as proof of readiness.

The application and emulator tests use the same permission-checked readiness
implementation. Binder must be alive, report shell/root UID and grant permission.

## Regression coverage

The device test runs two independent starts: Wireless debugging OFF first, and
Wi-Fi OFF first while Wireless debugging is still enabled. Each verifies:

1. Enables Wi-Fi, authorizes the emulator network through Android's framework
   API from a test-only shell-UID helper (the test client remains unprivileged), waits for a real
   Wireless debugging TLS listener and verifies both settings are ON.
2. Starts the production launcher through a real adbd PTY.
3. Closes the bootstrap PTY.
4. Disables `adb_wifi_enabled` and verifies it is OFF.
5. Checks production readiness and shell commands, then starts a **new**
   UserService while Wireless debugging is OFF.
6. Also turns Wi-Fi OFF and verifies feature read/write/verification commands,
   timeout handling and UserService shutdown.
7. Explicitly stops the daemon and verifies readiness is FALSE.

Settings are restored in cleanup. Java unit tests cover command ordering,
redirection, PID handling, shell syntax, process identity checks and proc parsing.

The CI emulator is controlled over its separate USB/emulator ADB transport.
CI uses production Google Play system images and requires `ro.adb.secure=1`;
the default insecure AOSP emulator images do not start a real Wireless debugging
TLS listener, even when the framework setting is written to one.
Passing this test does not establish behavior on every OEM or prove the cause
of a particular physical-device report. In particular, an OS/vendor killing the
shell process itself, rebooting, revoking debugging authorization, or explicitly
stopping the privileged daemon cannot be repaired by pretending Binder is still
alive. A device-specific failure still needs device diagnostics.
