# Release runbook

Operational guide for producing, testing and publishing Country Tracker through
Google Play. Production signing, Play Console configuration, testing and
publication are owner-controlled activities; this document prepares the
repository and records the process.

## 1. Release prerequisites

Current release identity:

```text
Application name: Country Tracker
Application ID: com.tecruz.countrytracker
Minimum SDK: 24
Compile SDK: 37.1
Target SDK: 37
Release optimization: R8
```

Owner checklist (unchecked until verified in the real Play Console account):

- [ ] Developer account ownership and permissions are confirmed.
- [ ] The application identifier `com.tecruz.countrytracker` is available in Play Console.
- [ ] Account verification and production access are complete.
- [ ] Testing requirements applicable to the account type and creation date are confirmed.
- [ ] Dependencies #134 and #140 are complete.

## 2. Play App Signing and key management

Two different keys are involved:

- **App signing key** — managed through Play App Signing and used by Google to
  sign applications delivered to users.
- **Upload key** — controlled by the developer and used to sign uploaded AABs.

Create an upload key interactively (let `keytool` prompt for passwords):

```bash
keytool -genkeypair \
  -keystore "$HOME/.android/countrytracker-upload.jks" \
  -storetype JKS \
  -alias countrytracker-upload \
  -keyalg RSA \
  -keysize 2048 \
  -validity 10000
```

Export the public upload certificate:

```bash
keytool -exportcert -rfc \
  -keystore "$HOME/.android/countrytracker-upload.jks" \
  -alias countrytracker-upload \
  -file "$HOME/.android/countrytracker-upload.pem"
```

Then:

- Enroll in Play App Signing and register the upload certificate.
- Record the certificate SHA-256 fingerprint with the release evidence.
- Store passwords in a password manager, never in the repository.
- Keep encrypted keystore backups separately from the credentials.
- Record who owns access and verify that a backup can actually be restored.
- Configure the GitHub `release` environment secrets (see below).
- Treat Base64 as transport encoding, not encryption.

Before configuring any signing secrets, protect the GitHub `release`
environment:

- Restrict deployment branches and tags to the default branch and protected
  `v*` release tags (an owner setting; verify it in GitHub rather than assuming
  it is configured).
- Enable required reviewers where the repository plan supports them.
- Keep the signing secrets scoped to the `release` environment rather than
  repository-wide.

Without those restrictions, an untrusted branch or tag could execute modified
build code with production signing secrets.

> **Release ref trust:** GitHub runs the release workflow from the dispatched or
> tagged ref, not from the default branch. An older ref that predates the gated
> `release.yml` would run the ungated workflow and bypass the preflight. Only
> dispatch or tag default-branch commits that contain the current gate, and
> require the `release` environment reviewer to verify this before approving
> access.

Required GitHub environment secrets:

| Secret | Contents |
|---|---|
| `RELEASE_KEYSTORE_BASE64` | Base64-encoded upload keystore |
| `RELEASE_STORE_PASSWORD` | Keystore password |
| `RELEASE_KEY_ALIAS` | Upload-key alias |
| `RELEASE_KEY_PASSWORD` | Key password |

The workflow generates `RELEASE_STORE_FILE` at runtime; it is not a secret.

## 3. Recovery procedure

For a lost or compromised upload key:

1. Suspend release builds and restrict access.
2. Restore the encrypted backup if appropriate.
3. Otherwise generate a replacement upload key.
4. Export its public certificate.
5. Request an upload-key reset through Play Console.
6. Wait for confirmation that the replacement is registered.
7. Replace GitHub secrets and stored credentials.
8. Validate a signed internal-testing release.
9. Record the new certificate fingerprint and recovery evidence.

This procedure covers the upload key only. The Play app signing key is managed
separately by Play App Signing and is not recovered by regenerating an upload key.

## 4. Versioning and build instructions

`versionCode` and `versionName` are configurable in `app/build.gradle.kts`:

| Setting | Default | Validation |
|---|---|---|
| `VERSION_CODE` | `1` | Integer between 1 and 2,100,000,000 |
| `VERSION_NAME` | `1.0` | Nonblank version string |

Resolution precedence: Gradle property, then environment variable, then the
default. Invalid explicit values are rejected with a Gradle error.

Versioning policy:

- `versionCode` is the authoritative update identifier.
- Every uploaded bundle needs a code higher than any previously uploaded code
  across all Play tracks.
- Never reuse an uploaded version code.
- Promote the same tested artifact between tracks instead of rebuilding it.
- Use readable release names such as `1.0.0`, `1.0.1`, `1.1.0`.
- A rollback build also requires a higher code.

Local unsigned builds (no credentials required):

```bash
./gradlew assembleRelease
./gradlew bundleRelease
```

Local signed build. Enter passwords without echoing them so they never reach
shell history, or inject them from a secret manager:

