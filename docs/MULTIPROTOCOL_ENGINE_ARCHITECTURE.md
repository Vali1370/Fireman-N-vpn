# Fireman VPN: Multiprotocol Engine Architecture

Status: design baseline; no proxy engine or connection behavior has been changed yet.

## Goal

Add user-imported proxy profiles to Fireman VPN while retaining the existing WireGuard/AmneziaWG engine. A profile must represent a real endpoint and credentials supplied by the user or their provider. The app does not ship free proxy endpoints, fabricate server locations, or promise that a profile works before it has been tested.

## Existing application findings

- The app currently depends on the WG Tunnel backend and parser.
- The current `ProxySettings` model configures local SOCKS5 and HTTP listeners (and optional SOCKS4 allowance). These are not the same thing as remote proxy-server profiles.
- The existing `TunnelProvider` exposes start/stop/update operations and the `TunnelCoordinator` serializes WireGuard actions with a mutex and an `exclusively { ... }` entry point. The new engine must coordinate through this same arbitration boundary rather than bypassing it or creating a second active Android VPN tunnel.
- The app manifest does not declare a separate sing-box VPN service today; the existing VPN backend is supplied through the WG Tunnel backend dependencies. Adding libbox therefore requires an explicit service/DI integration, not just a dependency declaration.
- The app targets Android API 37 and has minSdk 26. The selected libbox Android distribution currently documents minSdk 24 and ARM/x86 ABIs; actual variant compatibility still requires a Gradle build and device testing.

## Proposed architecture

Introduce a single connection-engine boundary, with one active engine at a time:

- `ConnectionEngine`: start, stop, observe state, and expose real traffic counters.
- `WireGuardEngine`: adapter around the existing WG Tunnel orchestration. Existing WireGuard/AmneziaWG behavior must remain available.
- `SingBoxEngine`: adapter around the supported sing-box Android libbox API. It must own the one active TUN session only after the current engine has stopped.
- `ConnectionCoordinator`: serializes engine switches, requests Android VPN consent where required, handles foreground-service lifecycle, and prevents simultaneous TUN ownership.

The first implementation milestone should be a compile-tested libbox adapter and service behind an inactive feature boundary, with a connection arbiter that cooperates with the existing `TunnelCoordinator.exclusively` lock. The service must implement libbox's `PlatformInterface`, own and close its `CommandServer`/TUN descriptor cleanly, and handle start/stop races on a serialized executor. UI and profile import should follow only after service lifecycle and shutdown/recovery behavior are understood.

## Proxy profile persistence milestone

The first persistence layer is now present on the feature branch:

- `ProxyProfile` / `ProxyProtocol` define the domain model and the intended protocol families.
- `proxy_profile` is a separate Room table; the existing local SOCKS5/HTTP listener settings remain untouched.
- `ProxyProfileRepository` supports observation, lookup, save, delete, enable/disable, and ordering.
- The full imported configuration is encrypted before it reaches Room using AES-256-GCM and a non-exportable Android Keystore key. Only Base64 ciphertext and the per-record IV are persisted. Profile name, protocol, endpoint host/port, optional country label, timestamps, order, and enabled state remain searchable metadata.
- Database version 51 is introduced with an explicit 50-to-51 migration.
- An Android instrumentation test checks encryption/decryption round-trip and confirms the stored ciphertext is not the original share link.

This is persistence plumbing only. It does not yet parse share links, validate sing-box JSON, import QR codes/files, start a proxy, or prove that any protocol works. Android Keystore behavior and the Room migration still require an emulator/device run; the generated Room schema for version 51 must be refreshed by a real Gradle build before this milestone is considered validated. Keystore key loss (for example after clearing app data or reinstalling without preserved key material) makes encrypted profile payloads unrecoverable. Decryption now fails explicitly if the key is missing rather than silently generating a replacement key. Backup/restore behavior must be designed explicitly rather than backing up ciphertext alone.

## Profile model and import

A profile should have a stable ID, display name, detected protocol, endpoint metadata, creation/update timestamps, and a validated sing-box configuration representation. Credentials and private keys must not be written to logs. Persist secrets using Android Keystore-backed encryption; never hardcode credentials or upload them to a third party.

Planned import sources:

- pasted share URI / clipboard;
- QR code;
- user-selected configuration file;
- manual entry for supported endpoint types.

