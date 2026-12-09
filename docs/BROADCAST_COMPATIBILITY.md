# Broadcast compatibility and USB debugging setup

## Customer-facing broadcast cleanup (2.3.5)

- Removed the live operations terminal and its periodic diagnostics requests from the broadcast page. Internal diagnostics remain available to the implementation; no service lifecycle or routing behavior changed.
- Removed user-facing Shizzi comparisons from compatibility guidance and system-update consent, and removed instructions pointing at the now-hidden log.
- Kept hotspot controls, live device/traffic counters, Shizuku/ADB selection, explicit system-change consent, and manual reboot requirements.
- No changes to startup networking or API endpoints: the owner deferred the Turkey/Egypt VPN report until an exact error is available.

## Adaptive Wireless ADB / Shizuku routing (2.3.4)

Diagnosed from a device log where Shizzi worked and this app did not:

```
W/ShizukuServiceStarter: unable to start service com.proxyplatform.app/dev.shizzi.TetherService...
  at rikka.shizuku.server.UserService.create(UserService.java:75)
Caused by: java.lang.NullPointerException: ... String.equals(java.lang.Object) on a null object reference
  at android.app.LoadedApk.makeApplicationInner(LoadedApk.java:1516)
```

- **Embedded helper bootstrap.** The embedded server still created the
  UserService through `LoadedApk.makeApplication()`. Vendor-patched
  `makeApplicationInner()` implementations dereference a process name that is
  null in an `app_process` helper, so the helper never started and every bind
  timed out after 35 s. Current upstream Shizuku (what Shizzi runs on) gives the
  service the package context and never calls `makeApplication()`. The embedded
  `UserService` now keeps the Application bootstrap where it works and falls
  back to the upstream behaviour when it throws.
- **External Shizuku Binder delivery.** The manager pushes its Binder only when
  it starts or when the app comes to the foreground. It was received inside
  `:external_shizuku`, a process the app bound per call and even killed itself
  after a "not running" answer, so a recycled process reported Shizuku as not
  running while it was running and repair failed at its first check.
  `ExternalShizukuBinderProvider` now receives the Binder in the main process
  (storing it only; the embedded Binder is untouched) and
  `ExternalShizukuBridgeClient` relays it before every call over a shared
  binding that is released after 30 s idle.
- **Routing.** `broadcastStartRoute` keeps Wireless ADB as the default and moves
  the session to Shizuku when the embedded helper cannot be bound or reports a
  missing tethering API (previously only for repair-eligible devices). Start
  then guides the user through installing, starting and authorizing Shizuku,
  retries automatically, and offers the Shizzi module repair when the
  Shizuku-side check is still incomplete on an eligible Android 11/12 device.
  The route is saved after a successful Shizuku start or a staged repair, and
  the screen lets the user switch between the two routes manually.
- Status polling no longer respawns a helper that just failed every 2.5 s.

Not verified on physical devices from this change: compile, lint and unit tests
only. Eligibility, pinned module, consent and staging rules are unchanged.

## Startup recovery follow-up (2.3.3)

