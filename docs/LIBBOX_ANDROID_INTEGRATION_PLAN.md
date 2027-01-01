# Fireman VPN — libbox Android Integration Plan

Status: implementation contract and verification gates; **not a completed engine integration**.

## Current repository constraints

- The app's `minSdk` is 26.
- The app currently packages `armeabi-v7a` and `arm64-v8a` APK variants.
- WireGuard lifecycle is exposed through `TunnelProvider` and coordinated by `TunnelCoordinator`.
- `ExternalVpnEngineController` is currently bound to `NoOpExternalVpnEngineController`.
- `VpnEngineArbiter` serializes handoff using the shared `VpnEngineLock`, but production sing-box service entry points are not wired to it.
- Proxy profile persistence and outbound JSON construction exist, but no sing-box service currently consumes the generated configuration.

## Required ownership model

There must be one application-level VPN ownership boundary. WireGuard and sing-box must never independently establish competing TUN interfaces.

1. A request to start sing-box must enter the shared engine arbiter.
2. The arbiter must await complete WireGuard shutdown, including backend/service teardown and TUN descriptor release.
3. Only after successful shutdown may the sing-box Android VPN service establish its TUN descriptor and start libbox.
4. A request to start WireGuard must symmetrically await sing-box shutdown and descriptor release before WireGuard startup.
5. A failed or timed-out shutdown must fail closed: do not start the target engine.
6. Stop, revoke, process death, service destruction, and startup failure must all converge on idempotent cleanup.
7. Kill-switch and DNS state must be reviewed during handoff. No transient state may silently leave traffic outside the intended protection policy.

Do not call `VpnEngineArbiter.switchTo` from inside a block that already holds `VpnEngineLock`; the arbiter acquires that lock itself.

## libbox Android adapter boundary

The adapter should be isolated behind a Fireman-owned interface. Keep generated sing-box JSON and secret-bearing profile values out of logs, notifications, analytics, crash reports, and UI diagnostics.

The integration needs these responsibilities:

- One Android `VpnService` lifecycle owner for the sing-box TUN.
- A libbox `PlatformInterface` implementation that establishes the TUN through `VpnService.Builder` and returns the descriptor expected by libbox.
- Explicit ownership and deterministic closure of the `ParcelFileDescriptor`; do not close or reuse it while libbox still owns the active TUN.
- Protect/control sockets so the proxy's upstream connections do not route back into its own TUN.
- Supply network/interface monitoring and connection-owner callbacks required by the selected libbox API.
- Initialize libbox setup paths once per process using app-private base, working, and temporary directories.
- Create/start the libbox command server and then start the configured service; on shutdown, stop the core and await completion before releasing TUN resources.
- Publish truthful service state and traffic counters only from actual libbox status/statistics callbacks.
- Convert all callback and startup failures into explicit failed results; never show a connected state merely because Android accepted a service start request.

## Configuration pipeline

1. Decrypt the selected profile only in memory through the existing repository.
2. Convert the imported URI into the validated typed connection model.
3. Build the outbound using `SingBoxOutboundBuilder`.
4. Assemble a complete sing-box configuration with a TUN inbound, DNS, route rules, final outbound, and platform-specific options.
5. Validate the complete configuration with the exact libbox version being shipped before starting the service.
6. Never persist plaintext generated JSON; if temporary files are unavoidable, use app-private storage with restrictive lifecycle cleanup and no backups.

The existing outbound builder emits only one outbound object (or an `outbounds` section). It is not a complete runnable VPN configuration.

## Dependency and release gates

Before adding libbox to Gradle:

- Download the exact official Android AAR release intended for the app.
- Verify its published SHA-256 independently and inspect its contents and native ABIs.
- Confirm the Java/Kotlin API signatures against that exact AAR, not against a moving development branch or a different release.
- Confirm the AAR contains both `armeabi-v7a` and `arm64-v8a`, matching the current APK split configuration.
- Resolve the dependency in every intended flavor and run the licensee task.
- Review GPL-3.0 distribution obligations and the existing MIT-derived code notices before distributing a combined binary. Do not silently change the repository's top-level license.
- Run a clean Gradle build, unit tests, instrumentation tests, and device tests for permission grant/denial, connect, disconnect, revoke, network switch, process death, and WireGuard↔sing-box handoff.

## Reference implementation research

The official Android sing-box client demonstrates the broad separation between an Android VPN service, a platform-interface adapter, a command server, and application-level setup. Its implementation is a reference for API research only. Do not copy GPL-licensed source files into this repository without a deliberate license review.

Useful references:

- https://github.com/singbox-libbox/libbox-android
- https://github.com/SagerNet/sing-box-for-android
- https://github.com/SagerNet/sing-box/blob/testing/experimental/libbox/platform.go
- https://github.com/SagerNet/sing-box/blob/testing/experimental/libbox/command_server.go
- https://github.com/SagerNet/sing-box/blob/testing/experimental/libbox/service.go

## Current validation status

This document records the integration contract only. The libbox AAR has not been downloaded and checksum-verified in this build environment; Gradle dependency resolution has not been attempted; no libbox service has been implemented; no tests, Android build, or device test have been run.


## Verified WireGuard VPN ownership (pinned backend 1.17.1)

The app's `app/src/main/AndroidManifest.xml` does not declare the WireGuard `VpnService` directly because it is contributed by the Android manifest in the pinned `com.wgtunnel:backend` dependency. The corresponding source at `wgtunnel/core` tag `1.17.1` declares:

- `com.wgtunnel.backend.service.VpnService` with `android.permission.BIND_VPN_SERVICE` and the `android.net.VpnService` intent action.
- `VpnCompanionService` for foreground lifecycle/notification support.
- `TunnelService` for non-OS-TUN proxy-mode tunnels.

The backend's Android `RuntimeManager` owns the `VpnService` instance and its TUN descriptor. `Backend.stopAllActiveTunnels()` stops active tunnels and calls `destroyVpnRuntime(...)`; however, `RuntimeManager.stopVpnService()` deliberately keeps the VPN service alive when its kill switch is active. In that case it closes the tunnel FD but preserves the kill-switch interface. `setKillSwitch(null)` releases that retained service when no VPN tunnel remains.

**Handoff consequence:** the WireGuard stop callback used before sing-box starts must await both `TunnelProvider.stopActiveTunnels()` and `TunnelProvider.disableKillSwitch()` (and propagate either failure). Stopping tunnels alone is not proof that Android's VPN slot has been released. This behavior is confirmed against the exact backend tag `1.17.1` used by this app's version catalog, not only the upstream moving branch.

The inverse handoff must await the sing-box service's full shutdown and TUN descriptor closure before calling the existing WireGuard start path. Do not try to instantiate or manipulate the dependency's internal `VpnService` directly; use the public `TunnelProvider`/backend boundary for WireGuard lifecycle.

