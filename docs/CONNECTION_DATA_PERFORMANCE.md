# Connection and account-data responsiveness

## Changes

* Reuse up to five HTTP connections for two minutes instead of discarding every
  connection. Both advanced-proxy activation and stop evict sockets at the
  routing transition. Logout also evicts sockets. A GET may retry once on a fresh
  socket after an I/O failure when mobile/Wi-Fi changes; writes never do.
* Coalesce **overlapping GETs only**, keyed by endpoint, language and session.
  Completed responses and failures are not cached. Wallet, feature access,
  subscriptions and proxy credentials still come from authenticated requests.
* Disable automatic transport retries and redirects; writes, purchases and
  account mutations must not be silently replayed.
* Coalesce overlapping server authentication lookups for the same token, using a
  hash as the temporary key. Every later burst revalidates with Supabase; there
  is no authorization TTL or cross-account sharing.
* Read subscriptions and explicit feature grants concurrently. Fail closed if
  either permission source fails. Private API responses carry `private, no-store`.
* Prevent older purchase-option/price responses from replacing newer selections.
  Prevent duplicate purchase submission. A forced balance/access refresh during
  an existing read is queued until that read finishes, not discarded.
* Cancel ViewModel requests on logout. An in-flight refresh cannot overwrite a
  newer login or resurrect a logged-out session.
* Render saved encrypted local proxies before network synchronization. Network
  failure does not hide usable local data. Bulk synchronization runs off the UI
  thread, in a SQLite transaction, preserves server IDs and selection, and skips
  re-encrypting unchanged profiles. A late sync cannot replace a newer selection.
* Save failures from SQLite are no longer treated as successful inserts. Local
  selection and deletion are transactional. The existing Keystore-backed
  credential encryption and database format remain unchanged.
* VPN native setup/cleanup and local-proxy engine initialization run on
  serialized workers instead of the main thread. Partial native startup is
  cleaned up. An invalidated VPN startup cannot publish itself as running after
  a newer stop/revoke request.
* Run mandatory TCP and optional SOCKS5 UDP probes concurrently, without skipping
  either check or treating a failed UDP capability probe as a TCP failure.
* Replace the fixed 1.5-second VPN assumption with readiness checks, bounded by
  20 seconds. Service state updates notify the UI when an established service
  subsequently stops.
* Run SIM instrumentation work on Android's instrumentation worker, not the
  application's main thread. Skip the unnecessary pre-reset config read and
  pre-save full config fetch; keep post-operation reads and active-SIM checks.
* Observe SIM preference changes instead of polling every 500 ms for up to
  30 seconds after an already synchronous command. Keep stale-operation
  recovery. Success requires an explicit successful instrumentation result.

## Preserved behavior

Both connection modes, SOCKS5/HTTP authentication, the mandatory upstream probe,
optional UDP support, advanced system-proxy verification and restoration,
root-only IPv4/IPv6 high protection, independent location/timezone options, saved
profile CRUD, all country/carrier presets, SIM apply/reset, plans, subscriptions,
wallet and marketplace/provider flows remain available. The earlier ADB Binder
persistence fix is unchanged.

No VPN transport, routing or DNS security policy has been relaxed for speed.
These changes do not introduce a universal kill switch or promise that Android's
system-proxy mode covers applications which ignore system proxy settings.

## Verification and measurement boundaries

Focused JVM tests cover overlapping reads, no retained cache/failures,
latest-selection gating, SIM confirmation parsing, existing privileged-command
semantics and shell completion parsing. Backend tests cover read coalescing,
authorization revalidation/revocation, private response headers and existing
route/provider contracts.

The deterministic server test submits 20 overlapping reads and asserts one
upstream execution; a subsequent read executes again. This is a request-count
result, **not** a claim of a 20x production latency improvement.

The PR's existing CI runs Android lint, the full unit suite, datapath tests and
debug APK assembly, plus the embedded-server Wi-Fi-off emulator tests.

Physical-device SIM/modem behavior, real upstream VPN throughput, OEM background
limits and production database response times require device/deployment testing.
No live account data, balances or database schema are modified by this patch.
Backend improvements take effect when the updated backend is deployed; merging
code alone does not prove that a separately hosted API was redeployed.
