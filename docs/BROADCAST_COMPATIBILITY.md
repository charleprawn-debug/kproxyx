# Broadcast compatibility and USB debugging setup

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