Source references inspected for this contract:

- https://github.com/wgtunnel/core/blob/1.17.1/backend/src/androidMain/AndroidManifest.xml
- https://github.com/wgtunnel/core/blob/1.17.1/backend/src/androidMain/kotlin/com/wgtunnel/backend/service/RuntimeManager.android.kt
- https://github.com/wgtunnel/core/blob/1.17.1/backend/src/commonMain/kotlin/com/wgtunnel/backend/TunnelBackend.kt
- https://github.com/wgtunnel/core/blob/1.17.1/backend/src/commonMain/kotlin/com/wgtunnel/backend/Backend.kt

## Remaining artifact verification

The official libbox 1.14.10 release metadata advertises `minSdk 24`, `armeabi-v7a`, `arm64-v8a`, `x86`, and `x86_64`, and publishes the AAR SHA-256. This is release metadata only: the AAR bytes have not yet been downloaded and hashed locally, and its exact generated Java/Kotlin API has not yet been inspected from the artifact. The app's current `minSdk 26` and ARM ABI splits are therefore compatible on paper, not yet build-verified.


## Coordinator lock constraint verified in the app

`TunnelCoordinator.startTunnel`, `startTunnelIfIdle`, `stopTunnel`, `stopActiveTunnels`, and `exclusively` acquire `VpnEngineLock`. The current WireGuard start hook `startTunnelInternal()` invokes `ExternalVpnEngineController.stopIfRunning()` while that lock is already held. Therefore:

- The WireGuard-to-sing-box stop bridge must be a lock-aware callback that does not call `VpnEngineArbiter.switchTo()` and does not reacquire `VpnEngineLock`.
- A sing-box start entry point must be serialized with the same lock, but must not call `switchTo()` from inside `TunnelCoordinator.exclusively { ... }` because that would attempt to acquire the non-reentrant mutex twice.
- `VpnEngineArbiter.switchTo()` owns the mutex for callers outside the coordinator.
- For a caller already inside `TunnelCoordinator.exclusively { ... }`, use the new `switchToLocked()` path; it deliberately does not reacquire the non-reentrant mutex.
- The coordinator's `Exclusive.stopAll(source)` operation stops all active WireGuard tunnels within that same critical section, without taking the lock again.
- The lock-aware arbiter path has regression tests for ordering, no nested lock acquisition, and fail-closed behavior when shutdown fails.

This is still an integration gate, not a connected engine: no sing-box start entry point calls these APIs yet, and the WireGuard-to-sing-box callback remains the no-op binding until the actual service exists.


## sing-box 1.14.10 full-config schema findings (pinned source)

The source-level schema review was performed against the `v1.14.10` tag of `SagerNet/sing-box`, not the moving `testing` branch. The following field names and constraints are confirmed in that tag:

- `option.TunInboundOptions` exposes `address`, `auto_route`, `strict_route`, `route_address`, `route_exclude_address`, `stack`, and Android package include/exclude fields. The documented address examples are `172.19.0.1/30` and `fdfe:dcba:9876::1/126`; `stack` is constrained to `system`, `gvisor`, or `mixed`.
- `option.RouteOptions` exposes `rules`, `final`, and `auto_detect_interface` (plus Android VPN override options). Do not use old V2Ray/Xray-style `inbounds` or `streamSettings` schemas for this engine.
- `option.RawDNSOptions` uses `servers`, `rules`, and `final`. Legacy DNS server formats are explicitly rejected in 1.14.10; the migration error points to the new DNS server formats.
- DNS server options are tagged objects. The HTTPS server options inherit `server`, `server_port`, `detour`, and a TLS options object, and expose `path`, `method`, and `headers`. TLS fields include `enabled`, `server_name`, `insecure`, and `alpn`.
- `option.DialerOptions` confirms `detour` as the outbound-selection field.

Implementation implications:

1. Build a complete config only after the selected outbound is built and validated.
2. Add a TUN inbound using a platform-agreed address/stack and route settings; do not assume the sample addresses without checking libbox's Android TUN contract and the app's existing DNS/kill-switch policy.
3. Add DNS using the 1.14.10 tagged server format. Decide bootstrap resolution deliberately; a DNS-over-HTTPS server routed through the proxy must not depend on resolving the proxy endpoint through itself.
4. Set route final to the selected proxy outbound and provide a direct outbound only for explicitly intended bootstrap/control traffic. Do not silently fall back to direct when proxy startup fails.
5. Validate the complete generated JSON with the exact libbox 1.14.10 parser before connecting it to a VPN service.

Pinned source files inspected:

- https://github.com/SagerNet/sing-box/blob/v1.14.10/option/tun.go
- https://github.com/SagerNet/sing-box/blob/v1.14.10/option/dns.go
- https://github.com/SagerNet/sing-box/blob/v1.14.10/option/route.go
- https://github.com/SagerNet/sing-box/blob/v1.14.10/option/outbound.go
- https://github.com/SagerNet/sing-box/blob/v1.14.10/option/tls.go

This is a source-schema review, not a runtime validation. No full config builder or libbox parser test has been added yet because the exact 1.14.10 Android AAR/API has not been inspected from the binary artifact.

## DNS bootstrap and Android TUN policy (pinned sing-box 1.14.10 docs)

A further review of the documentation shipped at the exact `v1.14.10` tag identified two configuration hazards that must be resolved before introducing a full-config builder:

- The new tagged DNS server format is required. For a UDP DNS server, `server` is required; if it is a hostname, its dial fields must include a `domain_resolver`. The old DNS server format must not be emitted.
- DNS server dial behavior is not equivalent to the legacy DNS format: the new server uses outbound-style dial fields and defaults to a direct dial unless a detour is specified. A DNS server sent through the selected proxy must not be used to resolve that same proxy's hostname, or startup can become circular.
- The route schema exposes `default_domain_resolver`, and dial options expose `domain_resolver`. The app must choose a deliberate bootstrap strategy for the proxy endpoint before enabling proxy-routed DNS. Do not silently fall back to a direct resolver after proxy startup failure.
- In sing-box 1.14.10, TUN `dns_mode` supports `disabled`, `native`, and `hijack`. When `auto_route` is enabled, `hijack` is the documented default. The generated configuration must set the intended mode explicitly rather than relying on this default.
- The Android integration must separately validate how the platform `OpenTun` callback configures Android's `VpnService.Builder`. Do not assume desktop/Linux `auto_route` behavior or enable Linux-only routing controls in the Android profile.

### Required preflight before full-config generation

