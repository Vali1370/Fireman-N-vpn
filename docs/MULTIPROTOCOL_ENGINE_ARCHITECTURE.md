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
