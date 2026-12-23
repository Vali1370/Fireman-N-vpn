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
- Before adding a sing-box start API, refactor the ownership boundary so exactly one layer acquires the mutex and passes the protected operation through; do not work around this with a second mutex or fire-and-forget stop intents.

This is a deliberate integration gate: the current `VpnEngineArbiter` is a useful primitive, but it is not yet a safe drop-in wrapper around the existing coordinator methods.