1. Resolve the selected proxy endpoint using a controlled pre-VPN bootstrap step, or require a validated numeric endpoint address while preserving the original TLS server name/SNI where applicable.
2. Keep the endpoint's resolved address and the original hostname distinct; never overwrite the TLS identity with the numeric address.
3. Choose an explicit DNS server and route policy. If DNS is detoured through the proxy, ensure the proxy endpoint itself does not depend on that DNS path.
4. Set TUN `dns_mode` explicitly and align it with the Android TUN address/DNS behavior implemented by the eventual `PlatformInterface.OpenTun`.
5. Add tests for hostname endpoint bootstrap, IP-literal endpoints, DNS detour selection, and fail-closed behavior before any service integration.

Pinned documentation reviewed:

- https://github.com/SagerNet/sing-box/blob/v1.14.10/docs/configuration/inbound/tun.md
- https://github.com/SagerNet/sing-box/blob/v1.14.10/docs/configuration/dns/index.md
- https://github.com/SagerNet/sing-box/blob/v1.14.10/docs/configuration/dns/server/index.md
- https://github.com/SagerNet/sing-box/blob/v1.14.10/docs/configuration/dns/server/udp.md
- https://github.com/SagerNet/sing-box/blob/v1.14.10/docs/configuration/route/index.md

This is a documentation/schema review only. No complete VPN JSON, Android TUN service, libbox dependency, or runtime DNS path has been implemented or validated yet.

## Android client contract verified against sing-box 1.14.10

The official Android client source was located at the exact release version, rather than relying on the newer 1.14.11 or 1.15 beta implementation:

- Repository: https://github.com/SagerNet/sing-box-for-android
- Version commit: https://github.com/SagerNet/sing-box-for-android/commit/dccb1e2af2421180e27ed0b2762055137e24314a
- `version.properties` at that commit reports `VERSION_NAME=1.14.10`.

The following Android integration behavior is therefore verified against the same sing-box version selected for Fireman VPN:

### Android VPN service and TUN callback

- The reference app declares its own service extending Android `VpnService`, protected by `android.permission.BIND_VPN_SERVICE`, with the `android.net.VpnService` action.
- Its `PlatformInterface` implementation receives libbox `TunOptions` in `openTun`, checks VPN permission, creates `VpnService.Builder`, applies the MTU and every supplied IPv4/IPv6 interface address, then establishes the TUN.
- Android DNS servers are added only when `autoRoute` is enabled and `dnsMode` is not `DNSModeDisabled`.
- On Android 13+, it applies explicit IPv4/IPv6 route prefixes and exclusions using `addRoute(IpPrefix)` / `excludeRoute(IpPrefix)`; older versions use the route-range fields exposed by the same `TunOptions` API.
- Include/exclude package rules are applied through `addAllowedApplication` and `addDisallowedApplication` while auto-route is active.
- The returned `ParcelFileDescriptor` is retained by the service and its raw FD is returned to libbox. Fireman must retain and close its descriptor deterministically; it must not close it while the core still uses the TUN.
- The reference service implements `autoDetectInterfaceControl(fd)` with Android `VpnService.protect(fd)`, preventing protected upstream sockets from routing back into the VPN.

### libbox command-server lifecycle

The exact-version Android client uses the following API surface:

- `Libbox.setup(SetupOptions)` is initialized once with app-private base, working, and temporary paths.
- `CommandServer(handler, platformInterface)` is created and started after libbox setup.
- `CommandServer.startOrReloadService(config, OverrideOptions)` starts or reloads the core from the generated configuration.
- Shutdown calls `CommandServer.closeService()` and `CommandServer.close()`; the service also closes its retained `ParcelFileDescriptor`, stops its network monitor, and stops the Android service.
- The Android service handles `onRevoke()` by routing into the same service-stop path.

These method names and lifecycle calls are reference evidence for 1.14.10. They are not yet verified against the downloaded AAR inside Fireman VPN; the exact generated artifact must still be inspected and Gradle-resolved before implementation imports these classes.

### Fireman-specific integration requirements

1. Keep the service implementation Fireman-owned; do not copy GPL source files from the reference client.
2. Add a dedicated `VpnService` declaration and foreground-service notification/lifecycle handling only after checking the merged manifest against the existing WireGuard dependency manifest.
3. Implement the full `PlatformInterface` methods required by the exact AAR. Do not create a partial adapter that throws for callbacks the core may invoke.
4. The TUN callback must consume libbox-provided addresses, routes, DNS, package rules, and MTU; do not duplicate or hardcode them in a second config layer.
5. Socket protection must call the Android service's `protect(fd)` for upstream/control sockets.
6. Stop must be an awaited, idempotent operation: stop the libbox core, wait until it no longer owns the TUN, close the retained descriptor, stop monitors/command server, and only then report the VPN slot released to the shared engine arbiter.
7. A start failure after Android establishes TUN must run the same cleanup path before returning failure. A failed cleanup must block WireGuard startup.
8. No `GlobalScope`/fire-and-forget stop may be used for engine handoff. Use an owned coroutine scope and a completion result that the arbiter can await.

Pinned Android reference files inspected at the 1.14.10 version commit:

- https://github.com/SagerNet/sing-box-for-android/blob/dccb1e2af2421180e27ed0b2762055137e24314a/app/src/main/AndroidManifest.xml
- https://github.com/SagerNet/sing-box-for-android/blob/dccb1e2af2421180e27ed0b2762055137e24314a/app/src/main/java/io/nekohasekai/sfa/bg/VPNService.kt
- https://github.com/SagerNet/sing-box-for-android/blob/dccb1e2af2421180e27ed0b2762055137e24314a/app/src/main/java/io/nekohasekai/sfa/bg/PlatformInterfaceWrapper.kt
- https://github.com/SagerNet/sing-box-for-android/blob/dccb1e2af2421180e27ed0b2762055137e24314a/app/src/main/java/io/nekohasekai/sfa/bg/BoxService.kt
- https://github.com/SagerNet/sing-box-for-android/blob/dccb1e2af2421180e27ed0b2762055137e24314a/app/src/main/java/io/nekohasekai/sfa/Application.kt

This source review closes the version-specific Android lifecycle research gap at source level. It does not replace inspection of the official AAR, compilation, parser validation, or device testing.

## Official Android AAR release metadata (1.14.10)

The published GitHub Release was checked through the official repository's Releases API:

- Release: https://github.com/singbox-libbox/libbox-android/releases/tag/1.14.10
- Exact AAR asset: https://github.com/singbox-libbox/libbox-android/releases/download/1.14.10/libbox.aar
- Asset size reported by GitHub: 120,030,612 bytes.
- Published SHA-256: `f5cc11c29327651560d78cb1d70d46625d9da042c72099148e97b1215eca0fa7`.
- Published ABI/minimum SDK metadata: `arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`; `minSdk 24`.
- Published Gradle coordinate: `com.github.singbox-libbox:libbox-android:1.14.10`.

