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

## Reference-source findings that Fireman must handle deliberately

The pinned reference Android client source was inspected for behavioral details, but its implementation is not copied. Several behaviors must not be inherited blindly:

- The reference service consumes `inet4RouteAddress` / `inet6RouteAddress` and `inet4RouteExcludeAddress` / `inet6RouteExcludeAddress` on Android 13+; on older releases it consumes `inet4RouteRange` / `inet6RouteRange`. Fireman must choose the correct getter family for the runtime API level and must not silently omit exclusions on older releases.
- The reference service uses a default route when an explicit route iterator is empty and an interface address family is present. Fireman must make that fallback an explicit, tested policy; it must obtain a fresh iterator for each independent inspection rather than relying on an iterator after it has been consumed.
- The reference implementation reads the DNS mode and adds DNS servers only when DNS mode is not disabled. Fireman must preserve that condition and validate every supplied server before passing it to Android.
- The reference implementation catches `NameNotFoundException` while adding allowed/disallowed packages and continues. Fireman must not silently skip a requested package rule: it should report a structured startup failure (or apply a documented, user-visible policy) so the effective app-routing scope cannot quietly broaden.
- The reference service exposes the HTTP proxy only on Android 10+ and uses the bypass-domain list. It does not demonstrate enforcement of the match-domain list in the Android system proxy. Fireman must not claim match-domain enforcement unless it implements and tests it independently; unsupported semantics must fail clearly or be surfaced as unsupported.
- Although `getStrictRoute()` exists in the 1.14.10 `TunOptions` API, the inspected reference `openTun` implementation does not visibly branch on it. Fireman must define and test strict-route behavior explicitly instead of assuming the reference implementation covers it.
- Each iterator is stateful. Code must not consume an iterator while validating and then expect it to still contain values during builder application. Snapshot each getter exactly once into immutable values, or obtain a fresh iterator from the getter for each pass if the generated API guarantees a new iterator.

## Adapter acceptance tests before service integration

- Explicit IPv4 and IPv6 route lists are translated without loss on Android 13+.
- Legacy IPv4 and IPv6 route ranges are translated on API 26–32, with exclusions handled according to a tested supported strategy; if exact exclusion semantics cannot be preserved, startup fails rather than widening traffic capture.
- Empty explicit route lists produce only the documented default-route fallback, independently for each address family.
- Disabled DNS mode results in no Android DNS server additions; enabled modes preserve all validated supplied DNS servers.
- A missing package in either allow or deny list cannot be silently ignored.
- HTTP proxy disabled means no proxy is installed. Enabled proxy settings are accepted only when the server, port, bypass list, and required match semantics can be represented accurately on the current API level.
- Strict-route mode has explicit expected behavior and negative tests for any unsupported combination.
- Repeated access to an iterator cannot produce different policy due to accidental double-consumption.

## Generated TUN iterator API verified from the pinned AAR

The PR workflow now runs the AAR checksum/ABI/API audit on pull requests. On 2026-12-29, the audit completed successfully for libbox 1.14.10 and `javap -public` confirmed these exact generated Java contracts:

- `RoutePrefix`: public constructor; `address(): String`, `mask(): String`, `prefix(): int`, and `string(): String`.
- `RoutePrefixIterator`: `hasNext(): boolean` and `next(): RoutePrefix`.
- `StringIterator`: `hasNext(): boolean`, `len(): int`, and `next(): String`.
- `StringBox`: `getValue(): String` and `setValue(String)`.
- `TunOptions.getDNSMode()` returns `StringBox`; DNS servers, package lists, proxy domain lists, and all IPv4/IPv6 address/route collections are exposed through the iterator interfaces above.

The iterator APIs expose no reset/rewind operation. Treat each returned iterator as single-pass: snapshot it once, validate the snapshot, then build Android state only from the immutable snapshot. The `len()` method on `StringIterator` is available, but it must not be treated as a substitute for iterating and validating the actual values.

The successful audit verifies the published AAR checksum, the four expected native ABI entries, and the selected generated API classes. It does not prove that the Android VPN service exists, that TUN policy is correct on a device, or that a live proxy connection works.

