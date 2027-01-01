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


## Production VPN ownership call-path audit (Fireman branch)

The following Fireman files were read from `feature/multiprotocol-proxy-engine` during the ownership audit:

- `TunnelCoordinator.kt` blob `7edd7d1fcbd4c48e90f91a5d0f7c2f567dca4f3d`
- `VpnEngineLock.kt` blob `ec3545327447112d0c0843ab758e6502f4113578`
- `VpnEngineArbiter.kt` blob `bf45a06e7d37dd7def446d7d9751b66d5dedf276`
- `ExternalVpnEngineController.kt` blob `78d20b53613221d098e5edef80b68b894a9db95d`
- `TunnelProvider.kt` blob `a752555cb18dd6a2b1ab999c922a05c55015c490`
- `CoordinatorModule.kt` blob `b147f24299b32962baea61759180beee99e892c3`

### Existing WireGuard start boundary

Every inspected WireGuard start operation converges on `TunnelCoordinator.startTunnelInternal`. This includes the public start/start-if-idle path, restart of active tunnels, toggle, quick-start, quick-settings tile cold-start, and the internal loop used for multiple quick-start selections. Startup restoration and shortcuts ultimately call the same coordinator APIs. This is a useful central boundary: the external-engine shutdown check already runs before settings resolution and before the backend start request.

The existing boundary currently calls `ExternalVpnEngineController.stopIfRunning()` while `VpnEngineLock` is held. The controller contract explicitly forbids reacquiring that lock. A production sing-box implementation must therefore use an internal stop operation that is safe under the already-held lock and must await the complete service/TUN terminal state.

### Current dependency-injection state

`CoordinatorModule.kt` registers the singleton `VpnEngineLock` and `VpnEngineArbiter`, but binds `ExternalVpnEngineController` to `NoOpExternalVpnEngineController`. Consequently, the existing WireGuard guard is structurally present but does not stop any real alternative engine. No production sing-box service/controller is registered yet.

The arbiter's `switchTo` acquires the lock itself; `switchToLocked` is the non-reentrant entry point for code that already owns it. Do not call `switchTo` from `TunnelCoordinator`'s locked start path. Before production wiring, the sing-box connect/disconnect entry point and the WireGuard start boundary must be refactored to share one lock ownership policy. Avoid a second nested lock acquisition.

### Kill Switch / handoff safety gate

`TunnelCoordinator.applyKillSwitch` serializes lockdown changes with the same VPN lock and delegates to `TunnelProvider.applyKillSwitch`. `TunnelProvider` also exposes `disableKillSwitch`. This means a cross-engine handoff cannot assume that stopping the active WireGuard tunnel releases the Android VPN service: lockdown may retain a VPN interface/service.

Required policy before enabling sing-box handoff:

1. Read the persisted lockdown setting while holding the shared VPN lock.
2. If lockdown is enabled, do not disable it implicitly and do not start sing-box unless an explicitly designed protected handoff can preserve the lockdown guarantee without two simultaneous TUN owners.
3. If safe handoff is not implemented, return a clear failure and leave the current protection state unchanged.
4. Only report a successful engine switch after the previous engine's TUN descriptor and service are confirmed terminal and the target engine reports a successfully established TUN/core.
5. On any stop/cleanup failure, fail closed: do not start the target engine.

### Implementation boundary and remaining gates

The next production implementation should be split into independently testable pieces:

- A service-owned sing-box lifecycle controller with serialized states (stopped, starting, running, stopping, failed), idempotent cleanup, and an awaitable terminal stop result.
- A VPN-slot handoff coordinator that owns the shared lock exactly once and has explicit locked/unlocked entry points.
- A Kill Switch policy gate that refuses unsupported handoffs rather than silently disabling lockdown.
- A real target-start confirmation that distinguishes a running core from a merely accepted start command.
- Tests for stop failure, cancellation, concurrent starts, repeated stop, startup failure after TUN creation, revoke/service destruction, and Kill Switch enabled/disabled cases.

No production service, manifest entry, dependency binding, or UI connect action is added by this audit. The AAR/API, Gradle, and runtime validation gates above remain mandatory.


## Platform-independent lifecycle primitive added

A platform-independent lifecycle state machine has now been added for the future service adapter:

- `SerializedVpnEngineLifecycle.kt`
- `SerializedVpnEngineLifecycleTest.kt`

The primitive serializes calls with its own mutex and exposes `STOPPED`, `STARTING`, `RUNNING`, `STOPPING`, and `FAILED` through a read-only `StateFlow`.

Safety behavior:
- Repeated start while already running is idempotent.
- Start is rejected while cleanup is required (`FAILED`).
- If startup fails after partial resource allocation, stop/rollback is awaited before returning.
- A failed rollback leaves the state `FAILED` and blocks another start.
- A later successful explicit stop can recover a failed lifecycle to `STOPPED`.
- Stop failure never reports `STOPPED`.
- Cancellation during startup triggers a non-cancellable cleanup attempt before cancellation is rethrown.

This is deliberately not yet wired to Koin, Android `VpnService`, libbox, or `ExternalVpnEngineController`. The callbacks are contracts: a future adapter must only report start success after actual core/TUN readiness and stop success after the descriptor, monitors, command server, and Android service are fully released. The primitive itself cannot verify those platform facts.

Six unit tests were added for idempotent start/stop, partial-start rollback, failed cleanup, recovery, and fail-closed state. They have been authored but have not yet been executed by Gradle or CI.


### Cancellation recovery hardening

The platform-independent lifecycle primitive now retries its idempotent stop callback inside `NonCancellable` when cancellation interrupts startup or shutdown cleanup. It only reports `STOPPED` when that recovery attempt succeeds; otherwise it remains `FAILED`, preventing a subsequent engine start from assuming the VPN slot is free.

A regression test, `cancelledStopRetriesCleanupBeforeLeavingLifecycle`, covers cancellation during stop and verifies that the cleanup callback is retried before the lifecycle reaches its terminal state. This is still a callback-level unit test: it does not prove that Android's service, libbox command server, or TUN descriptor has been released. The adapter must provide an idempotent cleanup callback that awaits those real platform resources.


The lifecycle test suite has also been extended with two additional cases:

- `cancelledStartRunsNonCancellableCleanup`: cancellation during the start callback must run cleanup before the state is considered stopped.
- `concurrentStartAndStopCallbacksNeverOverlap`: concurrent lifecycle requests must not execute engine callbacks at the same time.

Together with the cancelled-stop regression case, these bring the authored lifecycle tests to nine. They remain unexecuted until the repository's Gradle unit-test workflow runs.


### Lock ownership and failed cancellation-recovery regression coverage

A follow-up read of the current production call paths confirms that the two mutexes have separate responsibilities and must have one documented acquisition order:

1. Cross-engine operations acquire the singleton `VpnEngineLock` exactly once.
2. While holding that lock, the caller invokes the selected engine's `SerializedVpnEngineLifecycle.start()` or `stop()`; the lifecycle's private mutex serializes callbacks for that engine.
3. Lifecycle callbacks are low-level service/core/TUN operations. They must not call `VpnEngineArbiter.switchTo()`, `TunnelCoordinator.exclusively()`, or reacquire `VpnEngineLock`.
4. The WireGuard `ExternalVpnEngineController.stopIfRunning()` callback is already invoked while `VpnEngineLock` is held and follows the same no-reacquisition rule.
5. Android service callbacks must signal/coordinate terminal state without recursively waiting on the same lifecycle operation that is currently stopping the service. In particular, do not make a stop callback await an `onDestroy()` path that tries to acquire the lifecycle mutex again.

This gives the intended order `VpnEngineLock -> per-engine lifecycle mutex -> platform cleanup`. It is an adapter contract, not an implemented service integration: the sing-box adapter and all Android callbacks still need review against it before production wiring.

Two additional lifecycle tests now cover failed non-cancellable recovery:
- `cancelledStopWithFailedRecoveryLeavesLifecycleFailedAndBlocksRestart`
- `cancelledStartWithFailedRecoveryLeavesLifecycleFailedAndBlocksRestart`

They verify that if the retry cleanup itself reports failure after cancellation, the lifecycle remains `FAILED` and rejects a new start. The test source was read back from GitHub after the change; the total authored lifecycle test count is now eleven. None of these tests have been executed by Gradle or CI.


## CI failure triage — 2026-12-26

The first full `on-pr` run for head `a84e7815abb9e6d33289f763824e2e041edeca2c` completed with failure:

- `actions_lock`: passed.
- `format_check`: failed because ktfmt reported 25 tracked Kotlin files needing formatting.
- `unit_tests`: compilation stopped in `currentBackStackEntryAsNavbarState.kt`: the `when(route)` expression omitted the newly added `Route.ProxyProfiles` case, producing a non-exhaustive expression and inferred `State<Unit>` instead of `State<NavbarState>`.
- `libbox_artifact_audit`: skipped because this run was triggered by `pull_request`, not `workflow_dispatch`.

The missing `Route.ProxyProfiles` navbar case has been added and read back from GitHub. The manual `format_branch` job has also been added to `.github/workflows/pr.yml`; when the existing `on-pr` workflow is manually run with the development branch selected, it runs `./gradlew format` and commits only tracked Kotlin formatting changes back to that selected branch. The job is gated to `workflow_dispatch` and has its own `contents: write` permission. This workflow has not yet been executed.

The original failed run predates the navbar fix and formatting job. A fresh PR run is required after the formatting workflow pushes its commit. The eleven lifecycle tests have not yet been confirmed as executed; the previous unit-test job failed during Kotlin compilation before test execution. Do not treat the authored test count as a passing test result.


### Follow-up CI run — 2026-12-26 (run 51977939298)

A subsequent `on-pr` run for head `81865d88033ba3d94419d88d9bdbce77b2775f4d` confirms the navbar compile fix is no longer the immediate blocker, but does not yet validate the app:

- `actions_lock`: passed.
- `format_check`: still failed on the same 25 Kotlin files. The `format_branch` job was skipped, as expected for a `pull_request` event; the manual `workflow_dispatch` run has not yet been observed.
- `unit_tests`: Gradle did not reach Kotlin compilation or test execution. The wrapper's attempt to download Gradle 9.9.4 received HTTP 403 from `services.gradle.org`. This is an infrastructure/download failure, not a test assertion result. Re-run after the manual formatting action and investigate/retry the wrapper distribution download if the 403 persists.
- `libbox_artifact_audit`: skipped because it is gated to `workflow_dispatch`; the pinned AAR remains unverified locally by this workflow.

A read-only production call-path check reconfirmed that WireGuard startup calls `ExternalVpnEngineController.stopIfRunning()` while holding the singleton `VpnEngineLock`, and the current Koin binding is still `NoOpExternalVpnEngineController`. Therefore the shared lock and lifecycle primitives are preparatory only: no production sing-box service adapter is registered, and Fireman must not expose a working sing-box Connect action until that adapter awaits real core/TUN shutdown and startup. The Android manifest also has not gained a sing-box VPN service declaration in this change set.

Current gate: run `on-pr` manually with `feature/multiprotocol-proxy-engine` selected to execute formatting and the pinned AAR audit; then verify the resulting branch commit and fresh PR checks. Do not merge this draft PR while formatting, unit tests, AAR/API verification, and real Android service integration remain incomplete.


### CI dependency-resolution follow-up — run 51978799972

The next PR-triggered run successfully downloaded the pinned Gradle 9.9.4 distribution, so the earlier HTTP 403 did not recur. Its observed results at the time of this note are:

- `actions_lock`: passed.
- `format_check`: failed during Gradle project configuration, before ktfmt could run. The `:buildSrc` classpath could not resolve Kotlin 2.4.21 artifacts (including `kotlin-stdlib`, `kotlin-gradle-plugin`, and `kotlin-gradle-plugins-bom`) from the configured plugin portal endpoint. This is dependency/repository resolution, not evidence that the Kotlin files pass or fail formatting.
- `unit_tests`: still in progress when inspected; its job log was not yet available. No test result is claimed.
- `format_branch` and `libbox_artifact_audit`: skipped because this was a `pull_request` event.

The repository version catalog currently declares Kotlin 2.5.0, while the failing `:buildSrc` resolution is transitive from Gradle's Kotlin DSL plugin (6.7.13) and requests Kotlin 2.4.21. Do not blindly change the app Kotlin version to address this: first confirm the exact repository-resolution behavior and the Gradle/Kotlin DSL compatibility matrix, then make the smallest buildSrc/plugin-repository correction. The manual `workflow_dispatch` remains necessary for the formatter write-back and AAR artifact audit.



### CI follow-up — run 51989797288 (2026-12-26)