The parser must reject malformed or unsupported input with a useful error. It must not infer a country from an IP address unless a trustworthy lookup is deliberately added and disclosed. Country labels should otherwise come from the user's profile metadata.

## Protocol scope

Initial target protocol families:

- VLESS (including REALITY where supported by the selected sing-box version);
- VMess;
- Shadowsocks;
- Trojan;
- Hysteria2;
- TUIC;
- SOCKS5;
- HTTP and HTTPS proxy outbound.

Support is not considered complete until a profile can be parsed, validated, started, stopped, and tested against a real endpoint on supported Android devices. Protocol availability depends on the pinned sing-box release and its configuration schema.

## Statistics and safety

- Display RX/TX byte counters and calculate rates from successive real counter samples and monotonic elapsed time.
- Do not display fabricated speed, traffic, latency, or connection status.
- Redact UUIDs, passwords, private keys, tokens, and full share links from logs and crash reports.
- Stop the active engine before switching engines or profiles.
- Preserve Android's VPN consent flow and provide a clear disconnected/error state if startup fails.
- DNS routing, IPv6 behavior, kill-switch semantics, and leak protection must be tested separately for each engine. Do not claim parity with WireGuard until verified.

## Dependency and licensing notes

- The existing upstream WG Tunnel-derived source includes MIT-licensed code and copyright notices. Those notices must remain intact; this branch does not purport to relicense the original authors' code.
- The proposed sing-box/libbox integration uses the GPL-3.0 license (the libbox-android distribution's LICENSE is GNU GPL version 3; do not describe it as GPL-3.0-or-later). Before distributing a combined app, publish the corresponding complete source and GPL-3.0 notices as required by the applicable license. Keep third-party license texts and attribution in the repository. Do not overwrite the existing MIT LICENSE: preserve it for the WG Tunnel-derived code and add a separate third-party license/notice record for libbox and its exact artifact provenance. The app's Licensee configuration must explicitly account for the exact resolved libbox artifact and its transitive dependencies; do not add a blanket license allow rule.
- Do not copy Pingwin source files into Fireman VPN without a separate file-by-file license and attribution review. Pingwin is GPL-3.0 and its service is a useful reference for the libbox `PlatformInterface` / `CommandServer` lifecycle, but the intended runtime dependency is the separately distributed libbox Android artifact. Its bundled legacy AAR provenance is tied to sing-box 1.13.12; do not reuse that binary as if it were the current 1.14.10 release.
- The inspected libbox-android upstream README identifies release 1.14.10 (sing-box v1.14.10), minSdk 24, and ABIs arm64-v8a, armeabi-v7a, x86_64, and x86; its build pipeline says the JitPack-hosted AAR and sources JAR are fetched from the matching GitHub Release and SHA-256 checked. This is upstream documentation, not a verification of the artifact resolved by this app. Before adding the dependency, record the release/tag, AAR and source checksum, and all transitive license notices, then confirm the resolved artifact and ABI packaging in an actual Gradle build. Do not silently track an unpinned latest release.

This document is an engineering plan, not legal advice. The release license and notices must be reviewed before publishing binaries.

## Integration spike findings (2026-12-22)

### Current dependency distribution gate

The release lookup blocker is now cleared. GitHub's Releases API
returns the official `singbox-libbox/libbox-android` release `1.14.10`
(release ID `490168464`, published 2026-12-20, tag commit
`077f6c507f2d76aad363a024a8947f4289a1e605`). The release metadata reports
both required assets as uploaded:

- `libbox.aar`: 120,030,612 bytes; SHA-256
  `f5cc11c29327651560d78cb1d70d46625d9da042c72099148e97b1215eca0fa7`.
- `libbox-sources.jar`: 132,309 bytes; SHA-256
  `c9ac69de6c830756627ca5781c150d8b494fc621067bbfe982592e01b82f0906`.

The same checksums appear in the release notes and in the tagged
`build.gradle`; that build script downloads the two assets from the matching
release and verifies SHA-256 before publishing. The release identifies the
core as `SagerNet/sing-box v1.14.10` at commit
`b6687472371b340a3eb800beeba34d899c5df659`. The documented JitPack
coordinate is `com.github.singbox-libbox:libbox-android:1.14.10`, with
`arm64-v8a`, `armeabi-v7a`, `x86_64`, and `x86` ABIs and minSdk 24.

This verifies the existence of the release and its published asset digests
from GitHub metadata; the binary itself has not yet been downloaded and
independently hashed in this environment, and the dependency has not yet been
resolved by Fireman VPN's Gradle build. Keep the dependency out of the app
until a Gradle resolution/build confirms the exact artifact and ABI packaging.
Do not silently fall back to the deprecated archived
`singbox-android/libbox` distribution.

The application already has JitPack configured in dependency resolution, so
no repository change is needed once a verified artifact is available. The app
currently packages `armeabi-v7a` and `arm64-v8a` APK splits; these cover the
project's stated physical Android targets, but x86 emulator support would
require revisiting the ABI split configuration.

### Android service API shape verified against the official Android client

The official `SagerNet/sing-box-for-android` implementation provides a
reference for the libbox lifecycle (reference only; no source files are copied):

1. Initialize libbox platform paths/environment before starting the service.
2. Create a `CommandServer` using `newCommandServer(handler, platformInterface)`.
3. Start the command server and retain it for the lifetime of the engine.
4. Start or reload the sing-box service with a validated JSON configuration and
   `OverrideOptions`.
5. Implement `PlatformInterface`, including Android network/interface
   callbacks and the VPN-specific `openTun(TunOptions)` bridge.
6. Keep the `ParcelFileDescriptor` for the TUN interface owned by the VPN
   service; close it on every stop, startup failure, reload failure, and
   destruction path.
7. On shutdown, call the core service-close operation, close the command
   server with its close method, unregister callbacks/receivers, and stop the
   foreground service.

The official implementation uses a foreground Android VPN service and
serializes lifecycle work. Its API usage must be rechecked against the exact
generated classes shipped in the pinned AAR before implementation; names and
method signatures are not treated as a compile-time contract until then.

### Shared operation lock implementation

The first code foundation is now present: `VpnEngineLock` is a singleton coroutine mutex injected into `TunnelCoordinator`. All existing WireGuard start, stop, toggle, restart, quick-start, kill-switch and exclusive-operation paths now use this shared lock instead of a private mutex.

Every WireGuard backend start converges on `startTunnelInternal`, which now calls an `ExternalVpnEngineController.stopIfRunning()` shutdown gate before requesting the WireGuard backend. A failure (including an exception from the controller) is surfaced as a tunnel error and aborts the WireGuard start. The current Koin binding is deliberately `NoOpExternalVpnEngineController` until the sing-box service exists; therefore it does not yet stop a real alternative engine. The future sing-box controller must replace this binding and await its full TUN/service shutdown. It must not reacquire `VpnEngineLock` from this callback because WireGuard invokes it while holding the lock.

This is still not complete cross-engine switching. Before a sing-box start, its controller must acquire the same lock, stop and await every active WireGuard backend tunnel, and only then acquire the TUN. It must reconcile service death and fail closed on stop errors. Do not start a second VPN engine merely because it acquired the mutex.

A JVM unit test covers concurrent serialization and lock release after an exception. It has been added but has not yet been executed in this environment.

## Fireman-specific arbitration requirements

The existing `TunnelCoordinator` mutex serializes only operations that pass
through that coordinator. Its current `startExclusive` checks only
`TunnelProvider.backendStatus`; it cannot see a sing-box session. Therefore
injecting a second coordinator that merely calls `TunnelCoordinator.exclusively`
is not sufficient: a later WireGuard start, boot/Always-on trigger, or auto
tunnel action could otherwise start while sing-box owns Android's VPN slot.

Before either engine is enabled, introduce one shared engine-state/arbitration
boundary used by every WireGuard entry point and every sing-box entry point:
- serialize all start/stop/switch requests with one mutex;
- when starting WireGuard, stop and await sing-box shutdown before requesting
  the WireGuard backend;
- when starting sing-box, stop all active WireGuard tunnel IDs and await their
  backend shutdown before acquiring the VPN TUN;
- publish a single authoritative active-engine state and reconcile it with
  Android service death/restart;
- keep the existing WireGuard kill-switch and auto-tunnel behavior explicit
  during engine switches; never assume the old engine's lockdown rules protect
  the new engine;
- reject or queue concurrent start requests rather than racing TUN ownership.

A successful switch is not just a successful `startService` call: the new
engine must report that its TUN and core service are active. A failed switch
must leave both engines stopped and surface a useful error rather than
claiming connected.

### Next implementation gate

The next code change should be a testable, engine-agnostic arbiter and its
unit tests, independent of libbox imports. In parallel, obtain a verifiable
libbox 1.14.10 AAR/source release and inspect the generated API. Only after
both gates pass should the app add the native dependency, foreground VPN
service, manifest declaration, and Koin bindings.


## Proxy profile import and management UI milestone

A first Compose screen is now available from the existing proxy settings page.
It observes the Room-backed profile repository, accepts a pasted share link,
parses it with `ProxyShareLinkParser`, and saves the original configuration
through the repository's AES-GCM/Android Keystore encryption path. The list
shows only the profile label, protocol, host, and port; it does not render
credentials or the raw share URI. Profiles can be deleted from this screen.

The new route is protected by the existing `SecureRoute` mechanism and is
registered in the main Navigation 3 entry provider. The existing local SOCKS5
and HTTP listener configuration remains separate from remote proxy profiles.

The screen now supports importing one share URI from the clipboard, a user-selected text/config file, or the on-device QR scanner (Quickie FOSS). QR results are treated as untrusted text and must pass the same protocol parser before entering the profile form. File reads are capped at 32 KiB, and the first non-empty line must parse as a supported share URI before it is placed into the import field. The app does not request broad storage permission; Android’s document picker grants access only to the selected document.

This milestone does not yet include QR scanning, raw sing-box JSON import/validation, editing/renaming, subscription refresh, profile activation, or a connected engine. The screen intentionally does not display a Connect button: saving a
share link is not evidence that the protocol can connect. A future UI should
only expose connection controls once the sing-box engine and shared VPN
arbitration have been implemented and tested.


## Real traffic-rate calculation foundation

A pure Kotlin `TrafficRateCalculator` now derives RX/TX bytes-per-second from two cumulative counter samples. It requires monotonic-clock timestamps, withholds a rate for the first sample, ignores out-of-order timestamps without moving its baseline, treats counter decreases as engine counter resets (zero delta), and supports explicit baseline reset. Unit tests cover these cases and negative-counter rejection.

This is a reusable calculation component only. It is not wired to a live VPN engine yet; no speed indicator should use it until a real engine supplies cumulative counters sampled with a monotonic clock. The unit tests have been added but have not been executed in this environment.


## WireGuard live transfer-rate UI integration

The traffic-rate calculator is now wired into the existing per-peer WireGuard statistics row. Each peer's cumulative RX/TX byte counters are sampled against Android's monotonic `SystemClock.elapsedRealtimeNanos()`; the UI displays separate receive/send rates alongside the existing cumulative transfer totals. The first sample intentionally shows no rate, and the calculator's reset/out-of-order handling remains in effect.

This is a per-peer WireGuard rate display, not yet an aggregate device-wide rate and not a sing-box rate display. It depends on the existing backend statistics polling cadence and has not been validated by an Android build or device test.


## Engine-agnostic VPN handoff arbiter milestone

A small, testable `VpnEngineArbiter` now owns the shared `VpnEngineLock`
for a complete cross-engine handoff. The caller declares the target engine
and supplies shutdown callbacks for WireGuard and sing-box plus the target
startup callback. The arbiter awaits shutdown of the *other* engine before
calling the target starter; if shutdown fails, target startup is skipped.
Cancellation is rethrown, while ordinary startup/shutdown exceptions become
a failed `Result`.

Three JVM tests cover shutdown-before-start ordering, fail-closed behavior
when the previous engine cannot stop, and propagation of target startup
failure. These tests are added but have not been executed.

This is the arbitration primitive, not a finished integration: no real
sing-box service/controller is registered, and the current WireGuard
`ExternalVpnEngineController` remains a no-op. All production engine entry
points must be migrated to this arbiter (or the same shared lock protocol)
before enabling sing-box. Shutdown callbacks must await actual TUN descriptor
and service closure; they must not merely dispatch a stop intent. Do not
call `switchTo` from inside an already-held `VpnEngineLock` block.


## Structured share-link parameter extraction milestone

`ProxyShareLinkParser.ParsedProfile` now exposes a normalized `parameters`
map in memory in addition to endpoint metadata and the encrypted-at-rest
original link. The parser extracts URI query options and user-info credentials
for VLESS, Trojan, Hysteria2, TUIC, SOCKS5, HTTP and HTTPS links; VLESS user
identity is normalized to `uuid`. VMess JSON primitive fields (including
transport/TLS metadata) are retained as parameters. Shadowsocks SIP002 and
legacy whole-authority Base64 links now extract cipher method and password.

The parameter map can contain passwords, UUIDs, and other secrets. It must
never be logged or displayed, and must only be persisted through the existing
encrypted repository. The original share URI remains the stored configuration,
so connection-time conversion can reparse it without introducing a second
plaintext persistence field.

Tests were added for VLESS REALITY query fields, VMess transport fields,
Hysteria2 credentials, Trojan credentials/query options, and both Shadowsocks
formats. They have not been executed. This is still parsing, not full protocol
validation or sing-box JSON generation; required-field validation and exact
sing-box schema mapping remain the next stage.


## Validated proxy connection input milestone

A new pure Kotlin `ProxyConnectionConfigFactory` converts parsed share links
into a typed, engine-neutral connection input. It rejects unsupported protocol
values, missing/invalid endpoint metadata, and missing protocol credentials:
VLESS/VMess/TUIC require an identity; Shadowsocks requires cipher method and
password; Trojan/Hysteria2/TUIC require a password. It maps common VLESS
REALITY aliases (`pbk`, `sid`, `fp`), TLS/SNI, ALPN, transport, VMess
alterId/security, obfuscation, and congestion-control fields without generating
sing-box JSON.

The parser was corrected so Trojan and Hysteria2 user-info is treated as the
password as a whole (including a colon), rather than incorrectly splitting it
into username/password. The typed model redacts secret values from its
`toString`; callers must still avoid logging individual secret properties or
the original share link.

Unit tests were added for VLESS REALITY mapping, VMess transport and alterId,
Trojan colon-containing passwords, missing required credentials, Shadowsocks
cipher/password mapping, SOCKS credentials, and basic string redaction. These
tests have not been executed. This remains an intermediate model: it is not a
sing-box configuration builder, does not prove that every optional protocol
feature is supported, and is not connected to a VPN service.


## sing-box outbound JSON builder milestone (1.14 schema target)

Added `SingBoxOutboundBuilder`, a pure Kotlin builder that emits a single
sing-box outbound JSON object from the validated in-memory connection model.
The current mapping covers VLESS, VMess, Shadowsocks, Trojan, Hysteria2, TUIC,
SOCKS5 and HTTP/HTTPS. It includes the shared TLS object, uTLS fingerprint,
REALITY client public key/short ID, WebSocket/HTTP/gRPC/HTTPUpgrade/QUIC
transport shapes, Hysteria2 Salamander obfuscation, and TUIC congestion-control
validation. Unknown transports and malformed REALITY short IDs fail closed.
TUIC user-info is now normalized as UUID plus password rather than username.

The output JSON contains credentials and is sensitive: never log it, display
it, or send it to analytics. `buildOutboundSection` only wraps the outbound
under `outbounds`; it is deliberately not a complete sing-box VPN config.
It does not create the TUN inbound, DNS/routing policy, platform options,
service lifecycle, or VPN permissions. Unsupported protocol-specific options
must be rejected or implemented explicitly rather than silently discarded.

The mapping is based on the sing-box outbound, TLS, and V2Ray transport
documentation:
- https://sing-box.sagernet.org/en/docs/configuration/outbound/
- https://sing-box.sagernet.org/en/docs/configuration/outbound/vless/
- https://sing-box.sagernet.org/en/docs/configuration/outbound/vmess/
- https://sing-box.sagernet.org/en/docs/configuration/outbound/shadowsocks/
- https://sing-box.sagernet.org/en/docs/configuration/outbound/trojan/
- https://sing-box.sagernet.org/en/docs/configuration/outbound/hysteria2/
- https://sing-box.sagernet.org/en/docs/configuration/outbound/tuic/
- https://sing-box.sagernet.org/en/docs/configuration/shared/tls/
- https://sing-box.sagernet.org/en/docs/configuration/shared/v2ray-transport/

Unit tests have been added for representative protocol output, REALITY,
transport mapping, credential placement, and fail-closed invalid inputs.
They have not been executed. No Gradle build, libbox dependency resolution,
or device test has been completed. The builder is not yet connected to a
running sing-box service.
