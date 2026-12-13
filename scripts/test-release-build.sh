#!/usr/bin/env bash
#
# Release-configuration integration smoke tests.
#
# Exercises optional upload-key signing, unsigned fallback and version
# overrides against disposable, runtime-generated credentials. Never commit
# test keys or passwords; everything lives in a temporary directory that is
# removed on exit.
#
# Usage: bash scripts/test-release-build.sh

set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

# Do not inherit release credentials or versions from the caller. Gradle also
# maps ORG_GRADLE_PROJECT_* environment variables to project properties, so
# those must be cleared as well or they could override the disposable values.
unset RELEASE_STORE_FILE RELEASE_STORE_PASSWORD RELEASE_KEY_ALIAS RELEASE_KEY_PASSWORD VERSION_CODE VERSION_NAME
unset ORG_GRADLE_PROJECT_RELEASE_STORE_FILE ORG_GRADLE_PROJECT_RELEASE_STORE_PASSWORD \
    ORG_GRADLE_PROJECT_RELEASE_KEY_ALIAS ORG_GRADLE_PROJECT_RELEASE_KEY_PASSWORD \
    ORG_GRADLE_PROJECT_VERSION_CODE ORG_GRADLE_PROJECT_VERSION_NAME

TMP="$(mktemp -d "${TMPDIR:-/tmp}/country-tracker-release-test.XXXXXX")"
TMP_GRADLE_HOME="$TMP/gradle-home"
KEYSTORE="$TMP/upload.jks"
ALIAS="release-test-upload"

cleanup() {
    rm -rf "$TMP"
}
trap cleanup EXIT

# Isolate from user Gradle properties (which could contain real signing
# credentials) while reusing the dependency and wrapper caches.
mkdir -p "$TMP_GRADLE_HOME"
if [ -d "$HOME/.gradle/caches" ]; then
    ln -s "$HOME/.gradle/caches" "$TMP_GRADLE_HOME/caches"
fi
if [ -d "$HOME/.gradle/wrapper" ]; then
    ln -s "$HOME/.gradle/wrapper" "$TMP_GRADLE_HOME/wrapper"
fi

GRADLE_ARGS=(--gradle-user-home "$TMP_GRADLE_HOME" --console=plain --no-configuration-cache)

SDK_ROOT="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK_ROOT" ] && [ -f local.properties ]; then
    SDK_ROOT="$(sed -n 's/^sdk\.dir=//p' local.properties | head -n 1)"
fi
APKANALYZER="$SDK_ROOT/cmdline-tools/latest/bin/apkanalyzer"
if [ ! -x "$APKANALYZER" ]; then
    echo "apkanalyzer not found at $APKANALYZER; set ANDROID_HOME." >&2
    exit 1
fi

BUNDLE="app/build/outputs/bundle/release/app-release.aab"

log() {
    printf '\n== %s\n' "$*"
}

fail() {
    printf 'FAIL: %s\n' "$*" >&2
    exit 1
}

run_gradle() {
    if ! "$ROOT/gradlew" "${GRADLE_ARGS[@]}" "$@" >"$TMP/gradle.log" 2>&1; then
        cat "$TMP/gradle.log" >&2
        fail "Gradle command failed: $*"
    fi
}

clear_release_outputs() {
    rm -rf app/build/outputs/bundle/release app/build/outputs/apk/release
}

generate_test_keystore() {
    STORE_PASS="$(head -c 48 /dev/urandom | base64 | tr -dc 'A-Za-z0-9' | head -c 24)"
    KEY_PASS="$(head -c 48 /dev/urandom | base64 | tr -dc 'A-Za-z0-9' | head -c 24)"
    keytool -genkeypair \
        -keystore "$KEYSTORE" \
        -storetype JKS \
        -alias "$ALIAS" \
        -keyalg RSA \
        -keysize 2048 \
        -validity 10000 \
        -storepass "$STORE_PASS" \
        -keypass "$KEY_PASS" \
        -dname "CN=Country Tracker Release Test, OU=Tests, O=Country Tracker, C=PT" \
        >/dev/null 2>&1
}

keystore_fingerprint() {
    keytool -list -v \
        -keystore "$KEYSTORE" \
        -storetype JKS \
        -storepass "$STORE_PASS" \
        -alias "$ALIAS" 2>/dev/null |
        awk -F': ' '/SHA256:/{print $2; exit}' |
        tr -d '[:space:]:' |
        tr '[:upper:]' '[:lower:]'
}

aab_fingerprint() {
    keytool -printcert -jarfile "$BUNDLE" 2>/dev/null |
        awk -F': ' '/SHA256:/{print $2; exit}' |
        tr -d '[:space:]:' |
        tr '[:upper:]' '[:lower:]'
}

assert_aab_exists() {
    [ -s "$BUNDLE" ] || fail "expected AAB at $BUNDLE"
}

assert_aab_unsigned() {
    local output status
    set +e
    output="$(jarsigner -verify -strict "$BUNDLE" 2>&1)"
    status=$?
    set -e
    if grep -q "jar verified" <<< "$output"; then
        fail "expected an unsigned AAB"
    fi
    if ! grep -q "jar is unsigned" <<< "$output"; then
        printf '%s\n' "$output" >&2
        fail "could not confirm that the AAB is unsigned (jarsigner exit $status)"
    fi
}

assert_aab_signed_by_test_key() {
    local output status expected actual
    set +e
    output="$(jarsigner -verify -strict -keystore "$KEYSTORE" -storetype JKS -storepass "$STORE_PASS" "$BUNDLE" 2>&1)"
    status=$?
    set -e
    if [ "$status" -ne 0 ] || ! grep -q "jar verified" <<< "$output"; then
        printf '%s\n' "$output" >&2
        fail "expected a signed AAB (jarsigner exit $status)"
    fi
    expected="$(keystore_fingerprint)"
    actual="$(aab_fingerprint)"
    if [ -z "$expected" ] || [ "$expected" != "$actual" ]; then
        fail "AAB signer does not match the disposable certificate"
    fi
}

