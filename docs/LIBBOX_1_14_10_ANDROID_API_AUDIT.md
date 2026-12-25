# Fireman VPN — libbox 1.14.10 Android API and lifecycle audit

Status: pinned-source audit only. This document is not proof that Fireman's Gradle build resolves or compiles against the published AAR.

## Source pin

The reference Android client source was inspected at the exact commit whose `version.properties` sets `VERSION_NAME=1.14.10`:

- Repository: https://github.com/SagerNet/sing-box-for-android
- Commit: https://github.com/SagerNet/sing-box-for-android/commit/dccb1e2af2421180e27ed0b2762055137e24314a
- `VPNService.kt` blob: `fad2b8f729cea6a8b3d573a306e2e3fa1bc5a3a4`
- `BoxService.kt` blob: `11174c063ec398d86372b2c6f6401443b0acc46f`
- `PlatformInterfaceWrapper.kt` blob: `c9d7b104ba57609ce3a9faf77e108cd3ac5e3f0d`
- `Application.kt` blob: `024ced496ce3805b56896271690ccdeeb77a2a66`

These files are research references only. Do not copy GPL-licensed implementation code into this repository; implement the adapter independently and review the applicable license obligations before distributing a combined binary.

## Confirmed API entry points used by the pinned Android client

The source uses the following libbox Java/Kotlin API entry points:

- `Libbox.setup(SetupOptions)` once during application initialization. The setup options set base, working, and temporary paths.
- `CommandServer(handler, platformInterface)`, followed by `start()`.
- `CommandServer.startOrReloadService(config, OverrideOptions)` to start or reload the core using the complete JSON configuration.
- `CommandServer.closeService()` to request core service shutdown.
- `CommandServer.close()` to close the command server after service shutdown.
- `PlatformInterface.openTun(TunOptions)` to establish the Android TUN and return its file descriptor.
- `PlatformInterface.autoDetectInterfaceControl(fd)` to protect the upstream/control socket from being routed back into the VPN.
- `Libbox.DNSModeDisabled` is used by the Android TUN adapter when deciding whether to add DNS servers to the Android VPN builder.

The exact generated Java signatures still must be checked against the downloaded 1.14.10 AAR or its matching sources JAR before writing compiling Fireman adapter code. The source-level method names above are not a substitute for that binary/API check.

## PlatformInterface obligations observed in the reference adapter

The pinned `PlatformInterfaceWrapper.kt` implements these callbacks. Fireman must verify the complete abstract interface in the exact AAR and implement every required callback; do not ship a partial adapter that throws for a callback the core may invoke.

- VPN/control: `usePlatformAutoDetectInterfaceControl`, `autoDetectInterfaceControl`, `openTun`.
- Network ownership and discovery: `findConnectionOwner`, `getInterfaces`.
- Default-network lifecycle: `startDefaultInterfaceMonitor`, `closeDefaultInterfaceMonitor`.
- Platform capabilities: `underNetworkExtension`, `underAppStore`, `includeAllNetworks`, `clearDNSCache`.
- Wi-Fi and local DNS: `readWIFIState`, `localDNSTransport`.
- Neighbor monitoring: `startNeighborMonitor`, `closeNeighborMonitor`.
- Optional platform shell/bridge integration in the reference client: `usePlatformShell`, `checkPlatformShell`, `openShellSession`, `readSystemSSHHostKey`, `lookupSFTPServer`, `tailscaleHostname`, `usePlatformBridge`, `createBridge`, `lookupUser`, and `registerMyInterface`.

Fireman should initially disable optional root/shell/bridge features through truthful capability values where the AAR contract permits it. It must still implement every abstract callback required by the generated interface. No stub may silently claim a capability that Fireman does not provide.

## Android VPN service and TUN contract

The pinned reference `VPNService.kt`:

1. Extends Android `VpnService` and implements the platform interface.
2. Checks VPN permission before establishing a TUN.
3. Builds the Android VPN interface from libbox-provided MTU, IPv4/IPv6 addresses, DNS servers, route prefixes, route exclusions, and package allow/deny lists.
4. On Android 13+ uses `addRoute(IpPrefix)` and `excludeRoute(IpPrefix)`; on older Android versions it uses the route address/prefix values supplied by libbox.
5. Stores the returned `ParcelFileDescriptor` as service-owned state and returns its FD to libbox.
6. Implements `autoDetectInterfaceControl(fd)` using `VpnService.protect(fd)`.

Fireman must consume the `TunOptions` supplied by libbox rather than hardcoding a second independent TUN policy. In particular, DNS, IPv6, route exclusions, per-app routing, MTU, and strict-route behavior must be passed through deliberately.

## Shutdown ordering and the important reference-client caveat

The reference `BoxService` has more than one shutdown path:

- Its command-server `serviceStop()` callback closes the stored TUN descriptor and calls `closeService()`.
- Its full service-stop path also stops the default network monitor, calls `closeService()`, closes the `CommandServer`, then marks the service stopped and stops the Android service.
- Startup failure cleanup closes the descriptor, stops the network monitor, and closes both service and command server when initialized.

Fireman must not treat the shorter `serviceStop()` callback as proof that the Android VPN service and command server have fully terminated. The handoff completion result must only be returned after all of the following are true:

1. New start/reload requests are rejected while stopping.
2. Core service shutdown has completed successfully.
3. Command server is closed.
4. Network/interface monitors and owned callbacks are stopped.
5. The retained `ParcelFileDescriptor` is closed exactly once.
6. Android service shutdown has completed or the service has reported a terminal stopped state.
7. Any cleanup failure is propagated; the other VPN engine must not start.

The same idempotent cleanup path must be used for user disconnect, Android `onRevoke()`, startup failure after TUN establishment, service destruction, and process/lifecycle recovery. Do not use `GlobalScope` or fire-and-forget cleanup. Use a service-owned `CoroutineScope(SupervisorJob() + dispatcher)`, a serialized state machine, and an awaitable stop result.

## Manifest integration warning

The reference manifest declares its VPN service with:

- `android.permission.BIND_VPN_SERVICE`
- intent action `android.net.VpnService`
- a foreground-service type and related permissions appropriate to that app's target SDK and distribution.

Do not copy the reference service's foreground-service type blindly. Fireman must inspect the merged manifest for every intended flavor alongside the manifest contributed by `com.wgtunnel:backend`, confirm there is only one active TUN owner at a time, and choose the foreground-service declaration and permissions based on Fireman's own target SDK and Play/F-Droid distribution requirements.

The current Fireman manifest does not yet declare a sing-box VPN service. No service class or manifest entry is added by this audit.

## Fireman-specific implementation sequence

1. Obtain the official pinned AAR and matching sources artifact; independently verify their release checksums.
2. Inspect the AAR's actual `classes.jar`, generated interfaces, and four native ABI entries.
3. Resolve the exact dependency in the project and run dependency/license checks without changing the repository license.
4. Write a Fireman-owned adapter that compiles against the actual artifact and implements the complete interface.
5. Add a serialized Android `VpnService` lifecycle with an awaitable, idempotent cleanup contract.
6. Review the merged manifest for all flavors and both VPN backends.
7. Add unit tests for state transitions and failure propagation, then instrumentation/device tests for permission, TUN establishment, revoke, process death, network change, and bidirectional handoff.
8. Only after those gates pass, replace `NoOpExternalVpnEngineController` and expose sing-box connect controls.

## Current validation status

- Reference source pin and source blob identities: inspected.
- AAR checksum and archive contents: not yet verified by executing the repository verifier.
- Generated API signatures from the exact AAR: not yet verified.
- Gradle dependency resolution/build: not run.
- Fireman VPN service implementation: not added.
- TUN lifecycle and handoff tests: not run.