The release metadata is now independently confirmed from the official GitHub API. This does **not** mean the 120 MB AAR was downloaded, locally hashed, inspected, or resolved by Fireman VPN: the binary download endpoint was inaccessible to the available file-transfer path in this session. Keep the dependency gate closed until the actual artifact is downloaded and its digest and ABI contents are verified. The official repository is GPL-3.0; complete the distribution/license review before shipping a combined application.

## Explicit full-config builder added (not yet parser-validated)

The domain layer now has `SingBoxVpnConfigBuilder`, which assembles the top-level `inbounds`, `outbounds`, `dns`, and `route` sections around the existing validated proxy outbound.

- The TUN interface addresses, stack, route prefixes, exclusions, auto-route/strict-route flags, and DNS mode are explicit required platform inputs; the builder does not silently invent Android interface policy.
- Bootstrap DNS must be supplied as an IPv4 or IPv6 literal, with a validated port and a tag distinct from the proxy outbound. This avoids a hostname resolver dependency loop while resolving a hostname-based proxy endpoint.
- The DNS section uses two sing-box 1.14 tagged UDP servers at the same explicitly supplied numeric endpoint: a direct bootstrap resolver used only by `route.default_domain_resolver` for resolving the proxy endpoint, and an application DNS server whose `detour` is the selected proxy outbound.
- Application DNS therefore follows the proxy path; the direct resolver is reserved for proxy-endpoint bootstrap and is not the DNS final. The route final is the selected proxy outbound. No direct outbound or automatic direct fallback is added.
- Unit tests cover top-level structure, route final, TUN/DNS fields, invalid TUN inputs, hostname bootstrap rejection, and tag collision.

**Important limits:** the current builder is source-schema-driven and has not been run through the exact libbox 1.14.10 parser. The sample TUN values in tests are test fixtures only; they are not approved production defaults. Android `PlatformInterface.OpenTun` must consume and reconcile these exact TUN options with `VpnService.Builder` before this config can be used. No service is wired to this builder, and no build or test run is claimed.

## Numeric IP and CIDR validation hardening

The full-config builder now validates TUN interface addresses, route prefixes, and route exclusions as numeric IP CIDRs before serializing them. It checks IPv4 octets, parses IPv6 literals without accepting hostnames, and enforces the family-specific prefix ranges (0–32 for IPv4 and 0–128 for IPv6). The bootstrap DNS validator now parses IPv6 literals instead of relying only on a character/count heuristic; IPv4 octets remain range-checked.

Regression tests were added for valid IPv6 bootstrap DNS, malformed IPv6/IPv4 literals, missing CIDR prefixes, out-of-range prefixes, and hostnames masquerading as CIDRs.

Validation status: source and test changes were committed and read back from GitHub. The tests have **not** been executed, and no Gradle build or exact-libbox parser validation has been run. This remains input validation only; it does not establish that Android's eventual TUN policy is safe or production-ready.

## Full-config protocol matrix regression coverage

The full VPN config test suite now feeds representative VLESS, VMess, Shadowsocks, Trojan, Hysteria2, TUIC, SOCKS5, HTTP, and HTTPS share links through the profile factory and the complete TUN/DNS/route builder. For each profile it asserts the expected sing-box outbound type, exactly one outbound (no implicit direct fallback), the explicit IPv6 bootstrap DNS endpoint/port, and the application DNS detour through the selected proxy.

Validation status: this is committed regression-test coverage only. The test suite has not been executed, and the exact libbox 1.14.10 parser has not validated these generated configurations. Passing these tests in a future local build will still not prove that every remote server's optional protocol features are compatible.

## Numeric address validation and protocol-matrix test hardening

The full-config builder now validates IPv4 octets using ASCII digits only, rejects ambiguous leading-zero octets, and constructs the IPv4 address from parsed octet bytes rather than passing the original string to a hostname-capable resolver. IPv6 parsing remains restricted to hexadecimal/colon/dot characters and must resolve to an IPv6 address.

The full-config protocol matrix now checks that every supported profile selects the expected outbound type, the route final points to the proxy, no `direct` outbound fallback is emitted, and both bootstrap and proxy-routed DNS servers retain the configured numeric endpoint and port. Invalid Unicode-digit and leading-zero IPv4 forms are included in the rejection cases.

These are source and test changes only. The Gradle tests and Android build have not been executed in this environment; the matrix is not runtime-validated against the official libbox AAR.

## IPv4 and bootstrap DNS boundary regression cases

The builder regression suite now explicitly covers rejection of ambiguous leading-zero IPv4 octets and non-ASCII Unicode digits in both TUN CIDR inputs and bootstrap DNS addresses. It also checks invalid bootstrap DNS ports below 1 and above 65535, alongside malformed/out-of-range IPv4 values.

Validation status is unchanged: these cases are committed as tests but have not been executed by Gradle or CI. They do not replace runtime parsing with the pinned libbox 1.14.10 artifact.


## sing-box 1.14.10 outbound schema audit refinements

A follow-up review of the pinned Go option structs found several protocol-specific constraints that are now reflected in the domain builders:

- VMess cipher values are restricted to the 1.14.10 outbound enum: `auto`, `none`, `zero`, `aes-128-gcm`, and `chacha20-poly1305`. The previously accepted `aes-128-ctr` value is not present in that version's `VMessOutboundOptions.Security` enum and is now rejected before JSON generation.
- V2Ray transport is emitted only for VLESS, VMess, and Trojan, which expose the `Transport` field in their 1.14.10 outbound option structs. Unsupported transport use on Shadowsocks, Hysteria2, TUIC, SOCKS, and HTTP profiles now fails closed instead of emitting an unknown field.
- HTTPUpgrade maps its host to the dedicated `host` property; WebSocket continues to use the `headers.Host` map.
- Shadowsocks cipher names are checked against the exact 1.14.10 outbound enum before serialization.
- Hysteria2 obfuscation type is restricted to the schema-supported `salamander` and `gecko` values.

The route-level `default_domain_resolver` accepts a shorthand server-tag string in 1.14.10 through its custom JSON decoder. Fireman now emits the explicit object form `{"server":"fireman-bootstrap-dns"}` to make the selected resolver unambiguous in the generated document; this is a clarity choice, not a correction of an invalid shorthand.

Regression tests were extended for unsupported VMess cipher, unsupported transport/protocol combinations, HTTPUpgrade host mapping, unsupported Shadowsocks ciphers, and invalid Hysteria2 obfuscation types.