release_apk() {
    find app/build/outputs/apk/release -maxdepth 1 -name '*.apk' -print -quit
}

assert_version() {
    local expected_code="$1" expected_name="$2"
    local apk code name
    apk="$(release_apk)"
    [ -n "$apk" ] || fail "no release APK found"
    code="$("$APKANALYZER" manifest version-code "$apk" | tr -d '[:space:]')"
    name="$("$APKANALYZER" manifest version-name "$apk" | tr -d '[:space:]')"
    if [ "$code" != "$expected_code" ] || [ "$name" != "$expected_name" ]; then
        fail "expected version $expected_code/$expected_name but found $code/$name"
    fi
}

expect_version_failure() {
    local description="$1"
    shift
    if "$ROOT/gradlew" "${GRADLE_ARGS[@]}" :app:help "$@" >"$TMP/gradle.log" 2>&1; then
        fail "expected Gradle to reject $description"
    fi
    if ! grep -qE "VERSION_CODE must|VERSION_NAME must" "$TMP/gradle.log"; then
        cat "$TMP/gradle.log" >&2
        fail "expected a version validation error for $description"
    fi
}

expect_build_failure() {
    local description="$1" expected_diagnostic="$2"
    shift 2
    if "$@" >"$TMP/gradle.log" 2>&1; then
        fail "expected the build to fail for $description"
    fi
    if ! grep -qiE "$expected_diagnostic" "$TMP/gradle.log"; then
        cat "$TMP/gradle.log" >&2
        fail "expected a signing-related error for $description"
    fi
}

generate_test_keystore

log "Default version and legacy release APK"
clear_release_outputs
run_gradle :app:assembleRelease
assert_version 1 1.0

log "Version overrides through Gradle properties"
clear_release_outputs
run_gradle :app:assembleRelease -PVERSION_CODE=2 -PVERSION_NAME=1.0.1
assert_version 2 1.0.1

log "Version overrides through environment variables"
clear_release_outputs
VERSION_CODE=3 VERSION_NAME=1.1.0 run_gradle :app:assembleRelease
assert_version 3 1.1.0

log "Gradle property precedence over environment variable"
clear_release_outputs
VERSION_CODE=4 VERSION_NAME=4.0.0 run_gradle :app:assembleRelease -PVERSION_CODE=5 -PVERSION_NAME=5.0.0
assert_version 5 5.0.0

log "Invalid versions are rejected"
expect_version_failure "version code 0" -PVERSION_CODE=0
expect_version_failure "negative version code" -PVERSION_CODE=-1
expect_version_failure "nonnumeric version code" -PVERSION_CODE=abc
expect_version_failure "excessive version code" -PVERSION_CODE=2100000001
expect_version_failure "blank version name" -PVERSION_NAME=

log "Unsigned fallback bundle"
clear_release_outputs
run_gradle :app:bundleRelease
assert_aab_exists
assert_aab_unsigned

log "Partial signing configuration falls back to unsigned"
clear_release_outputs
RELEASE_STORE_FILE="$KEYSTORE" run_gradle :app:bundleRelease
assert_aab_exists
assert_aab_unsigned
grep -q "partially configured" "$TMP/gradle.log" ||
    fail "expected a partial-signing warning"

log "Signing through environment variables"
clear_release_outputs
RELEASE_STORE_FILE="$KEYSTORE" \
    RELEASE_STORE_PASSWORD="$STORE_PASS" \
    RELEASE_KEY_ALIAS="$ALIAS" \
    RELEASE_KEY_PASSWORD="$KEY_PASS" \
    run_gradle :app:bundleRelease
assert_aab_exists
assert_aab_signed_by_test_key

log "Signing through isolated Gradle user properties"
clear_release_outputs
cat >"$TMP_GRADLE_HOME/gradle.properties" <<EOF
RELEASE_STORE_FILE=$KEYSTORE
RELEASE_STORE_PASSWORD=$STORE_PASS
RELEASE_KEY_ALIAS=$ALIAS
RELEASE_KEY_PASSWORD=$KEY_PASS
EOF
run_gradle :app:bundleRelease
assert_aab_exists
assert_aab_signed_by_test_key
rm -f "$TMP_GRADLE_HOME/gradle.properties"

log "Incorrect signing credentials fail the build"
clear_release_outputs
expect_build_failure "an incorrect store password" \
    "Keystore was tampered with, or password was incorrect|Cannot recover key|Failed to read key" \
    env RELEASE_STORE_FILE="$KEYSTORE" \
    RELEASE_STORE_PASSWORD="wrong-$STORE_PASS" \
    RELEASE_KEY_ALIAS="$ALIAS" \
    RELEASE_KEY_PASSWORD="$KEY_PASS" \
    "$ROOT/gradlew" "${GRADLE_ARGS[@]}" :app:bundleRelease

log "Missing keystore fails the build"
clear_release_outputs
expect_build_failure "a missing keystore" \
    "Keystore file .* not found|not found for signing config|No such file" \
    env RELEASE_STORE_FILE="$TMP/does-not-exist.jks" \
    RELEASE_STORE_PASSWORD="$STORE_PASS" \
    RELEASE_KEY_ALIAS="$ALIAS" \
    RELEASE_KEY_PASSWORD="$KEY_PASS" \
    "$ROOT/gradlew" "${GRADLE_ARGS[@]}" :app:bundleRelease

log "All release-build smoke tests passed"