Comparison repeated against Shizzi `c22f24f577755fb5dd0414d2b4adc3199d5ef84d`.
The helper was also missing Shizuku's reserved `destroy()` transaction and
Shizzi's `HelperSuccession` handling. Removing its service record therefore did
not terminate that process. Old helpers could survive replacement and their
cleanup could interfere with the next session (the case handled by upstream
issue #87). The transaction is now implemented with teardown and guaranteed
process exit; all existing application RPC numbers are explicitly preserved.
New starts wait for predecessors and retire only exact same-package,
same-UID broadcast helpers, with identity revalidation before signaling.
The shared ADB server, other app processes and external Shizzi are excluded.

The 2.3.2 screen removed the only user-accessible module-repair path while the
controller still rejected missing `setPreferTestNetworks`. That left eligible
Android 11/12 devices at a generic Start error, unlike Shizzi's repair flow.
This is a verified source-level difference, not a confirmed diagnosis for the
four reported phones: their Android/module versions and failure logs were not supplied.

- Start preserves the capability report and exposes a repair action **only after
  a repairable failure**, without restoring a permanent compatibility panel.
- Download/staging requires explicit in-app consent describing a system-module
  change and manual reboot. No automatic download, install, or reboot on Start.
- Eligibility is rechecked before and after downloading. A resolvable equal/newer
  module cannot be downgraded; Android 13+, 32-bit-only devices and missing
  test-network support are excluded. Android still validates the module/signature.
- The privileged installer verifies the pinned size and SHA-256, and requires
  both exit code zero and an explicit `Success` or
  `Success. Reboot device to apply staged session` line from `pm` (the Android
  11/12 PackageManagerShellCommand staged-session result). Error output
  containing the word "success" is not a staged update.
- Helper status includes a stable startup phase/error code. Network creation,
  native datapath, VPN, selection, hotspot and route verification now get distinct
  Arabic/English messages. Full exceptions remain in diagnostics, not user text.
  Polling no longer replaces a specific operation failure with a generic message.
- Failure cleanup cannot overwrite the original startup exception.

No claim of universal Shizzi device or feature parity: the native libbox APK
remains arm64-only, and Shizzi's additional wired/automation features are not
imported. No changes to backend, database, VPN routing or shared ADB lifecycle.
In particular, this does not merge the separate open ADB lifecycle proposal.

Validation must distinguish deterministic tests and builds from real-device
hotspot forwarding. Redmi 10, Tecno Spark 6, Infinix Hot 10 and Galaxy A52 still
need installation/start/traffic/stop testing with their actual OS and module.

## Interface and stop follow-up (2.3.2)

The user-facing compatibility panel and its install dialog were removed at the
owner's request. The internal capability preflight and compatibility engine
remain; this does not remove the hotspot, interface-selection or DNS fixes below.
ADB now has a compact service card and four setup steps, with optional details
collapsed. The broadcast page groups its action/status, live counters and
connection information without exposing the compatibility controls.

A normal Stop keeps the successfully stopped UserService bound rather than
destroying/recreating it. If its reply is lost or reports an error, the app
cleans up the failed broadcast daemon and polls actual Wi-Fi tethering state
over the independent shared shell Binder before deciding what to display.
Unknown/denied reports and a hotspot that remains tethered are not treated as
success. Polls started before a user operation cannot overwrite its outcome.
The shared ADB server and unrelated tethering are not stopped.

`BroadcastStopCoordinatorTest` and `BroadcastDownstreamStatusTest` cover nine
regressions, including lost replies followed by real release, persistent
failure, malformed/denied output, unrelated USB/Ethernet and cancellation.
These deterministic cases do not claim to reproduce a specific physical
device's Binder failure.

## What changed

Comparison reference: `carlelieser/shizzi` commit
`c22f24f577755fb5dd0414d2b4adc3199d5ef84d`.

This is a targeted compatibility backport, not a replacement of the app or
a claim of complete feature/device parity with Shizzi.

- **Hotspot startup:** retry a rejected saved 5/6 GHz configuration with
  2.4 GHz allowed, preserving the other bands, SSID and password in a
  request-scoped clone. Do not rewrite saved hotspot settings.
- **Upstream selection:** tethering chooses its upstream when its first
  downstream starts. Temporarily stop identifiable existing downstreams and
  restore the unowned ones, including on start failure. Only session-owned
  downstreams are torn down on Stop. If system regexes are unavailable, leave
  unrelated downstreams alone rather than guessing what to stop.
- **OEM interface names:** use the system's tetherable interface regexes.
  Recognize hyphens and dots; do not confuse Wi-Fi Direct or Ethernet with the
  hotspot when the system provides types.
- **VPN DNS:** use the active full-device VPN's DNS where available, falling
  back to the existing public DNS only when no VPN DNS is provided. Keep the
  app's existing VPN integration; the built-in VPN continues to use its
  existing unbound-shell routing mode.
- **Compatibility preflight:** check both TestNetworkManager and
  setPreferTestNetworks before acquiring resources or starting a hotspot.
  The screen exposes the missing capability instead of only a generic failure.
- **Android 11/12 repair:** surface the existing Shizzi APEX downloader and
  installer, limited to eligible arm64 devices with missing upstream-selection
  support. Explicit in-app consent precedes download/staging. The downloader
  pins the upstream commit, file size and SHA-256; Android still validates
  the module/signature and may reject it. Never reboot automatically. Stop
  sharing before staging and recheck device eligibility at execution time.
- **ADB setup:** require USB debugging for a new activation (including
  notification pairing and automatic activation), explain that a cable is
  unnecessary, and refresh on return from system settings. Keep a live,
  permission-checked Binder READY even if bootstrap settings are switched off.
  Do not enable system settings without user interaction.

The old open ADB-offline pull request is not merged by this change. Its
separate process-lifecycle changes and device-test failures need their own
resolution.

## Scope and limits

The existing APK and libbox native payload remain arm64-only. Shizzi also
supports 32-bit ARM on suitable releases; adding that support to KProxyX
requires rebuilding libbox and the datapath for that ABI. Do not claim parity
for devices this APK cannot install on.

The separate upstream additions for Ethernet-sharing controls, ICMP forwarding,
UDP mapping changes and automation are not imported wholesale. Existing KProxyX
features, backend, database and VPN configuration remain unchanged.

Source inspection proves missing paths, not the exact failure on an unknown
physical phone. OEM restrictions, module signatures, hotspot/Wi-Fi concurrency
and vendor killing of shell processes still need real-device validation.
Neither a successful build nor a Binder integration test proves hotspot
forwarding works on every supported device.

## Regression coverage

`BroadcastCompatibilityRegressionTest` covers band fallback, OEM names and
types, unknown/timeout reads, restore planning, idle USB preservation, VPN DNS
and module repair eligibility across SDKs/ABIs.

`AdbSetupPolicyTest` covers USB-before-pairing, paired reconnect, unsupported
versions, developer settings, and READY priority for a live detached Binder.

Run the existing Android lint, unit tests and debug APK build, plus the Go
datapath tests. Before declaring device compatibility, test on real Android
11/12 devices (with and without the required module), Android 13+ OEM devices,
saved unsupported hotspot bands, existing wired tethering, external full-device
VPN, the built-in VPN, Stop/restart and loss of the ADB bootstrap transport.
