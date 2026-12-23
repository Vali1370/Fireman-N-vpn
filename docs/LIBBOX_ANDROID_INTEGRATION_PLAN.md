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