```bash
(
  set +x
  set -euo pipefail

  IFS= read -rsp 'Keystore password: ' RELEASE_STORE_PASSWORD
  printf '\n'
  IFS= read -rsp 'Key password: ' RELEASE_KEY_PASSWORD
  printf '\n'

  export RELEASE_STORE_FILE="$HOME/.android/countrytracker-upload.jks"
  export RELEASE_KEY_ALIAS=countrytracker-upload
  export RELEASE_STORE_PASSWORD RELEASE_KEY_PASSWORD

  ./gradlew :app:bundleRelease --no-daemon --no-configuration-cache

  aab=app/build/outputs/bundle/release/app-release.aab
  test -s "$aab"

  status=0
  output="$(jarsigner -verify -strict \
    -keystore "$RELEASE_STORE_FILE" \
    -storepass:env RELEASE_STORE_PASSWORD \
    "$aab" 2>&1)" || status=$?

  printf '%s\n' "$output"
  if [ "$status" -ne 0 ] ||
    ! grep -q 'jar verified' <<< "$output" ||
    grep -q 'jar is unsigned' <<< "$output"; then
    echo 'AAB signature verification failed.' >&2
    exit 1
  fi
)
```

> A successful Gradle build alone does not establish that the AAB is signed. Require successful strict verification and `jar verified`. If verification reports `jar is unsigned`, do not upload the bundle.
>
> Signing requires all four settings to be present and nonblank. With no nonblank signing settings, Gradle builds an unsigned bundle without a partial-configuration warning. With only some settings supplied, Gradle warns: `Release signing is partially configured, so the release build will be unsigned.` Check that all four variables are exported and that higher-precedence Gradle properties are not overriding them.

> For scripted runs, have your secret manager inject the four signing settings as environment variables exported to Gradle. Never put passwords directly in command lines or shell history.

