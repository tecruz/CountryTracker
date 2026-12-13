#!/usr/bin/env bash
# Install a debug-signed universal APK set built from the unsigned release AAB
# and run the black-box release smoke test against the connected emulator.
#
# The emulator runner executes a single-line script through `sh -c`, so the
# multi-step setup lives here instead of in the workflow YAML.
set -euo pipefail

: "${BUNDLETOOL_JAR:?BUNDLETOOL_JAR must point to the bundletool jar}"
: "${RUNNER_TEMP:?RUNNER_TEMP must be set}"

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$REPO_ROOT"

BUNDLE=app/build/outputs/bundle/release/app-release.aab
SMOKE_APKS="$RUNNER_TEMP/countrytracker-smoke.apks"
DEBUG_KEYSTORE="$HOME/.android/debug.keystore"

# bundletool signs the disposable smoke APKs with the standard debug keystore.
# Create it if this clean runner does not have one yet.
if [ ! -f "$DEBUG_KEYSTORE" ]; then
  mkdir -p "$(dirname "$DEBUG_KEYSTORE")"
  keytool -genkeypair \
    -keystore "$DEBUG_KEYSTORE" \
    -storepass android -keypass android \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Android Debug,O=Android,C=US"
fi

java -jar "$BUNDLETOOL_JAR" build-apks \
  --bundle="$BUNDLE" \
  --output="$SMOKE_APKS" \
  --mode=universal \
  --overwrite

java -jar "$BUNDLETOOL_JAR" install-apks --apks="$SMOKE_APKS"

python3 scripts/ci/release-smoke.py