This PR-triggered run completed for head `5ff6de02330b02f0c5822796d15e9c59a195c33d`:

- `actions_lock`: passed.
- `unit_tests`: passed. The JVM unit-test Gradle task completed successfully after the parser, redaction, REALITY validation-test, and TUIC fixture corrections. This is the first observed successful unit-test result for this feature head.
- `format_check`: failed. ktfmt reported 25 Kotlin files requiring formatting; the job log lists the affected files. This is a formatting failure, not a test failure.
- `format_branch`: skipped because the event was `pull_request`; the manual `workflow_dispatch` formatter write-back has not yet been run.
- `libbox_artifact_audit`: skipped because the event was `pull_request`; the pinned AAR has not yet been downloaded and verified by that job.

The earlier four unit-test failures are no longer present in this run. The current immediate CI action is to run the existing `on-pr` workflow manually with `feature/multiprotocol-proxy-engine` selected, allowing `format_branch` and `libbox_artifact_audit` to execute. After any formatter commit, fetch the new head SHA and inspect a fresh PR-triggered run. Do not claim formatting or AAR verification until those jobs pass. The PR remains Draft and must not be merged while the manual checks and production Android sing-box service integration remain incomplete.



### Documentation-head CI confirmation — run 51991060099 (2026-12-26)

The documentation-only commit `6e6af41e8d23cc948e324926f8dc2cfec42a32f1` triggered another PR check. Results are unchanged:

- `actions_lock`: passed.
- `unit_tests`: passed.
- `format_check`: failed at `Check formatting`.
- `format_branch`: skipped; no `workflow_dispatch` run is present for this head.
- `libbox_artifact_audit`: skipped; no AAR audit result is available.

A fresh source read confirms the production integration gate remains closed: `CoordinatorModule` still binds `ExternalVpnEngineController` to `NoOpExternalVpnEngineController`; `AndroidManifest.xml` contains no sing-box `VpnService` declaration or `android.net.VpnService` intent filter; and the existing manifest's `specialUse` foreground service is the AutoTunnel monitor, not a sing-box tunnel service. The app's target SDK is read from the version catalog and must be used when designing any new foreground-service declaration. Do not repurpose the AutoTunnel monitor as the VPN service.

No production adapter, libbox dependency, VPN service manifest entry, or Connect action is added by this audit. The next safe implementation step remains the manually dispatched formatting/AAR audit, followed by an explicit license/packaging decision and a dedicated Android `VpnService` adapter with awaited, idempotent TUN/core cleanup.



### WireGuard shutdown result propagation — 2026-12-26

A further handoff safety audit found that `TunnelCoordinator.stopActiveTunnelsInternal()` previously ignored the `Result<Unit>` returned by `TunnelProvider.stopActiveTunnels()`, emitted stopped events before confirming shutdown, and could clear persisted active-tunnel IDs even when backend shutdown failed. This made the shared-lock handoff unsafe to wire directly to that helper.

The coordinator now:
- returns the backend stop result from the internal stop-all operation and exposes it through `Exclusive.stopAll()`;
- emits stopped events and clears persisted active IDs only after successful backend shutdown;
- emits per-tunnel error events and retains active-ID persistence when shutdown fails;
- aborts replacement tunnel startup and active-tunnel restart when stop-all fails;
- rethrows coroutine cancellation rather than converting it into a normal failed result.

A focused arbiter regression test also verifies that sing-box startup is not invoked when WireGuard shutdown reports failure. The source and test were committed and read back from GitHub; they have not yet been validated by a new CI run. The manual formatter/AAR audit remains outstanding.

## Binary verification completed — CI run 52105504872 (2026-12-27)

The manual workflow was rerun on the formatted feature-branch head. The `libbox_artifact_audit` job completed successfully and its log confirms:

- The official `libbox.aar` for version `1.14.10` was downloaded.
- SHA-256 matched the release-published digest `f5cc11c29327651560d78cb1d70d46625d9da042c72099148e97b1215eca0fa7`.
- The archive contains native libraries for `arm64-v8a`, `armeabi-v7a`, `x86_64`, and `x86`.
- `classes.jar` was inspected with `javap -public`. The selected generated classes were found and their public API was printed in the successful job log.

Confirmed generated entry points include:

- `Libbox.setup(SetupOptions)`.
- `Libbox.newCommandServer(CommandServerHandler, PlatformInterface)`.
- `CommandServer.start()`.
- `CommandServer.startOrReloadService(String, OverrideOptions)`.
- `CommandServer.closeService()` and `CommandServer.close()`.
- `PlatformInterface.openTun(TunOptions)`.
- `PlatformInterface.autoDetectInterfaceControl(int)`.

The generated `PlatformInterface` is a Java interface with a larger abstract callback surface than only `openTun`. The full method list is present in the job log and must be implemented or truthfully disabled according to the verified contract. The `TunOptions` interface exposes MTU, IPv4/IPv6 addresses, routes, route exclusions, DNS mode/server addresses, package include/exclude lists, strict-route and HTTP proxy settings. The adapter must consume these values rather than inventing a separate TUN policy.

The full manual workflow run `52105504872` now has successful results for all five jobs: `actions_lock`, `format_check`, `format_branch`, `libbox_artifact_audit`, and `unit_tests`. The initial unit-test attempt was rate-limited by Maven Central (HTTP 429); rerunning that failed job completed successfully. This is infrastructure retry recovery, not a source-code fix.

This closes the earlier AAR checksum/archive/API-inspection gate. It does **not** mean the AAR is a Gradle dependency of Fireman or that the Android adapter compiles: no dependency has yet been added, no app build against libbox has been run, and no sing-box VPN service or TUN handoff has been implemented. The `NoOpExternalVpnEngineController` binding and Draft PR remain unchanged. Keep GPL-3.0 dependency/distribution review, Gradle resolution, service implementation, merged-manifest review, and device handoff tests as separate gates.

## Dependency resolution and full PlatformInterface signature confirmation — 2026-12-27

The dependency and API evidence has advanced since the earlier status notes above:

- The official libbox 1.14.10 AAR audit passed in manual workflow run [52105504872](https://github.com/Vali1370/Fireman-N-vpn/actions/runs/52105504872), including the published SHA-256, all four native ABI entries, and generated API inspection.
- After adding the pinned Gradle dependency, PR workflow run [52164381497](https://github.com/Vali1370/Fireman-N-vpn/actions/runs/52164381497) completed the :app:testFdroidDebugUnitTest task successfully. Its log shows :app:checkFdroidDebugAarMetadata, :app:compileFdroidDebugKotlin, :app:compileFdroidDebugJavaWithJavac, unit-test compilation, and BUILD SUCCESSFUL. This confirms dependency resolution and compilation of the existing app source against the dependency on the F-Droid debug test path. It does not confirm a release APK/AAB build or any Fireman code calling libbox APIs.
- The same PR run passed format_check and actions_lock. The AAR audit was skipped in that PR-triggered run because it is manual-only; the separate manual audit above remains the successful artifact evidence.

The exact PlatformInterface abstract method surface printed by javap -public in the successful AAR audit is:

- autoDetectInterfaceControl(int)
- cancelNotification(String, int)
- checkPlatformShell()
- clearDNSCache()
- closeDefaultInterfaceMonitor(InterfaceUpdateListener)
- closeNeighborMonitor(NeighborUpdateListener)
- createBridge(BridgeOptions)
- findConnectionOwner(int, String, int, String, int)
- getInterfaces()
- includeAllNetworks()
- localDNSTransport()
- lookupSFTPServer()
- lookupUser(String)
- openShellSession(PlatformUser, String, StringIterator, String, int, int)
- openTun(TunOptions)
- readSystemSSHHostKey()
- readWIFIState()
- registerMyInterface(String)
- sendNotification(Notification)
- startDefaultInterfaceMonitor(InterfaceUpdateListener)
- startNeighborMonitor(NeighborUpdateListener)
- tailscaleHostname()
- underAppStore()
- underNetworkExtension()
- usePlatformAutoDetectInterfaceControl()
- usePlatformBridge()
- usePlatformShell()

The exact generated Java signatures, including checked exceptions and return types, remain available in the successful job log. The implementation must not omit abstract callbacks or claim shell, bridge, Tailscale, or other optional capabilities that Fireman does not implement. The service adapter must also correctly implement interface enumeration, connection ownership, Wi-Fi state, DNS transport, and monitor lifecycle; returning fabricated network data is not acceptable.

### Current gate after dependency validation

- Pinned AAR checksum/ABI/API inspection: passed in the manual audit.
- Gradle resolution and existing app Kotlin/Java compilation with the dependency: passed on the F-Droid debug unit-test task.
- Existing JVM unit tests: passed.
- Formatting and action-lock checks: passed on the latest PR run.
- Direct Fireman calls to libbox APIs: not implemented.
- Dedicated Android sing-box VpnService: not implemented.
- Full PlatformInterface adapter and TUN ownership: not implemented.
- Production Koin binding: still NoOpExternalVpnEngineController.
- Release APK/AAB build and device-level connect/disconnect/handoff: not verified.

Do not replace the NoOp binding or expose a functional sing-box connect action until the dedicated service, full platform adapter, awaited cleanup, merged manifest review, and runtime tests are complete.


## Android adapter implementation preflight — 2026-12-28

The latest PR head was reviewed before beginning the Android service implementation.

### Production wiring and Android ownership findings

- `ExternalVpnEngineController` remains a shutdown-only bridge, and Koin still binds it to `NoOpExternalVpnEngineController`.
- The app manifest has no dedicated sing-box `android.net.VpnService` declaration or `BIND_VPN_SERVICE` intent filter.
- The existing `AutoTunnelService` is declared as a `specialUse` foreground monitor for network changes. It is not a VPN service and must not be repurposed.
- The application uses Koin startup in `WireGuardAutoTunnel`; a future service adapter must be registered without creating an eager service/application dependency cycle.
- `VpnEngineArbiter` and `SerializedVpnEngineLifecycle` define the intended lock order: singleton `VpnEngineLock`, then per-engine lifecycle mutex, then platform cleanup. Service callbacks must not recursively acquire either lock.
- `TunOptions` must be translated into Android's `VpnService.Builder` without dropping MTU, IPv4/IPv6 addresses, included/excluded routes, DNS mode/servers, package allow/deny lists, strict-route behavior, or HTTP proxy policy.
- A stop result is valid only after libbox core, monitors, TUN descriptor, and the owning Android service have completed teardown. A stop intent or a callback that only closes the descriptor is not enough to authorize WireGuard startup.

### Exact generated PlatformInterface signatures

The successful AAR audit job's `javap -public` output was re-read. The complete abstract surface for libbox 1.14.10 is:

| Method | Generated Java signature |
| --- | --- |
| `autoDetectInterfaceControl` | `void autoDetectInterfaceControl(int) throws Exception` |
| `cancelNotification` | `void cancelNotification(String, int) throws Exception` |
| `checkPlatformShell` | `void checkPlatformShell() throws Exception` |
| `clearDNSCache` | `void clearDNSCache()` |
| `closeDefaultInterfaceMonitor` | `void closeDefaultInterfaceMonitor(InterfaceUpdateListener) throws Exception` |
| `closeNeighborMonitor` | `void closeNeighborMonitor(NeighborUpdateListener) throws Exception` |
| `createBridge` | `BridgeSession createBridge(BridgeOptions) throws Exception` |
| `findConnectionOwner` | `ConnectionOwner findConnectionOwner(int, String, int, String, int) throws Exception` |
| `getInterfaces` | `NetworkInterfaceIterator getInterfaces() throws Exception` |
| `includeAllNetworks` | `boolean includeAllNetworks()` |
| `localDNSTransport` | `LocalDNSTransport localDNSTransport()` |
| `lookupSFTPServer` | `String lookupSFTPServer() throws Exception` |
| `lookupUser` | `PlatformUser lookupUser(String) throws Exception` |
| `openShellSession` | `ShellSession openShellSession(PlatformUser, String, StringIterator, String, int, int) throws Exception` |
| `openTun` | `int openTun(TunOptions) throws Exception` |
| `readSystemSSHHostKey` | `String readSystemSSHHostKey() throws Exception` |
| `readWIFIState` | `WIFIState readWIFIState()` |
| `registerMyInterface` | `void registerMyInterface(String)` |
| `sendNotification` | `void sendNotification(Notification) throws Exception` |
| `startDefaultInterfaceMonitor` | `void startDefaultInterfaceMonitor(InterfaceUpdateListener) throws Exception` |
| `startNeighborMonitor` | `void startNeighborMonitor(NeighborUpdateListener) throws Exception` |
| `tailscaleHostname` | `String tailscaleHostname()` |
| `underAppStore` | `boolean underAppStore()` |
| `underNetworkExtension` | `boolean underNetworkExtension()` |
| `usePlatformAutoDetectInterfaceControl` | `boolean usePlatformAutoDetectInterfaceControl()` |
| `usePlatformBridge` | `boolean usePlatformBridge()` |
| `usePlatformShell` | `boolean usePlatformShell()` |

The adapter must implement every abstract method. Optional shell, bridge, SFTP, and Tailscale capabilities must be explicitly reported as unsupported unless a real implementation is provided. Interface enumeration, connection-owner lookup, Wi-Fi state, DNS transport, and monitor callbacks must use real Android/platform state; fabricated placeholder network data is prohibited.

### Implementation sequencing

1. Add a dedicated Android VPN service and its manifest declaration only after the complete adapter and foreground-service behavior are defined.
2. Implement and compile the full `PlatformInterface` adapter against the pinned 1.14.10 generated API.
3. Build a TUN policy translator with explicit handling for every `TunOptions` field and tests for package and route rules.
4. Own libbox setup, command-server and core lifecycle inside the dedicated service; expose readiness only after the core and TUN are active.
5. Make teardown idempotent and await monitor shutdown, command-server closure, core shutdown, descriptor closure, and service termination before reporting success.
6. Wire the production Koin controller and both directions of the shared arbiter only after those lifecycle guarantees exist.
7. Run merged-manifest review, all flavor/ABI build checks, and device tests for connect, disconnect, revoke, process death, failed startup, and both engine handoff directions.

No production Android service, platform adapter, manifest entry, or Koin replacement is introduced by this preflight. The latest PR run 52166184804 passed `unit_tests`, `format_check`, and `actions_lock`; manual-only AAR audit remains separately confirmed by run 52105504872. The PR remains Draft and unmerged.

## Generated default-network and interface model signatures — AAR audit 2027-01-01

The PR workflow's successful official AAR audit downloaded the pinned 1.14.10 artifact, verified its release SHA-256 and all four native ABI entries, then ran `javap -public` on the generated network classes. The exact Java contracts are:

- `InterfaceUpdateListener.updateDefaultInterface(String interfaceName, int interfaceIndex, boolean isExpensive, boolean isConstrained)`.
- `InterfaceUpdateListener.updateNetworkPath(String networkPath)`.
- `NetworkInterface()` has a public no-argument constructor. Its mutable fields are exposed through getters/setters for `index`, `MTU`, `name`, `addresses`, `flags`, `type`, `DNSServer`, `gateway`, and `metered`.
- `NetworkInterfaceIterator` exposes only `hasNext()` and `next()`; there is no reset/rewind method.
- `Libbox` publishes interface-type constants for cellular, Ethernet, other, and Wi-Fi.

This closes the generated-signature discovery gap for the default-network listener and interface model. It does **not** by itself define Android-to-libbox semantic mapping. In particular:

1. Do not invent an interface index when `NetworkInterface.getByName` cannot resolve the OS interface; omit that entry or report a mapping failure.
2. Keep VPN transport distinguishable from physical uplinks. Do not select a VPN interface as the physical default merely because it appears in `ConnectivityManager.allNetworks`.
3. Map addresses, DNS servers, default gateways, metered state, interface flags, and interface type only from observed Android values. Preserve the libbox model's required index and avoid fabricated defaults.
4. `isExpensive` and `isConstrained` are separate listener arguments. Android's metered capability alone does not establish both semantics. The adapter must use a documented mapping supported by the pinned Android client behavior or leave the callback integration unconnected until the semantics are verified.
5. The meaning and lifecycle of `updateNetworkPath` must be confirmed from the pinned 1.14.10 Android implementation before emitting values.

The existing Fireman snapshot provider currently captures interface identity, optional index, transport, metered state, MTU, addresses, DNS servers, and routes. It does not yet capture all libbox interface fields (notably DNS search domains, gateways, and OS flags), and is not yet a `getInterfaces()` implementation. The default-network monitor remains an independently owned primitive; it is not connected to libbox callbacks. Do not claim either PlatformInterface method is implemented until the mapping and listener lifecycle are covered by tests and owned by the eventual VPN service.

