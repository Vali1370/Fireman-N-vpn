# libbox 1.14.10 — Android platform adapter contract

Status: verified API inventory and implementation contract; no Android adapter is implemented by this document.

## Evidence

The exact official `libbox-android:1.14.10` AAR was inspected by the repository's successful `libbox_artifact_audit` workflow (run `52105504872`, job `161140200548`). The job verified the published AAR SHA-256 and all four packaged native ABIs, then printed the generated public API with `javap`.

This document records the generated API surface from that job output. It does not claim that Fireman's app compiles against the dependency or that any VPN runtime behavior has been tested.

## Complete PlatformInterface surface

The generated Java interface has 27 abstract methods:

| Area | Methods | Fireman implementation rule |
| --- | --- | --- |
| TUN and socket protection | `openTun(TunOptions)`, `autoDetectInterfaceControl(int)`, `usePlatformAutoDetectInterfaceControl()` | Build the Android TUN from the supplied options. Protect the core's outbound/control socket using the owning `VpnService.protect(fd)`. Never report protection support unless it is actually wired. |
| Network discovery | `getInterfaces()`, `findConnectionOwner(int,String,int,String,int)`, `registerMyInterface(String)` | Return real Android network/interface and connection-owner data. Do not fabricate placeholder interfaces, UIDs, or ownership. |
| Network monitors | `startDefaultInterfaceMonitor(InterfaceUpdateListener)`, `closeDefaultInterfaceMonitor(InterfaceUpdateListener)`, `startNeighborMonitor(NeighborUpdateListener)`, `closeNeighborMonitor(NeighborUpdateListener)` | Register and unregister listeners symmetrically. Stop and await monitors during every cleanup path. |
| DNS and Wi-Fi | `clearDNSCache()`, `localDNSTransport()`, `readWIFIState()` | Implement using real platform state and supported libbox objects. If a capability is unavailable, return the API-defined unsupported/null state rather than fabricated data. |
| Notifications | `sendNotification(Notification)`, `cancelNotification(String,int)` | Route to app-owned notification channels and honor cancellation identifiers. |
| Optional shell / bridge / remote integrations | `checkPlatformShell()`, `createBridge(BridgeOptions)`, `lookupSFTPServer()`, `lookupUser(String)`, `openShellSession(PlatformUser,String,StringIterator,String,int,int)`, `readSystemSSHHostKey()`, `tailscaleHostname()`, `usePlatformBridge()`, `usePlatformShell()` | Initially advertise these capabilities as unavailable and reject invocation safely. Do not claim shell, bridge, SFTP, SSH, or Tailscale support without a real implementation. |
| Platform flags | `includeAllNetworks()`, `underAppStore()`, `underNetworkExtension()` | Return values that truthfully describe this Android app and its routing policy. |
 
The exact signatures, including return types and declared exceptions, are pinned in `LIBBOX_1_14_10_ANDROID_API_AUDIT.md`. This table is a responsibility map, not a replacement for the generated interface.

## Complete TunOptions getter inventory

The generated `TunOptions` interface exposes these accessors:

- Routing: `getAutoRoute()`, `getStrictRoute()`.
- DNS: `getDNSMode()`, `getDNSServerAddress()`.
- IPv4: `getInet4Address()`, `getInet4RouteAddress()`, `getInet4RouteExcludeAddress()`, `getInet4RouteRange()`.
- IPv6: `getInet6Address()`, `getInet6RouteAddress()`, `getInet6RouteExcludeAddress()`, `getInet6RouteRange()`.
- Per-app routing: `getIncludePackage()`, `getExcludePackage()`.
- HTTP proxy: `isHTTPProxyEnabled()`, `getHTTPProxyServer()`, `getHTTPProxyServerPort()`, `getHTTPProxyBypassDomain()`, `getHTTPProxyMatchDomain()`.
- Interface: `getMTU()`.

All of these accessors must be considered by the TUN translator. The translator must not silently drop a configured route, route exclusion, DNS server, package rule, or proxy setting. Where Android's `VpnService.Builder` cannot represent a requested option on a particular API level, the implementation must apply a documented compatible behavior or fail startup with a clear error; it must not claim the requested policy was applied when it was not.

## TUN translation requirements

1. Validate MTU and every address/prefix before mutating the builder.
2. Apply both IPv4 and IPv6 interface addresses and route policy. Preserve explicit exclusions and ranges according to the supported Android API level.
3. Apply DNS servers only when the libbox DNS mode requires Android DNS configuration; do not invent DNS addresses.
4. Apply include/exclude package rules with Android's per-app VPN APIs. Detect conflicting or invalid package sets and fail clearly.
5. Preserve strict-route semantics; do not silently convert strict routing into a broader default route.
6. Apply HTTP proxy settings only when enabled and representable. Preserve bypass/match domain behavior or fail explicitly if the platform API cannot enforce it.
7. Retain the returned `ParcelFileDescriptor` as service-owned state and return its FD to libbox. Close it exactly once on stop, revoke, startup rollback, and service destruction.
8. Ensure `protect(fd)` is called for core outbound sockets to prevent routing loops through the VPN itself.

## Lifecycle and security boundary

- Service intents carry only a profile identifier and an opaque request identifier. They must never carry a share URI, password, UUID, private key, or generated JSON.
- The service loads the encrypted profile from the repository and decrypts it in-process. Secret-bearing values remain in memory only and must never be logged or sent to analytics.
- A successful start is reported only after permission is granted, libbox setup and command server are ready, the core has started, and the TUN is established.
- A successful stop is reported only after core shutdown, command-server closure, monitor cleanup, TUN descriptor closure, and terminal Android service state.
- Startup or shutdown cleanup failure leaves the engine failed/occupied and blocks the other VPN engine from starting.
- The lifecycle callback must not reacquire `VpnEngineLock`; the required acquisition order remains `VpnEngineLock -> per-engine lifecycle mutex -> platform cleanup`.

## Implementation order

1. Implement and compile the full `PlatformInterface` adapter against the pinned AAR.
2. Implement a pure TUN-options snapshot/translator and unit tests for each getter group, including route exclusions, app rules, DNS modes, proxy settings, IPv4/IPv6 and MTU.
3. Add the dedicated Android `VpnService` and validate merged manifests for all app flavors.
4. Integrate the service-owned libbox command/core lifecycle and prove awaited cleanup.
5. Replace the no-op controller only after both handoff directions pass unit and device tests.

Until those gates pass, the sing-box engine must remain unavailable as a production Connect action.