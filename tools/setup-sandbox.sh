#!/usr/bin/env bash
# Installs the Android SDK for command-line builds (Claude sandbox or any Linux box)
# and points local.properties at it. Safe to run repeatedly.
set -euo pipefail

SDK_DIR="${ANDROID_HOME:-/opt/android-sdk}"
CMDLINE_TOOLS_ZIP="commandlinetools-linux-17093898_latest.zip"
REPO_DIR="$(cd "$(dirname "$0")/.." && pwd)"

if [ ! -x "$SDK_DIR/cmdline-tools/latest/bin/sdkmanager" ]; then
    tmp="$(mktemp -d)"
    curl -sSfL -o "$tmp/clt.zip" "https://dl.google.com/android/repository/$CMDLINE_TOOLS_ZIP"
    unzip -q "$tmp/clt.zip" -d "$tmp"
    mkdir -p "$SDK_DIR/cmdline-tools"
    mv "$tmp/cmdline-tools" "$SDK_DIR/cmdline-tools/latest"
    rm -rf "$tmp"
fi

SDKMANAGER="$SDK_DIR/cmdline-tools/latest/bin/sdkmanager"
yes | "$SDKMANAGER" --sdk_root="$SDK_DIR" --licenses > /dev/null 2>&1 || true
"$SDKMANAGER" --sdk_root="$SDK_DIR" "platforms;android-37.2" "build-tools;36.0.0" "platform-tools" > /dev/null 2>&1

# Keep an existing local.properties (it may hold the Maps key); only add sdk.dir if missing.
props="$REPO_DIR/local.properties"
touch "$props"
grep -q '^sdk.dir=' "$props" || echo "sdk.dir=$SDK_DIR" >> "$props"
grep -q '^MAPS_API_KEY=' "$props" || echo "MAPS_API_KEY=" >> "$props"

# Sandbox only (user-level Gradle files, not the repo): Maven Central throttles the sandbox
# with HTTP 429, so Google's official mirror of it is tried first; Maven Central stays as
# fallback for artifacts the mirror does not have yet. Android Studio builds never see this.
MIRROR="https://maven-central.storage-download.googleapis.com/maven2/"
mkdir -p "$HOME/.gradle/init.d"
cat > "$HOME/.gradle/init.d/maven-central-mirror.gradle" <<EOF
// Written by tools/setup-sandbox.sh of ShotPin.
beforeSettings { settings ->
    settings.pluginManagement.repositories { maven { url = "$MIRROR" } }
    settings.dependencyResolutionManagement.repositories { maven { url = "$MIRROR" } }
}
EOF
gradle_props="$HOME/.gradle/gradle.properties"
touch "$gradle_props"
grep -q '^robolectricRepoUrl=' "$gradle_props" || echo "robolectricRepoUrl=$MIRROR" >> "$gradle_props"

echo "Android SDK ready in $SDK_DIR"