Pinned source files reviewed:
- https://github.com/SagerNet/sing-box/blob/v1.14.10/option/vmess.go
- https://github.com/SagerNet/sing-box/blob/v1.14.10/option/vless.go
- https://github.com/SagerNet/sing-box/blob/v1.14.10/option/trojan.go
- https://github.com/SagerNet/sing-box/blob/v1.14.10/option/shadowsocks.go
- https://github.com/SagerNet/sing-box/blob/v1.14.10/option/hysteria2.go
- https://github.com/SagerNet/sing-box/blob/v1.14.10/option/tuic.go
- https://github.com/SagerNet/sing-box/blob/v1.14.10/option/v2ray_transport.go
- https://github.com/SagerNet/sing-box/blob/v1.14.10/option/route.go

Validation remains source-level only: the Kotlin tests have not yet run in CI, and the generated config has not been parsed by the official libbox 1.14.10 AAR.

## Protocol-specific schema restrictions: additional audit

A second pass over the exact 1.14.10 option structs also confirmed:

- Shadowsocks exposes a fixed cipher enum. The profile factory now rejects cipher names outside that list before building an outbound.
- Hysteria2 obfuscation accepts only `salamander` and `gecko`; unknown obfuscation types are rejected before JSON generation.
- `V2RayTransportOptions` is present on VLESS, VMess and Trojan outbound structs, but not on Shadowsocks, Hysteria2, TUIC, SOCKS or HTTP. The builder now fails closed if a V2Ray transport is supplied for one of those unsupported outbound types.
- HTTPUpgrade has a dedicated `host` field; WebSocket host metadata remains encoded in the `headers` map.

Additional regression tests cover unsupported Shadowsocks ciphers, Hysteria2 obfuscation values, invalid transport/protocol combinations, and HTTPUpgrade host serialization.

Pinned source references:
- https://github.com/SagerNet/sing-box/blob/v1.14.10/option/shadowsocks.go
- https://github.com/SagerNet/sing-box/blob/v1.14.10/option/hysteria2.go
- https://github.com/SagerNet/sing-box/blob/v1.14.10/option/simple.go
- https://github.com/SagerNet/sing-box/blob/v1.14.10/option/v2ray_transport.go

These changes are source- and test-level only. The tests remain unexecuted, and the official AAR parser gate remains open.

## Pinned libbox artifact integrity gate

The official Android libbox repository has published a newer `1.14.11` release (2026-12-24). Fireman remains deliberately pinned to `1.14.10` for the moment because the current JSON builder audit and protocol regression expectations are pinned to the matching sing-box `v1.14.10` option schema. Do not silently bump the binary independently of the schema audit.

A reusable manual verifier was added at `scripts/verify-libbox-aar.sh`. It downloads the official `1.14.10` AAR into a temporary directory, checks the release-published SHA-256 digest, and asserts that native `libbox.so` entries exist for `arm64-v8a`, `armeabi-v7a`, `x86_64`, and `x86`. It removes the downloaded archive on exit and does not commit the 120 MB binary.

The `libbox_artifact_audit` job in `.github/workflows/pr.yml` is intentionally manual-only (`workflow_dispatch`) so ordinary pull requests do not download a 120 MB artifact. Run the workflow manually to execute this artifact integrity gate.

Important scope: this verifies the downloaded artifact checksum and expected archive ABI entries only. It does not validate Java API signatures, parse Fireman's generated JSON, resolve the Gradle dependency, or prove an Android build. Those remain separate gates before enabling the real sing-box service.

Official release metadata:
- 1.14.10: https://github.com/singbox-libbox/libbox-android/releases/tag/1.14.10
- 1.14.11: https://github.com/singbox-libbox/libbox-android/releases/tag/1.14.11


## Pinned Android API/lifecycle audit

A companion audit now records the exact 1.14.10 Android client source pin, libbox entry points, the complete observed `PlatformInterface` callback surface, Android TUN option forwarding, manifest considerations, and the required awaitable shutdown order:

- [LIBBOX_1_14_10_ANDROID_API_AUDIT.md](LIBBOX_1_14_10_ANDROID_API_AUDIT.md)

The audit explicitly distinguishes reference-source evidence from binary verification. The actual AAR-generated API signatures, dependency resolution, and Fireman compilation remain unverified. The reference implementation is GPL-licensed research material only; its source must not be copied into this repository without a deliberate license review.

## uTLS fingerprint validation against the pinned schema

The sing-box 1.14.10 option/tls.go source declares the outbound uTLS fingerprint enum. Fireman now normalizes supplied fingerprint names to lowercase, accepts only that exact enum (chrome_psk, chrome_psk_shuffle, chrome_padding_psk_shuffle, chrome_pq, chrome_pq_psk, chrome, firefox, edge, safari, 360, qq, ios, android, random, randomized), and rejects a fingerprint when TLS is disabled.

Regression tests cover case normalization, an unsupported fingerprint, and a fingerprint supplied without TLS.

Pinned source reference:
- https://github.com/SagerNet/sing-box/blob/v1.14.10/option/tls.go

Validation remains pending: source and test changes are committed/read-back only; JVM tests, Gradle build, exact libbox JSON parsing and device validation have not been run.


## Verified VLESS REALITY client input validation (sing-box v1.14.10)

The import/config factory now validates REALITY inputs before they reach the outbound JSON builder:

- REALITY is accepted only for VLESS with `security=reality`; VMess REALITY remains rejected.
- An explicit supported uTLS fingerprint is required. The pinned runtime rejects a REALITY client unless `tls.utls.enabled` is true.
- The public key must be unpadded Base64URL, decode successfully, and contain exactly 32 bytes (X25519 public key).
- The short ID may be empty, or contain an even number of hexadecimal characters up to 16 characters (8 bytes). The runtime decodes it into an 8-byte buffer and rejects invalid hex or values longer than 8 decoded bytes.
- The original key and short ID remain secret-bearing configuration values; do not log them.

Pinned source evidence:

- `option/tls.go` at `v1.14.10`: `OutboundRealityOptions` and `OutboundUTLSOptions`.
- `common/tls/reality_client.go` at `v1.14.10`: requires enabled uTLS, decodes `public_key` with `base64.RawURLEncoding`, requires 32 decoded bytes, and hex-decodes `short_id` into an 8-byte array.
- https://github.com/SagerNet/sing-box/blob/v1.14.10/option/tls.go
- https://github.com/SagerNet/sing-box/blob/v1.14.10/common/tls/reality_client.go

Regression tests were added for a valid pinned-format key, malformed key, overlong/odd-length short IDs, and missing uTLS fingerprint. These tests have been authored but have not yet been executed; no build or CI pass is claimed.


## Verified VLESS flow validation (sing-box v1.14.10)

The VLESS outbound option exposes `flow` as a string, but the pinned runtime's VLESS client accepts only an empty value or `xtls-rprx-vision`; any other non-empty value returns an unsupported-flow error during outbound creation. Fireman now enforces that allowlist at import/config-factory time and again at outbound JSON construction, and rejects flow metadata on non-VLESS profiles.