## Initial immutable TUN-options snapshot

The first adapter implementation slice is now present in `TunOptionsSnapshot.kt`.

- It copies every getter group from the pinned `TunOptions` interface: auto-route and strict-route flags, DNS mode and servers, IPv4/IPv6 interface addresses/routes/exclusions/ranges, included/excluded packages, HTTP proxy settings and domains, and MTU.
- Every generated iterator is exhausted once and copied to an independent Kotlin list. The snapshot keeps route entries in libbox's canonical `RoutePrefix.string()` form.
- Required iterator/value wrappers are checked for null rather than silently treated as empty configuration.
- A focused JVM test verifies string iterator exhaustion and that the resulting snapshot remains independently reusable.
- This is intentionally only a data-capture layer. It does not yet validate IP/CIDR syntax, choose API-level route behavior, apply DNS/package/proxy policy, open a TUN, or claim strict-route support. Those remain separate translator and Android-service gates.

The implementation is compiled and tested by the PR workflow before further adapter work is layered on top.


## Fail-closed Android TUN preflight slice

AndroidTunOptionsPreflight is now the first policy gate after TunOptionsSnapshot and before any future VpnService.Builder mutation. It is intentionally not an Android service or TUN builder.

The preflight currently checks:

- Android API level against the app's minimum, TUN MTU bounds, presence of at least one interface address, numeric IP/CIDR syntax, address-family consistency, and IPv6's minimum MTU.
- The supported libbox DNS mode set. When Android DNS is required by an enabled auto-route policy, every supplied DNS server must be a numeric IP literal; hostnames are rejected rather than implicitly resolved.
- Android's mutually exclusive allowed-application and disallowed-application lists, and rejects package filtering when auto-route is disabled.
- The API 26–32 legacy route-range path: if explicit routes or exclusions were requested, the corresponding precomputed libbox route-range list must be present. This avoids silently falling back to a broad default route when the legacy route-range iterator is missing.
- Strict-route requests are rejected until Fireman has a tested Android implementation for their exact semantics.
- HTTP proxy API availability, server/port validity, and rejection of match-domain rules that Android's system proxy cannot enforce.

Focused JVM tests were added for valid IPv4 options and the strict-route, legacy-route, mixed package-list, non-numeric DNS, and unsupported HTTP match-domain failure cases. These tests have been committed but are not yet confirmed by CI.

This preflight is deliberately conservative. It does not yet apply VpnService.Builder settings, verify that package names exist on the device, prove that libbox's legacy route ranges encode every exclusion correctly, or establish a TUN descriptor. The next implementation slice must add an API-level-aware builder translator and tests before a dedicated VpnService is exposed.


## Pull-request CI verification — 2027-01-01