Signing inputs may also be placed in the user's
`~/.gradle/gradle.properties` (never in the repository's `gradle.properties`).

Version overrides:

```bash
./gradlew bundleRelease -PVERSION_CODE=2 -PVERSION_NAME=1.0.1
VERSION_CODE=3 VERSION_NAME=1.1.0 ./gradlew bundleRelease
```

> **CI prerequisite for workflow signing:** Wait for successful push CI on the default branch for the exact commit being released. The commit must remain reachable from that branch. The release workflow checks the latest matching `ci.yml` run and its current attempt before entering the protected `release` environment.
>
> Build & Unit Tests, Android Lint, Detekt Analysis, Code Formatting, both Instrumented Tests entries (API 24 and API 37.0), and Release Validation must all succeed. Documentation Versions may be skipped because it runs only on non-Dependabot pull requests.
>
> A successful pull-request run does not qualify. A rebase merge can produce a different commit SHA, so wait for the post-merge push run. CI cancels superseded runs on the same ref. Missing, cancelled, incomplete or unsuccessful evidence blocks signing, even if a later commit passed CI.
>
> If necessary, rerun all CI jobs for the exact push commit where available, wait for success, then retry the release for that commit. If qualifying evidence cannot be obtained, select a fully validated release commit. The signing job checks out the verified SHA, so moving a branch or tag cannot change the code selected by preflight.
>
> The workflow produces signed artifacts; publication remains owner-controlled.

The signed release workflow (`.github/workflows/release.yml`,
`Build Signed Release AAB`) supports manual dispatch with `version_code` and
`version_name` inputs, and release tags in the form:

```text
v1.0.0+1
v1.0.1+2
v1.1.0+3
```

The portion after `v` and before `+` is the version name; the numeric suffix is
the version code. Malformed tags are rejected before signing secrets are used.

Artifact location and verification:

```text
app/build/outputs/bundle/release/app-release.aab
app/build/outputs/bundle/release/app-release.aab.sha256
```

The workflow verifies the AAB signature against the upload certificate and
publishes only the verified bundle and checksum as a versioned artifact. Verify
the checksum after downloading:

```bash
sha256sum app/build/outputs/bundle/release/app-release.aab
cat app/build/outputs/bundle/release/app-release.aab.sha256
```

Both digests must match. Workflow artifacts are retained for 30 days; download
and archive the AAB, checksum and mapping with the release evidence before they
expire.

R8 mapping output:

```text
app/build/outputs/mapping/release/mapping.txt
```

The AAB also carries an R8 mapping under
`BUNDLE-METADATA/com.android.tools.build.obfuscation/proguard.map`, but that internal copy is not
a substitute for the release mapping artifact. The workflow uploads
`app/build/outputs/mapping/release/mapping.txt` as
`country-tracker-<versionName>-<versionCode>-mapping` alongside the
`country-tracker-<versionName>-<versionCode>` AAB artifact, so download the
mapping from the same workflow run as the AAB it matches. Retain the mapping
securely beyond the 30-day artifact retention for every release, upload it to
Play Console for deobfuscation where supported, and verify deobfuscation support
before rollout.

## 5. Target SDK and compatibility review

Official references:

- [Google Play target API requirements](https://support.google.com/googleplay/android-developer/answer/11926878)
- [Android behavior changes](https://developer.android.com/about/versions)
- [16 KB memory page size compatibility](https://developer.android.com/guide/practices/page-sizes)
- [Play App Signing](https://developer.android.com/studio/publish/app-signing)

Historical finding: on November 7, 2026 the policy required API 36 or higher for
the specified new phone/tablet apps and updates. The repository currently targets
API 37. Reconfirm the current requirement at submission time; do not raise
`targetSdk` without a separate, verified change.

Inspect the AAB for native libraries:

```bash
unzip -Z1 app/build/outputs/bundle/release/app-release.aab \
  | grep -E '\.so$'
```

If native libraries are present, including transitive ones: inventory the ABIs
and dependencies, verify ELF segment and generated APK ZIP alignment
requirements, test on a compatible 16 KB page-size environment, and record Play
Console compatibility results. If none are present, record that inspection
result rather than assuming it from the Kotlin source.

## 6. Release-candidate test matrix

Test APKs generated from the actual signed AAB with `bundletool`, then repeat the
critical paths through Play internal testing.

| Area | Verification |
|---|---|
| Installation | Fresh installation of generated APKs |
| Launch | Cold start, splash screen, Koin initialization, Room population |
| R8 | Release-only crashes, missing classes, navigation and serialization |
| Country list | Search, filtering, statistics and visit indicators |
| Country details | Visit date, notes, ratings and removal confirmation |
| Map | Static rendering and visited-country highlighting |
| Persistence | Restart, process recreation and saved information |
| Upgrade | Install a higher version over an earlier compatible build without clearing data |
| Data preservation | Verify visit dates, notes, ratings and statistics after upgrade |
| Adaptive layouts | Phone, tablet, rotation and foldable layouts |
| Compatibility | Minimum supported API, API 37 and applicable current Android versions |
| Accessibility | TalkBack, font scaling and touch targets |

Locally generated APKs used in upgrade tests must share a signing identity.
Play-distributed upgrade testing must use Play-signed builds.

## 7. Store listing and disclosures

Drafts:

- [`docs/store-listing/en-US.md`](store-listing/en-US.md)
- [`docs/store-listing/pt-PT.md`](store-listing/pt-PT.md)

Owner items:

- [ ] Final app name and branding.
- [ ] Play Store icon.
- [ ] Feature graphic.
- [x] Real phone screenshots (owner-reported complete 2026-12-19; not stored in this repository and not verified here).
- [x] Real tablet screenshots (owner-reported complete 2026-12-19; not stored in this repository and not verified here).
- [ ] Category (proposed: **Travel & Local**).
- [ ] Support email and website.
- [x] Privacy policy and Data safety declarations (Data safety submission owner-reported complete 2026-12-19; Console copy unverified here. See [`play-data-safety.md`](play-data-safety.md)).
- [ ] Content rating, target audience, ads and app-access declarations.
- [ ] Countries and regions.
- [ ] Pricing and availability.

Play listing screenshots are separate from the Roborazzi regression goldens in
`app/src/test/screenshots/` and from the device-validation matrix in section 6.
The owner reports the listing screenshots uploaded; this repository can only
verify the regression goldens.

Review every item against the final application and applicable disclosures. Do
not invent contacts or legal declarations.

## 8. Testing tracks and production approval

1. Confirm dependencies and account eligibility.
2. Upload the signed candidate to internal testing.
3. Complete installation, upgrade and regression testing.
4. Review the Play pre-launch report.
5. Resolve critical crashes, ANRs, compatibility and policy blockers.
6. Complete closed testing when the account requires it.
7. Record candidate approval.
8. Obtain separate, explicit production publication authorization.

Use the testing requirements displayed in the actual Play Console account rather
than hardcoding tester counts or testing durations.

## 9. Staged rollout and rollback

Suggested rollout for eligible production updates:

| Stage | Suggested observation period |
|---|---|
| 5% | 24–48 hours |
| 20% | 24–48 hours |
| 50% | 24–48 hours |
| 100% | After final review |

Percentage-based staged rollout is for eligible production updates. For first
publication, control exposure through internal and closed testing tracks and the
selected country/region availability before the approved production launch.

Monitor Android vitals crash and ANR rates, startup failures, device/API-specific
regressions, installation and upgrade failures, data-loss reports, tester
feedback and reviews.

Stop conditions: confirmed data loss, startup blockers, critical regressions or
unacceptable deterioration in crash/ANR metrics.

Rollback procedure:

1. Halt an active staged rollout where supported.
2. Identify affected versions and devices.
3. Restore known-good behavior in a corrective build.
4. Preserve database migration compatibility.
5. Assign a higher `versionCode`.
6. Sign and validate the corrective AAB.
7. Repeat internal testing and obtain authorization.
8. Publish the corrective update and monitor recovery.

Halting a rollout does not downgrade users who already received the problematic
version.

## 10. Evidence and sign-off record

| Evidence | Value |
|---|---|
| Release commit/tag | Pending |
| CI push run ID / attempt / verified SHA | Pending |
| Version code/name | Pending |
| AAB SHA-256 | Pending |
| Upload certificate fingerprint | Pending |
| Policy verification date and source | Pending |
| Native compatibility result | Pending |
| Device and upgrade results | Pending |
| Pre-launch report | Pending |
| Testing-track requirements satisfied | Pending |
| Outstanding critical blockers | Pending |
| Candidate approval | Pending |
| Production authorization | Pending |

Keep credentials and sensitive account information out of this record.