Pinned source evidence:

- `option/vless.go` at `v1.14.10`: VLESS outbound `Flow string`.
- `protocol/vless/outbound.go` at `v1.14.10`: passes the configured flow to `vless.NewClient`.
- `go.mod` pins `github.com/sagernet/sing-vmess` to `v0.2.9-0.20261130040717-f97239c0f17e`; its `vless/client.go` at commit `f97239c0f17e` confirms `NewClient` accepts only empty or `xtls-rprx-vision`.
- Official configuration reference: https://sing-box.sagernet.org/en/docs/configuration/outbound/vless/

Regression coverage includes accepted Vision flow, rejection of unsupported VLESS flow, rejection of flow on a Trojan profile, and a direct-builder guard test. Tests have been authored but not executed.


## Verified Shadowsocks and VMess cipher enums (sing-box v1.14.10)

A follow-up check against the exact tagged `v1.14.10` source corrected one compatibility gap and confirmed another important distinction:

- Shadowsocks outbound's `option.ShadowsocksOutboundOptions.Method` enum contains 18 values: the modern AEAD/2022 methods plus the listed legacy stream ciphers. Fireman retains those exact outbound values for compatibility, normalizes method names to lowercase, and rejects unknown values. This is specifically the outbound enum; the inbound enum is narrower.
- VMess outbound's `Security` enum includes `aes-128-cfb` in addition to `auto`, `none`, `zero`, `aes-128-gcm`, and `chacha20-poly1305`. Fireman's allowlist now includes the previously omitted `aes-128-cfb` value and continues to reject unknown methods such as `aes-128-ctr`.
- Legacy Shadowsocks stream ciphers remain accepted because sing-box 1.14.10 exposes them in its outbound schema; they are legacy compatibility choices and do not provide the authenticated-encryption properties of AEAD ciphers. The app should not silently rewrite a user's selected method.

Pinned source references:
- https://github.com/SagerNet/sing-box/blob/v1.14.10/option/shadowsocks.go
- https://github.com/SagerNet/sing-box/blob/v1.14.10/option/vmess.go
- https://github.com/SagerNet/sing-box/blob/v1.14.10/protocol/shadowsocks/outbound.go
- https://github.com/SagerNet/sing-box/blob/v1.14.10/protocol/vmess/outbound.go

Regression tests now exercise every Shadowsocks outbound enum value, reject an unknown Shadowsocks method, accept VMess AES-128-CFB with case normalization, and reject unsupported VMess security values. Tests have been authored but not executed; CI/build status is not claimed.


## Official 1.14.10 release metadata cross-check

The GitHub Releases API for `singbox-libbox/libbox-android` tag `1.14.10` was independently queried. It reports the `libbox.aar` asset (asset ID `911509392`) at exactly 120,030,612 bytes with the SHA-256 digest already pinned by this repository:

`f5cc11c29327651560d78cb1d70d46625d9da042c72099148e97b1215eca0fa7`

The release body identifies the upstream source as sing-box `v1.14.10` commit `b6687472371b340a3eb800beeba34d899c5df659`, and lists all four ABIs (`arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`) with minSdk 24. The release API also reports the source JAR asset at 132,309 bytes with SHA-256 `c9ac69de6c830756627ca5781c150d8b494fc621067bbfe982592e01b82f0906`.

This is a release-metadata cross-check, not a local artifact verification: the AAR bytes have not yet been downloaded into the build environment, their checksum has not been recomputed locally, archive entries have not been inspected, and the generated Java API has not been inspected with `jar`/`javap`. Keep the artifact verification gate open until the committed script or an equivalent local command completes successfully.


## License compatibility gate before adding libbox to an APK

The pinned `singbox-libbox/libbox-android` release repository includes the GNU GPL version 3 license, while this Fireman repository currently carries an MIT license. This is a material distribution constraint, not a cosmetic NOTICE entry.

Before adding the AAR as an app dependency or distributing an APK/AAB containing it, the project owner must decide whether to distribute the combined application under terms that satisfy the applicable GPLv3 obligations, including providing corresponding source and license notices to recipients. Do not assume the existing MIT license alone is sufficient, and do not silently relabel upstream libbox code as MIT. Keep the integration dependency out of the app until this compatibility decision and packaging/source-delivery plan are explicit.

This note records the license texts present in the two repositories; it is not legal advice. Private local experimentation and public distribution can raise different practical obligations, so obtain qualified legal review before publishing binaries if the licensing outcome is uncertain.


## Verified WireGuard Kill Switch ownership and TUN handoff gate (WG Tunnel Core 1.17.1)

The app's version catalog pins the WG Tunnel core libraries to `1.17.1`. The matching upstream source tag `wgtunnel/core@1.17.1` was inspected, including its Android `RuntimeManager`, `VpnService`, and kill-switch state.

Confirmed behavior:

- Android's `RuntimeManager.stopVpnService()` deliberately does **not** destroy the VPN service while `service.isKillSwitchActive` is true. It closes only the WireGuard tunnel descriptor (`closeVpnTunnelFd()`) and returns, with the explicit comment that the kill switch keeps the VPN up.
- The kill switch itself establishes a VPN interface through `VpnService.Builder.establish()`, stores its active state/configuration, and retains that VPN service independently of the active WireGuard tunnel.
- Disabling the kill switch clears the kill-switch state; when no WireGuard tunnel descriptor remains, the runtime then requests VPN-runtime destruction.
- The service shutdown path closes descriptors and calls `stopSelf()`. RuntimeManager waits up to 1.5 seconds for its service reference to clear, but its `finally` block also clears the reference after the timeout. Therefore, a null service reference alone is not a sufficiently strong proof that Android has completed the VPN-network teardown in every delayed-destruction case.

Relevant pinned source:
- https://github.com/wgtunnel/core/blob/1.17.1/backend/src/androidMain/kotlin/com/wgtunnel/backend/service/RuntimeManager.android.kt
- https://github.com/wgtunnel/core/blob/1.17.1/backend/src/androidMain/kotlin/com/wgtunnel/backend/service/VpnService.kt
- https://github.com/wgtunnel/core/blob/1.17.1/backend/src/commonMain/kotlin/com/wgtunnel/backend/state/KillSwitchState.kt

Fireman-specific consequence:

`TunnelCoordinator.stopActiveTunnelsInternal()` returns success immediately when `backendStatus.activeTunnels` is empty. That condition does not imply the kill switch is disabled or that the Android VPN service/TUN is gone. The app's auto-tunnel ownership logic independently treats `backendStatus.killSwitch.enabled` as evidence that its VPN is still active, which is consistent with the upstream lifecycle.

Required handoff rule:

- A WireGuard-to-sing-box handoff must fail closed while `backendStatus.killSwitch.enabled` is true. It must not infer that the VPN slot is free from an empty active-tunnel map or a successful `stopAllActiveTunnels()` result.
- Do not disable the user's Kill Switch automatically. If a future UI offers a handoff that requires disabling it, require a separate, explicit user confirmation and clearly explain the temporary loss of lockdown protection.
- Even after an explicitly authorized disable, do not start sing-box merely because the kill-switch state or service registry changed. The Android adapter must observe a reliable completion signal for descriptor closure and VPN-network teardown, and must fail closed on timeout or uncertain ownership.
- Prefer a future design in which one app-owned VPN service coordinates replacement of its TUN, if that can preserve protection continuously and be validated on supported Android versions. Do not assume that two service instances can safely overlap.

This closes the source-level question about whether the upstream Kill Switch can outlive all active WireGuard tunnels: **yes, by design**. It does not yet implement the handoff guard or prove Android's asynchronous VPN-network teardown on devices. No application code, dependency, manifest declaration, or Kill Switch behavior was changed by this documentation update. JVM tests, Gradle build, and device validation remain outstanding.


## Fireman handoff guard implementation

The multiprotocol arbiter now requires a `checkWireGuardHandoff` callback for every handoff call. For a `SING_BOX` target it invokes that callback while the shared `VpnEngineLock` is held and **before** calling `stopWireGuard`; a failed check returns immediately without stopping WireGuard or starting sing-box. A `WIREGUARD` target does not run this WireGuard-specific check.

`TunnelCoordinator.Exclusive.checkWireGuardHandoff()` reads the live `backendStatus.value.killSwitch.enabled` value and delegates to `WireGuardHandoffGuard`. The intended call site, inside the existing `tunnelCoordinator.exclusively` block, is:

```kotlin
arbiter.switchToLocked(
    target = VpnEngine.SING_BOX,
    checkWireGuardHandoff = { exclusive.checkWireGuardHandoff() },
    stopWireGuard = { exclusive.stopAll(TunnelActionSource.USER) },
    stopSingBox = externalVpnEngine.stopIfRunning,
    startTarget = singBoxController::start,
)
```

The `startTarget` and `stopSingBox` symbols above illustrate the integration contract; they are not currently wired production implementations. `ExternalVpnEngineController` is still bound to `NoOpExternalVpnEngineController`, and sing-box still has no registered Android VPN service adapter. Do not treat this guard as a complete engine integration or proof of TUN teardown. The callback must remain inside the same shared lock, and the WireGuard shutdown callback must still await a reliable VPN-service/TUN release signal before returning success.

Unit coverage was added for both critical cases: when Kill Switch is enabled, neither WireGuard shutdown nor sing-box startup is called; when disabled, the check precedes WireGuard shutdown and sing-box startup. These tests have been authored but are not yet confirmed by CI.


## Current implementation checkpoint and next safe code boundary — 2026-12-29

This section supersedes older status statements above where they say that libbox has not been added, its AAR has not been inspected, or JVM tests have not run. Those statements describe earlier checkpoints.

### Confirmed current repository state

- The app declares `implementation(libs.singbox.libbox)`, pinned to official libbox Android `1.14.10`.
- The exact official AAR was downloaded by the manual artifact-audit workflow, its published SHA-256 was verified, and its four native ABI entries were checked. The generated Java API was inspected with `javap -public`.
- The F-Droid debug unit-test task has passed in GitHub Actions, including Kotlin and Java compilation against the dependency. This does not prove a release APK/AAB build or runtime service integration.
- The current `ExternalVpnEngineController` exposes only `stopIfRunning()`; Koin still binds it to `NoOpExternalVpnEngineController`.
- `TunnelCoordinator.startTunnelInternal()` calls that shutdown-only bridge before WireGuard startup. There is currently no production sing-box start use case or service controller.
- `VpnEngineArbiter` has a tested, lock-aware handoff primitive, but the illustrative sing-box start call in earlier sections is not a real call site.
- The app manifest declares `AutoTunnelService` as a `specialUse` foreground monitor. It is not a VPN service. The WireGuard VPN service is contributed by the pinned backend dependency's manifest; it must not be duplicated or manipulated directly.
- App target SDK is read from the version catalog. Any new service must be evaluated against the actual target-SDK foreground-service and notification requirements, and the merged manifest must be inspected for each flavor.

### Important missing application-level operation

The existing controller is deliberately a shutdown bridge, not a complete engine API. Before a UI can start sing-box, the app needs a production-owned operation that:

1. accepts a selected, validated profile identity rather than logging or passing secret-bearing configuration through intents;
2. loads/decrypts the profile in the service process or a tightly scoped in-process boundary;
3. builds and validates the complete 1.14.10 configuration in memory;
4. requests the shared arbiter to stop the other engine and start sing-box under the same ownership lock;
5. reports connected only after Android grants the VPN service and libbox confirms core/TUN readiness;
6. exposes an awaited stop operation that returns success only after libbox, monitors, descriptor and Android service teardown have completed.

Do not add a public `start(configJson: String)` method to the existing shutdown-only controller as a shortcut. Raw JSON may contain credentials, and Android service intents are not an appropriate transport for it. A profile-ID command with service-side repository lookup is the preferred boundary, provided the existing repository can be safely injected into the service.

### Safe implementation order

1. Inspect the existing profile repository, profile identifier type, encryption/decryption API, outbound builder and complete-config builder. Reuse the established domain types; do not invent a parallel credential store.
2. Define a small application-owned sing-box service contract using the existing profile identifier and explicit lifecycle result/state types.
3. Implement the dedicated `VpnService` as the sole owner of the libbox command server, TUN descriptor and platform callbacks. The service must own a bounded startup/stop handshake; a started service intent is not readiness.
4. Implement all 27 methods of the exact generated `PlatformInterface`. Unsupported optional capabilities must return explicit unsupported behavior consistent with libbox's contract; required network and TUN callbacks must be real.
5. Implement TUN policy translation and tests before enabling any route. Include API-level behavior for route exclusions, package filters, DNS mode, IPv4/IPv6, and socket protection.
6. Integrate the service contract with the shared arbiter and the live Kill Switch guard. A Kill Switch-enabled WireGuard state remains a hard block; never auto-disable it.
7. Only after the above compiles and passes tests, replace the Koin NoOp binding, add the service manifest entry, and expose the sing-box start UI.
8. Verify merged manifests for F-Droid, Google and standalone flavors; build all intended ARM variants; run instrumentation and real-device handoff tests.

### Explicit non-goals for this checkpoint

No VPN service class, `PlatformInterface` implementation, `VpnService.Builder` translator, manifest entry, production Koin binding, or sing-box UI action is added by this checkpoint. This avoids creating a second owner of Android's VPN slot before startup and teardown are awaitable and tested.