The expanded libbox artifact audit and the existing automated checks completed successfully for feature-branch commit `7fcdb42739a2ab3a030348e44f7fffe17368e9c9` (workflow run [52990747986](https://github.com/Vali1370/Fireman-N-vpn/actions/runs/52990747986)). The completed jobs were:

- `format_check`: success.
- `actions_lock`: success.
- `libbox_artifact_audit`: success.
- `unit_tests`: success.
- `format_branch`: skipped (not a failure).

The audit output includes generated API inspection for the expanded platform-related surface, including `WIFIState`, `StringBox`, `StringIterator`, `RoutePrefix`, `RoutePrefixIterator`, `TunOptions`, `SetupOptions`, and `ShellSession`. This is evidence that the checked-in audit script runs and that the selected artifact classes can be inspected; it is not evidence that a Fireman `PlatformInterface` implementation, Android VPN service, or live proxy connection exists.

**Next implementation gate:** add the Fireman-owned adapter against the pinned AAR, starting with real socket protection and supported Android network discovery/monitor callbacks. Any callback whose semantics cannot be implemented truthfully must be exposed as unsupported according to the generated API contract. Keep the production controller bound to the no-op implementation until the dedicated service and both handoff directions are fully tested.


## Fail-closed Android VPN socket-protection primitive

Added `AndroidVpnSocketProtector`, a small Android orchestration boundary intended to be supplied with the active `VpnService.protect(fd)` function by the future dedicated sing-box service. It rejects negative descriptors, converts Android security denial into an `IOException`, and treats a `false` result as a hard failure. The caller must not continue core startup after a protection failure because an unprotected control socket can be routed back into the VPN and create a connectivity loop.

Four JVM tests cover descriptor forwarding, invalid-descriptor rejection without invoking the platform, a false platform result, and security-exception propagation. This primitive is not yet wired to `PlatformInterface.autoDetectInterfaceControl`; no service or socket-protection capability is advertised until that integration exists. The production external-engine controller remains no-op.


## Initial Android network inventory primitive

`AndroidNetworkSnapshotProvider.kt` now reads Android's current `ConnectivityManager.allNetworks` inventory into immutable snapshots. Each snapshot records the real interface name, nullable OS interface index, default-network identity, observed transport, metered state, MTU, link addresses, DNS servers, and routes from `LinkProperties`.

This is deliberately only a read-only inventory primitive:

- It does not fabricate an interface when Android omits `LinkProperties` or an interface name.
- It keeps VPN transport explicitly distinguishable from Wi-Fi, cellular, and Ethernet; a future adapter must not treat a VPN interface as a physical upstream.
- A missing OS interface index remains null; it is not replaced with an invented value.
- It does not claim to implement `getInterfaces()`, connection-owner lookup, DNS transport, or network-change monitoring.
- It is not yet wired to the libbox `PlatformInterface`, and has not yet been compile- or device-validated.

Next acceptance work is to add lifecycle-owned `ConnectivityManager.NetworkCallback` registration with symmetric, awaitable unregistration, then map these snapshots to the exact generated libbox `NetworkInterface` model after rechecking the pinned 1.14.10 AAR constructors and getters. Connection-owner lookup must remain explicitly unsupported until a real Android implementation is verified.


## Default-network change monitor

`AndroidNetworkChangeMonitor.kt` registers a `ConnectivityManager.NetworkCallback` for the Android default network. Availability, loss, capability, and link-property events trigger a fresh inventory read through `AndroidNetworkSnapshotProvider`. The returned `Closeable` unregisters the exact callback once; callbacks queued after closure are ignored. Snapshot exceptions are reported through the supplied failure callback rather than converted into an empty or fabricated inventory.

The app manifest now explicitly requests `ACCESS_NETWORK_STATE`, required for network inventory and callback registration. This monitor is a primitive only: no service currently owns it, it is not connected to libbox's `startDefaultInterfaceMonitor` / `closeDefaultInterfaceMonitor` callbacks, and it has not been built or tested on-device. The eventual VPN service must retain the registration and close it as part of its serialized shutdown before reporting terminal state.

## Android network inventory mapping slice — 2027-01-01

The Android snapshot now captures the additional fields required by the pinned libbox 1.14.10 `NetworkInterface` model:

- interface index and observed OS interface flags (nullable when Android cannot provide them);
- interface MTU, interface addresses, transport type, and metered state;
- DNS servers and default-route gateways;
- the full route-destination list retained separately for future policy decisions.

`AndroidLibboxNetworkInterfaceMapper` converts those snapshots into the generated libbox `NetworkInterface` objects and a single-pass `NetworkInterfaceIterator`. It omits a snapshot when the OS interface index or flags are unavailable rather than fabricating required model fields. The string iterator reports its actual list length and does not support rewinding.

Mapping rules follow the pinned Android reference implementation at commit `dccb1e2af2421180e27ed0b2762055137e24314a` where the 1.14.10 model permits it:

- Wi-Fi, cellular, and Ethernet map to their corresponding libbox constants.
- VPN and unclassified transports map to `InterfaceTypeOther`; libbox 1.14.10 exposes no dedicated VPN interface type.
- Interface flags are derived from observed Android `NetworkInterface` properties and the network's Internet capability.
- Gateways include only non-any-local gateways on default routes.

The pinned generated model exposes DNS servers and gateways but no DNS-search-domain setter, so search domains are not fabricated or placed in an unrelated field. This mapper is a reusable conversion primitive; it is **not yet wired into a concrete `PlatformInterface.getInterfaces()` implementation**, and it does not establish a VPN service or connect the default-network listener. Focused JVM tests cover the string iterator's length and single-pass behavior. The full CI result and compilation check remain the acceptance gate.

## Default-interface listener bridge — 2027-01-01

Added `AndroidLibboxDefaultInterfaceMonitor` as a listener adapter over the Android default-network callback primitive.

- On a default-network observation with a known OS interface index, it calls the pinned libbox listener method `updateDefaultInterface(name, index, false, false)`.
- The two optional cost/constrained flags are kept false to match the pinned Android reference client at commit `dccb1e2af2421180e27ed0b2762055137e24314a`; Android metered state is not incorrectly reused as both flags.
- If Android reports no active default network, it sends the reference-compatible empty name and index `-1`.
- If a default network exists but its interface details/index cannot be observed, it reports a failure rather than fabricating a name or index.
- The returned `Closeable` owns the exact Android callback registration and must be retained and closed by the future VPN service.
- Listener notifications currently run on Android's connectivity callback thread. The service adapter must keep listener work non-blocking or dispatch it to its own serialized executor.
- The pinned reference implementation does not emit `updateNetworkPath`; this adapter deliberately does not invent a network-path string.

This bridge is still not registered by a production `PlatformInterface`, because no dedicated sing-box VPN service exists yet. The future service must own one monitor instance per libbox listener registration, replace/close old registrations safely, and close every registration during serialized teardown.

### Point-in-time interface inventory provider

Added `AndroidLibboxNetworkInterfaceProvider.getInterfaces()` as the concrete read-only inventory entry point for the future `PlatformInterface.getInterfaces()` delegation. Every call obtains a fresh Android snapshot and returns a single-pass libbox iterator backed by immutable mapped values.

The interface `IFF_UP` flag now comes from `java.net.NetworkInterface.isUp`; Internet capability is not used as a proxy for interface state, and `IFF_RUNNING` is not asserted without an observed source. Loopback, point-to-point, and multicast flags are populated only from the corresponding OS interface properties. If the OS cannot resolve an interface index or flags, that network is omitted rather than represented with guessed values.

This remains an adapter primitive, not a production `PlatformInterface`: no libbox command server or dedicated `VpnService` currently owns it.



## Service-owned network monitor registry — 2027-01-01

Added `AndroidLibboxNetworkMonitorRegistry` as the ownership boundary for the two network callbacks already prepared for the future platform adapter:

- `getInterfaces()` delegates to the point-in-time Android-to-libbox inventory provider and refuses new calls after registry shutdown.
- `startDefaultInterfaceMonitor(listener)` retains one Android callback registration per listener identity. Re-registering the same listener first closes its previous registration.
- `closeDefaultInterfaceMonitor(listener)` removes and closes only that listener's exact registration.
- `closeAll()` atomically prevents further registrations, detaches all outstanding registrations, attempts to close every one, and aggregates cleanup failures rather than abandoning later callbacks after the first failure.
- The class implements `Closeable` so the eventual VPN service can own it as a resource in its serialized teardown sequence.

This registry is deliberately a delegation component, not a concrete implementation of the generated `PlatformInterface`. The service must still implement all remaining abstract callbacks, construct the registry with the Android context-bound providers, and invoke `closeAll()` as part of awaited teardown. It does not create a VPN service, start libbox, or enable a production connect action. Compilation and CI validation of this new class are pending.


### Retryable callback cleanup hardening — 2027-01-01

The registry cleanup contract was tightened after reviewing failure recovery:

- A listener registration is retained until its `Closeable.close()` returns successfully. A failed unregister is not silently forgotten.
- Re-registering an existing listener first closes the old registration; if that close fails, the new registration is not installed and the old one remains available for retry.
- `closeAll()` prevents new registrations immediately, attempts every outstanding close, removes only successful registrations, and aggregates failures.
- A later `closeAll()` call retries registrations whose previous close failed. This is required for the outer serialized lifecycle's non-cancellable cleanup retry to have a real resource to retry.

This is still a service-owned callback registry, not a complete `PlatformInterface` or VPN service. The Android network monitor's returned closeables are idempotent via their active-state guard; the eventual service must still await registry cleanup and propagate any remaining failure.
