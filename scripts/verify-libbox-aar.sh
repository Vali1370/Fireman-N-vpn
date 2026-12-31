#!/usr/bin/env bash
set -euo pipefail

readonly LIBBOX_VERSION="1.14.10"
readonly LIBBOX_SHA256="f5cc11c29327651560d78cb1d70d46625d9da042c72099148e97b1215eca0fa7"
readonly LIBBOX_URL="https://github.com/singbox-libbox/libbox-android/releases/download/${LIBBOX_VERSION}/libbox.aar"

for command in curl sha256sum unzip grep jar javap; do
    command -v "$command" >/dev/null 2>&1 || {
        echo "Missing required command: $command" >&2
        exit 1
    }
done

tmp_dir="$(mktemp -d)"
trap 'rm -rf "$tmp_dir"' EXIT
aar_path="$tmp_dir/libbox.aar"
entries_path="$tmp_dir/aar-entries.txt"
classes_jar="$tmp_dir/classes.jar"
classes_path="$tmp_dir/classes.txt"

echo "Downloading official libbox ${LIBBOX_VERSION} AAR..."
curl --fail --location --retry 3 --retry-delay 2 "$LIBBOX_URL" --output "$aar_path"

echo "Verifying SHA-256..."
echo "${LIBBOX_SHA256}  ${aar_path}" | sha256sum --check

echo "Checking native libraries..."
unzip -Z1 "$aar_path" > "$entries_path"
for abi in arm64-v8a armeabi-v7a x86_64 x86; do
    if ! grep -Fxq "jni/${abi}/libbox.so" "$entries_path"; then
        echo "Missing native library for ABI: ${abi}" >&2
        exit 1
    fi
done

echo "Inspecting generated Java API in classes.jar..."
if ! grep -Fxq "classes.jar" "$entries_path"; then
    echo "AAR does not contain classes.jar" >&2
    exit 1
fi
unzip -p "$aar_path" classes.jar > "$classes_jar"
jar tf "$classes_jar" > "$classes_path"

api_classes="$(grep -E '/(Libbox|PlatformInterface|CommandServer|CommandServerHandler|SetupOptions|OverrideOptions|TunOptions|RoutePrefix|RoutePrefixIterator|StringIterator|StringBox|BridgeOptions|BridgeSession|ConnectionOwner|InterfaceUpdateListener|NeighborUpdateListener|LocalDNSTransport|NetworkInterface|NetworkInterfaceIterator|Notification|PlatformUser|ShellSession|WIFIState)\.class
if [[ -z "$api_classes" ]]; then
    echo "Could not find expected libbox API classes in classes.jar" >&2
    exit 1
fi

while IFS= read -r entry; do
    class_name="${entry%.class}"
    class_name="${class_name//\//.}"
    echo
    echo "===== $class_name (public API) ====="
    javap -classpath "$classes_jar" -public "$class_name"
done <<< "$api_classes"

echo
echo "Official libbox ${LIBBOX_VERSION} AAR checksum, four ABI entries, and core, platform-interface, and TUN API classes verified/inspected."
 "$classes_path" || true)"
if [[ -z "$api_classes" ]]; then
    echo "Could not find expected libbox API classes in classes.jar" >&2
    exit 1
fi

while IFS= read -r entry; do
    class_name="${entry%.class}"
    class_name="${class_name//\//.}"
    echo
    echo "===== $class_name (public API) ====="
    javap -classpath "$classes_jar" -public "$class_name"
done <<< "$api_classes"

echo
echo "Official libbox ${LIBBOX_VERSION} AAR checksum, four ABI entries, and core plus TUN iterator API classes verified/inspected."