## Profile-to-service boundary review — 2026-12-29

The profile loader and repository wiring were inspected after the preceding implementation checkpoint.

### Confirmed existing profile path

- `ProxyProfileRepository` is registered in `DatabaseModule` as `RoomProxyProfileRepository`.
- `RoomProxyProfileRepository.getById()` decrypts the stored configuration through `ProxyProfileCrypto`; the Android implementation uses an Android Keystore AES-256-GCM key.
- `ProxyProfileConnectionLoader` accepts only a profile ID, retrieves the domain profile, rejects disabled profiles, reparses the stored share link, and checks protocol/endpoint metadata before returning `ProxyConnectionConfig`.
- The loader's result is secret-bearing in memory. It must never be put in an Intent extra, persisted in plaintext, logged, or sent to analytics.
- The profile repository is already a singleton in the app's Koin database module, so a service created in the normal app process can resolve the same repository. A separate Android process would change that assumption and is not planned.

### Required command boundary for the dedicated VPN service

Use explicit service commands with a profile ID only:

- `ACTION_START`: carries a validated, nonblank profile ID and a unique request ID. The service loads and validates the profile itself.
- `ACTION_STOP`: requests idempotent shutdown for the currently owned session.
- No command carries raw share links, passwords, UUIDs, private keys, or generated JSON.
- A service-start request is not a connected signal. The controller must await a correlated startup result emitted only after permission, libbox core, and TUN readiness have all succeeded.
- Startup failure must close any partially initialized core, command server, monitor, and TUN resources before reporting failure.
- Stop must be idempotent and complete only after all owned resources are closed and the service has relinquished Android's VPN slot. Timeout or uncertain teardown must return failure and block the other engine from starting.
- The service must not acquire `VpnEngineLock` from its lifecycle callbacks. The caller owns the lock while coordinating engine handoff; service internals use a separate lifecycle mutex and must avoid callback cycles.

### TUN policy and platform adapter boundary

The current complete-config builder accepts explicit TUN addresses, stack, auto-route, strict-route, route include/exclude lists, and DNS mode. It does not itself prove that Android's `VpnService.Builder` was configured equivalently. The Android adapter must be the source of truth for both the Android TUN and the JSON options passed to libbox.

Before a service implementation can be considered safe, add tests that verify:
- every supported `TunOptions` field has an explicit Android mapping or an explicit unsupported rejection;
- package allow/deny rules cannot be combined or silently ignored;
- IPv4 and IPv6 addresses/routes are handled consistently;
- DNS hijack/native/disabled modes have matching Android DNS and route behavior;
- the proxy endpoint and bootstrap DNS cannot loop into the tunnel;
- protected sockets and interface auto-detection use actual Android network state;
- partial startup and permission revocation close the TUN descriptor and all monitors.

### Current gate

The loader and its focused unit tests have been committed and read back from GitHub. No CI run has yet been returned for those commits. The service command boundary above is a design contract, not an implemented Android service. The manifest, NoOp Koin binding, and user-facing connect controls remain unchanged. Do not mark sing-box as connected or expose a functional connect action until the complete platform adapter, TUN mapping, awaited lifecycle, CI, merged-manifest and device checks pass.

## Implementation progress — 2026-12-31

The following preparatory TUN work is now present on the draft multiprotocol branch:

- `TunOptionsSnapshot` reads the libbox TUN getters once and copies stateful iterators into immutable lists.
- `AndroidTunOptionsPreflight` rejects unsupported or unsafe-to-represent policies before builder application, including unsupported strict-route behavior, invalid address families/prefixes, unsupported legacy route exclusions, conflicting app allow/deny lists, and Android HTTP-proxy limitations.
- `AndroidTunConfigurationPlanner` converts the validated snapshot into an API-aware immutable plan. Android 13+ route exclusions remain explicit; older Android versions require libbox-provided legacy route ranges rather than silently dropping exclusions.
- `AndroidTunConfigurationApplier` applies that plan to a supplied `VpnService.Builder`, including MTU, interface addresses, DNS, routes, supported exclusions, app filters, and optional system HTTP proxy.

CI workflow run [52941984615](https://github.com/Vali1370/Fireman-N-vpn/actions/runs/52941984615) completed successfully for formatting, the libbox artifact audit, action-lock checks, and unit tests.

These changes are only the TUN-policy preparation and builder-application layer. They do **not** establish a VPN interface, retain or close a `ParcelFileDescriptor`, implement the complete libbox `PlatformInterface`, start the libbox command server/core, or provide an awaitable Android VPN service lifecycle. The manifest still has no Fireman-owned sing-box VPN service, and `ExternalVpnEngineController` remains bound to the no-op implementation. Sing-box connection controls must remain unavailable until those lifecycle and handoff gates are implemented and tested.

## TUN descriptor ownership primitive — 2026-12-31

Added `TunDescriptorLease` and focused JVM tests.

- The lease exposes the integer descriptor only while it is open.
- Closure is serialized and idempotent, including concurrent close calls.
- A close failure is propagated and the lease remains closed; the enclosing `SerializedVpnEngineLifecycle` must therefore remain `FAILED` rather than treating the VPN slot as released.
- The future Android service should wrap its service-owned `ParcelFileDescriptor` with this lease, pass the descriptor to libbox, and close it only after the core has stopped using it.

The lease is a platform-independent ownership primitive, not a live Android TUN implementation. It is not yet wired to `VpnService`, `PlatformInterface.openTun`, libbox, or the production engine controller. Unit tests were added but have not yet been run by Gradle/CI.


## Android TUN opener primitive — 2026-12-31

Added `AndroidTunInterfaceOpener` as the first Android-facing TUN boundary:

- It snapshots libbox `TunOptions` once, runs the existing fail-closed preflight/planner, applies the resulting plan to a fresh `VpnService.Builder`, and calls `establish()`.
- A null result from Android is treated as a startup failure; no fake descriptor or successful-ready state is returned.
- The resulting `ParcelFileDescriptor` is retained by `TunDescriptorLease`; the raw descriptor is handed to libbox while the PFD remains open.
- If obtaining the raw descriptor fails after establishment, the PFD is closed and any close failure is attached as a suppressed exception.
- The caller must retain the lease until libbox has fully stopped using the TUN. This opener does not create a service, start libbox, or prove that the VPN is running.

The new file was read back from the feature branch at commit `c925d07b2601467ebb1e4d171caf6fe825b10fde`. CI for this commit has not yet been observed. Android instrumentation/device validation is still required, especially for VPN consent/revocation, builder policy, descriptor teardown, and failed startup. The production controller remains a no-op and the Draft PR remains unmerged.
