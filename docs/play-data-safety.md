# Google Play Data Safety and Disclosure Inventory

Status: Owner reported the Play Console Data safety submission complete on 2026-12-19; the Console copy is not verifiable from the repository.
Owner approval: Reported complete by the owner (2026-12-19)
Store screenshots: Owner-reported complete for the Play listing on 2026-12-19; the uploaded images are not stored in this repository, so the claim is unverified here. Play listing screenshots are separate from the Roborazzi regression goldens (`app/src/test/screenshots/`) and from the device-validation checklist in section 9.
Package: `com.tecruz.countrytracker`
Original #140 audit: `versionCode 1`, `versionName 1.0`; repository commit `734e161` with the #140 manifest change
Source, backup configuration and version catalog cross-check: `6827d1a` (#171). Release dependency resolution and merged-manifest checks were repeated at `41fa066` on 2026-12-22; packaged-artifact verification is recorded in [licenses-and-attribution.md](licenses-and-attribution.md).
Monetization model: Free and ad-free (owner decision recorded 2026-12-16, #138)
Original audit date: 2026-12-13

Related documents: [Privacy policy draft](privacy-policy.md) · [Licenses and attribution register](licenses-and-attribution.md)

This is an internal release-preparation worksheet, not the declaration submitted in Play Console. It records what was verified in the code and resolved dependency graph, and it separates those facts from answers that still need owner, device, or Play Console confirmation. The owner reports that the Data safety form was submitted on 2026-12-19; the submitted answers must be reconciled with this worksheet in Console.

## 1. Audit log

The source and resolved-graph audit results below are historical #140 findings and were not repeated in full against the current revision; dependency resolution and merged manifests were rechecked at `41fa066` on 2026-12-22. At the time, the source audit was repeated before the manifest change.

```bash
rg -n -i 'INTERNET|ACCESS_NETWORK_STATE|AD_ID|uses-permission' app/src
rg -n -i 'https?://|java\.net|okhttp|retrofit|ktor|HttpClient|URLConnection|Socket|WebView|ACTION_VIEW|openUri|DownloadManager|coil|glide' app/src/main
rg -n -i 'firebase|analytics|crashlytics|sentry|admob|mobile.ads|billing|appsflyer|adjust|telemetry|tracking' app/src/main app/build.gradle.kts gradle/libs.versions.toml
rg -n 'DataStore|preferencesDataStore|SharedPreferences|SavedStateHandle|rememberSaveable|Log\.|androidLogger' app/src/main
```

Results (historical #140 audit; not repeated against the current revision):

- `INTERNET` appeared only in `app/src/main/AndroidManifest.xml`. `DataError.Network.NO_INTERNET`, the `error_no_internet` string, and their tests are error-model remnants, not network operations.
- No HTTP client, socket, WebView, URL opener, download manager, image loader, or other networking API was found in `app/src/main` at the time of the #140 audit. The privacy-policy action added later (PR #212) launches the system browser with `ACTION_VIEW`; the app itself performs no network request and has no WebView. The only `http://` matches are XML namespace URIs.
- No Firebase, analytics, crash-reporting, advertising, billing, or attribution SDK was found in production source, the app build file, or the version catalog.
- No production `DataStore` or `SharedPreferences` usage was found. `DataStore` was declared as a dependency but unused, and was removed in #222. `SavedStateHandle` and `rememberSaveable` are used for restorable UI state. `Log.*` calls exist for local diagnostics, and Koin uses `androidLogger(Level.ERROR)`.
- Resolved graphs were inspected with `./gradlew :app:dependencies --configuration releaseRuntimeClasspath` and `--configuration debugRuntimeClasspath`. Merged manifests were generated with `./gradlew :app:processDebugMainManifest :app:processReleaseMainManifest` and inspected in `app/build/intermediates/merged_manifest/{debug,release}/.../AndroidManifest.xml` plus `app/build/outputs/logs/manifest-merger-*-report.txt`.

## 2. Data inventory

| Data category | Source | Purpose | Persistence | Transmission | Backup exposure | Retention | Deletion | Code evidence |
|---|---|---|---|---|---|---|---|---|
| Country code, name, region, flag emoji | Bundled `countries_metadata.json` | Display and filtering | Room `countries` table; recreated from assets | None | Same database exposure as below | Until app data is cleared | Cleared only with all app data; recreated on next start | `CountryDataLoader.kt`, `CountryEntity.kt`, `CountryDatabase.kt` |
| Visited status | User action | Map highlighting, accessible map country list, statistics | Room `visited` column | None | Room database: configured for exclusion on API 24–30 and API 31+; actual backup and transfer behavior unverified (see §5) | Until changed | **Mark as not visited → Remove visit**, or clear app data | `CountryEntity.kt`, `CountryRepositoryImpl.kt`, `UnvisitedConfirmationDialog.kt` |
| Visit date | User date picker | Visit record | Room nullable `visitedDate` timestamp | None | Same as visited status (see §5) | Until changed | Reset by unvisit; clear app data | `CountryEntity.kt`, `CountryRepositoryImpl.markAsVisited/markAsUnvisited` |
| Personal notes | User text entry (max 500 characters) | Personal travel record | Room `notes` text | None | As above | Until changed | **Notes → Edit notes → clear text → Save**, unvisit, or clear app data | `NotesDialog.kt`, `UpdateCountryNotesUseCase.kt`, `Country.MAX_NOTES_LENGTH` |
| Unsaved note drafts | User text entry in the notes editor | Temporary editing before save | `rememberSaveable`/OS-managed saved state; the saved note is in the Room `notes` column | None | OS-managed saved state; not durable user content | Session / process recreation | Cancel discards edits; Save updates the Room record | `NotesDialog.kt` |
| Ratings | User star selection (1–5); 0 means Not rated | Travel rating | Room `rating` integer | None | Same as visited status (see §5). | Until changed | Reset by unvisit; clear app data | `UpdateCountryRatingUseCase.kt`, `CountryEntity.kt` |
| Search query and filters | User input | List filtering | `SavedStateHandle` restorable state; `selected_region` stores a stable region ID | None | OS-managed saved state; not durable user content | Session / process recreation | Cleared when the task or app data is cleared | `CountryListViewModel.kt` (`search_query`, `selected_region`, `show_only_visited`), `Region.kt` |
| Country navigation argument, dialog state, selected tab and map country-list expansion | Navigation / user action | Selected tab, map country-list expansion, open country, show dialogs | Navigation back stack and `rememberSaveable` | None | OS-managed saved state | Session / process recreation | Cleared when the screen/task is cleared | `CountryDetailViewModel.kt`, `CountryDetailScreen.kt`, `CountryListScreen.kt`, `Screen.kt` |
| Exported travel-record document | User-initiated export | Portable copy of saved visits, dates, notes and ratings as plaintext JSON | External document chosen by the user through SAF; the app keeps no copy | Only to the document provider the user selects; the app performs no network request | Outside the app's backup scope | Until the user deletes it | Deleted by the user through the document provider; clearing app data does not remove it | `TravelTransferViewModel.kt`, `SafDocumentStore.kt`, `TravelRecordRepositoryImpl.kt` |
| Imported travel-record document | User-selected file | Source of records to preview and apply | Read-only temporary SAF grant; validated records stay in memory until cancel or apply | None | Not applicable | Temporary grant / process lifetime | Cancel, apply, abandonment or process death | `TravelTransferViewModel.kt`, `TravelRecordRepositoryImpl.kt` |
| Transfer recovery markers | App operation state | Non-sensitive phase only: idle, awaiting picker identity (random UUID), at most one abandoned picker identity awaiting a discard callback, exporting or applying | `SavedStateHandle` | None | OS-managed saved state | Session / process recreation | Task/app data cleared | `TravelTransferViewModel.kt` |
| Map geometry | Bundled `world_map_paths.json` | World map rendering | In-memory cache in `MapRepositoryImpl`; no user data | None | Not applicable | Process lifetime | Process death | `WorldMapPathData.kt`, `MapRepositoryImpl.kt` |
| Derived travel statistics | Computed from Room records | Visited/total/percentage display | Not persisted | None | Not applicable | Recomputed | Recomputed | `GetCountryStatisticsUseCase.kt` |
| Diagnostic errors | Runtime errors | Local troubleshooting | Android system log only | None | Not applicable | System log policy | System log policy | `CountryTrackerApplication.kt`, `CountryDataLoader.kt`, `MapRepositoryImpl.kt`, `CountryDetailViewModel.kt` |

Notes:

- Personal notes are free-form user content and may contain personal or sensitive information. Notes are not shared publicly, and the app has no chat or public user-generated-content feature.
- The saved note is limited to 500 characters (`Country.MAX_NOTES_LENGTH`). The editor can temporarily contain longer text, but Save is disabled until the text is within the limit.
- Travel-record export is user-directed and goes only to the document provider the user selects. The JSON is plaintext (not encrypted) and includes dates, notes and ratings. The app keeps no copy of the exported document and does not persist URI permissions; the SAF grant is temporary.
- Imported documents are read through a temporary SAF grant. Validated records are retained in memory until cancellation or apply; no document contents, URIs, notes or records are written to saved state. Only a phase marker, a random picker identity and at most one abandoned picker identity awaiting a discard callback may be restored.
- Data is processed locally. Under Google Play's Data safety definitions, local-only processing is generally not "collection" or "sharing", but user-directed export to an external provider must be assessed against the current definitions and the final release artifact.

## 3. SDK and dependency inventory

Catalog declarations for the shipped runtime, generated from `gradle/libs.versions.toml`:

<!-- versions:catalog-declarations:start -->
| Declared dependency | Catalog version |
|---------------------|-----------------|
| `androidx.core:core-ktx` | 1.20.0 |
| `androidx.core:core-splashscreen` | 1.2.0 |
| `androidx.activity:activity-compose` | 1.13.0 |
| AndroidX Lifecycle | 2.11.0 |
| Compose BOM | 2026.12.00 |
| Material 3 (declared pin) | 1.5.0-rc01 |
| Material 3 Adaptive | 1.3.0 |
| Room | 2.8.5 |
| Koin | 4.2.2 |
| Coroutines | 1.11.0 |
| Navigation Compose | 2.10.2 |
| Kotlin Serialization | 1.13.0 |
| ProfileInstaller | 1.4.0 |
<!-- versions:catalog-declarations:end -->

Resolved runtime versions below are from the current release graph resolved on 2026-12-22 at `41fa066`, except where a row is explicitly marked historical.

| SDK / library family | Resolved release version | Data accessed or processed | Local persistence | Off-device transmission | Backup exposure | Evidence / verification |
|---|---|---|---|---|---|---|
| AndroidX Room / SQLite | `room-runtime`/`room-ktx` 2.8.5; `sqlite` 2.6.2 | Country and travel records | App database `country_database` | None | See backup matrix | Source usage reviewed; release graph resolved |
| AndroidX Lifecycle / SavedState | Lifecycle 2.11.0; SavedState 1.5.0 | Restorable UI/screen state | OS saved state | None | OS-managed | Source usage reviewed |
| Jetpack Compose / Material / Adaptive | Compose BOM 2026.12.00 → Compose UI 1.13.1; Material 3 1.5.0 (catalog pin `1.5.0-rc01`); Adaptive 1.3.0 | Rendering and user interaction | None | None | Not applicable | Release graph resolved |
| Navigation Compose | 2.10.2 | Navigation arguments and back stack | OS saved state | None | OS-managed | Source usage reviewed |
| AndroidX DataStore Preferences | 1.3.0, removed in #222 (historical; not in the current graph) | No production use was identified | None | None | Not applicable | Was declared but unused; removed from the release graph |
| Koin | 4.2.2 | Dependency injection and local error logging | None | None | Not applicable | `CountryTrackerApplication.kt` |
| Kotlin Coroutines / Flow | 1.11.0 | In-process asynchronous work | None | None | Not applicable | Source usage reviewed |
| Kotlin Serialization | JSON 1.13.0 | Local serialization (including type-safe navigation routes) | None | None | Not applicable | Source and graph |
| AndroidX Core / Activity / Splash Screen | `core-ktx` 1.20.0; `core` 1.20.0; `activity-compose` 1.13.0; `core-splashscreen` 1.2.0 | Platform lifecycle integration; Core declares the app's signature-level dynamic-receiver permission | None | None | Not applicable | Current release graph; merged manifest at `41fa066` shows `androidx.core:core:1.20.0` origin (historical #140 audit: `1.19.1`) |
| Material Icons Extended | 1.7.8 | Bundled UI icons | None | None | Not applicable | Release graph resolved |
| ProfileInstaller / Startup Runtime | `profileinstaller` 1.4.0; `startup-runtime` 1.1.1 | Merged initialization provider and profile-install receiver; writes installation metadata (`profileinstaller_profileWrittenFor_lastUpdateTime.dat` and installed-profile state) under the app's files directory | App-private installation metadata | None | App-private `file` domain: configured for exclusion on API 24–30 and API 31+; actual device behavior unverified | Merged manifest; AAR class inspection; [Baseline Profiles guide](https://developer.android.com/topic/performance/baselineprofiles) |
| Okio | Not in the current graph (historical: 3.17.0 transitive via DataStore until #222) | File I/O primitives | None by itself | None | Not applicable | Removed with DataStore in #222 |
| Emoji2 | 1.7.0 (transitive) | Emoji rendering; may request downloadable emoji fonts from a system font provider through `FontRequestEmojiCompatConfig` | No app-owned persistence identified; the system font provider may cache the font | Font request is delegated to the system font provider; the app has no `INTERNET` permission; provider behavior is outside the app and unverified | Not applicable to app data | Merged manifest; AAR class inspection; [EmojiCompat guide](https://developer.android.com/develop/ui/views/text/emoji) |
| AndroidX Window | 1.5.0 (transitive) | Window/adaptive layout information | None | None | Not applicable | Release graph; optional uses-library entries |
| Kotlin stdlib / annotations / JSpecify | `kotlin-stdlib` 2.5.0; annotations 23.0.0; JSpecify 1.0.0 | Language and annotation support | None | None | Not applicable | Current release graph; `docs/licenses-and-attribution.md` |
| Guava ListenableFuture | 1.0 (transitive) | Async future type only | None | None | Not applicable | Release graph |
| Stately | `co.touchlab:stately-*:2.1.0` (transitive) | Concurrency primitives | None | None | Not applicable | Release graph resolved; [Stately](https://github.com/touchlab/Stately) |

No resolved release dependency performs independent networking for the app, telemetry, advertising, billing, or identifier processing in the reviewed build. Two platform-integration behaviors are documented above: ProfileInstaller writes app-private installation metadata, and Emoji2 may ask a system font provider for downloadable emoji fonts. The font request is handled by the system provider, not by app-initiated network code, and the app has no `INTERNET` permission. Behavior of external system providers, including any download they perform, is outside the app and unverified.

Build-only, test-only, and debug-only libraries are not shipped production data processors:

<!-- versions:build-tooling:start -->
| Tooling | Version | Role |
|---------|---------|------|
| KSP | 2.3.16 | Build-time annotation processing |
| Kover / JaCoCo | 0.9.11 / 0.8.14 | Build-time coverage reporting |
| Detekt / Spotless / ktlint | 1.23.8 / 8.12.0 / 1.5.0 | Static analysis and formatting |
| JUnit / MockK / Turbine / Robolectric | 4.13.2 / 1.14.13 / 1.2.1 / 4.18.1 | Unit test tooling |
| Coroutines Test / Arch Core Testing | 1.11.0 / 2.2.0 | Unit test tooling |
| AndroidX Test JUnit / Espresso | 1.3.0 / 3.7.0 | Instrumented test tooling |
| AndroidX Room Testing | 2.8.5 | Instrumented database migration and preservation testing |
| Compose UI Test / UI Tooling | BOM 2026.12.00 | Test and debug tooling |
<!-- versions:build-tooling:end -->

## 4. Permissions and merged manifests

| Item | Before #140 | After #140 |
|---|---|---|
| Source manifest permissions | `android.permission.INTERNET` | None |
| Debug merged permissions | `android.permission.INTERNET`; `com.tecruz.countrytracker.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | `com.tecruz.countrytracker.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` |
| Release merged permissions | `android.permission.INTERNET`; `com.tecruz.countrytracker.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | `com.tecruz.countrytracker.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` |
| Packaged application contains `INTERNET` | Yes | No — verified with `apkanalyzer manifest permissions` on `app-debug.apk` and `app-release-unsigned.apk` |

Rechecked 2026-12-22 at `41fa066`: `apkanalyzer manifest permissions` on `app-release-unsigned.apk` lists only `com.tecruz.countrytracker.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`; it does not list `android.permission.INTERNET`.

Historical #140 merged-manifest findings, with the manifest merger repeated at `41fa066` on 2026-12-22 to identify the current origin:

- `INTERNET` was contributed only by the app's own source manifest, not by a library. No application code or shipped runtime SDK requires internet access, so it was removed. The current merged debug and release manifests declare no `INTERNET` permission.
- The remaining `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` is generated by `androidx.core:core:1.20.0` in the current graph (the historical #140 audit recorded `1.19.1`). The app declares and uses it as a `signature`-level permission for non-exported dynamically registered receivers. It does not grant access to user data or the network.
- Merged components include `androidx.startup.InitializationProvider` (Emoji2, process lifecycle, and profile installer initializers), `androidx.room.MultiInstanceInvalidationService` (not exported), and `androidx.profileinstaller.ProfileInstallReceiver` (exported but protected by the system `android.permission.DUMP`).
- Do not describe the merged application as having zero permissions; it still has the app-defined signature permission above.
- The debug unit-test merged manifest additionally contains `android.permission.REORDER_TASKS` from test tooling. It is not part of the shipped debug or release application.
- Backup attributes (`allowBackup`, `fullBackupContent`, `dataExtractionRules`) survive manifest merging unchanged.

## 5. Backup matrix

`CountryDatabase.DATABASE_NAME` is `country_database`. The manifest retains `android:allowBackup="true"` and references both backup rule resources. The following exclusions are configured in source; actual backup transport and device-transfer behavior remains unverified.

| Android version | Current configuration | Disclosure implication | Verification status |
|---|---|---|---|
| Android 7–11 (API 24–30) | `fullBackupContent` → `backup_rules.xml` excludes `country_database`, `country_database-wal`, `country_database-shm`, `country_database-journal`, and the entire `sharedpref` and `file` domains | Intended to exclude travel records from framework backup and restore, including transfers honoring legacy rules | XML reviewed; transport/device verification pending (#136) |
| Android 12+ (API 31+) | `dataExtractionRules` → `data_extraction_rules.xml` excludes the entire `database`, `sharedpref`, and `file` domains under both `cloud-backup` and `device-transfer` | Intended to exclude travel records from cloud backup and device transfer | XML reviewed; transport/device verification pending (#136) |
| All supported versions | Android-managed backup and device transfer depend on platform, OEM, and user settings | Do not promise that personal data never leaves the device, or that deletion removes existing backups | Pending device verification |

Additional notes:

- On Android 12+, the system uses `data_extraction_rules.xml`; the legacy `fullBackupContent` rules apply on Android 11 and lower.
- Existing backups created under earlier configurations may still contain personal records.
- `BackupRulesTest.kt` contains regression assertions for the database name, SQLite sidecars and excluded domains. XML assertions cannot establish actual transport behavior.
- Follow `docs/data-protection.md` §9 for device verification and revisit disclosures when transport-specific evidence is available.

### User-directed export and import

- The country-list overflow menu opens SAF contracts: `CreateDocument("application/json")` for export and `OpenDocument` for `application/json`, `text/json`, `text/plain` and `application/octet-stream` for import.
- The app receives only the temporary URI grant for the selected document. It does not call `takePersistableUriPermission`, resolve filesystem paths, or copy documents into app-owned cache files.
- Export writes plaintext JSON containing saved visit dates, notes and ratings to the destination the user chooses. Import reads a user-selected document, validates it completely and applies it only after a preview and confirmation.
- A document provider may be local or cloud-backed. Any upload or retention performed by that provider is the provider's behavior under its own terms, not an application-operated network transfer. The app declares no `INTERNET` permission and performs no network requests.
- Retention: exported documents remain until the user deletes them, independently of app data. Clearing app data or uninstalling does not remove them. Validated import data stays in memory only until cancellation or apply.

## 6. Draft Google Play responses

These are tentative, evidence-based drafts. They are not submitted declarations.

| Play Console topic | Draft response | Required confirmation |
|---|---|---|
| Data collection | No app-initiated off-device collection identified in reviewed production source | Verify all resolved SDKs, packaged release behavior, and backup treatment under current Play guidance |
| Data sharing | No application-directed third-party sharing identified | Verify SDKs and applicable Play definitions |
| User-initiated transfer | Optional export/import of travel records through SAF to a provider the user chooses; plaintext JSON | Determine whether Play treats this user-directed transfer as collection or sharing; confirm provider behavior |
| Personal information / user content | Notes and travel history processed locally | Determine reportability from actual off-device processing |
| Location | No device location permission or GPS collection identified | Confirm travel-history classification if subsequently transmitted |
| Device identifiers | No direct identifier collection identified | Verify transitive SDKs and merged permissions |
| Analytics and diagnostics | Local error logging identified; no direct remote reporting SDK found | Confirm release dependency behavior |
| Encryption in transit | Conditional on actual transmitted data | Do not claim encryption without verified transport behavior |
| Data deletion | Individual visit removal and Android clear-storage options | Verify on supported devices |
| Account creation | No account creation identified | Reassess if authentication is added |
| Ads declaration | Provisional **No** for the reviewed implementation | Confirmed: free and ad-free (owner decision 2026-12-16, #138); reconfirm against final release SDKs |
| In-app purchases | No billing integration identified | Confirmed: no in-app purchases in the free, ad-free model (owner decision 2026-12-16, #138); reopen if paid features are added |
| Target audience | Travel-tracking utility; age groups undecided | Owner selects intended audience and evaluates Families requirements |
| Content rating | Travel/reference utility with private user-entered notes; no identified public sharing or chat | Complete the current IARC questionnaire in Play Console |

Do not select a final age group, assign an official content rating, or treat these drafts as submitted declarations.

### Questionnaire evidence

| IARC topic | Evidence in the reviewed app |
|---|---|
| Violence | No violent content or depiction identified |
| Sexual content | No sexual content identified |
| Gambling | No gambling, simulated gambling, or wagering identified |
| Public user-generated content | Notes are stored locally and are not shared publicly; no public profiles, chat, or content feed |
| User interaction | No user-to-user interaction or communication feature identified |
| Purchases | No billing or in-app purchase integration identified |
| Unrestricted web access | No WebView or in-app web browsing identified. The privacy-policy action launches the system browser externally (`ACTION_VIEW`); the app cannot enter or navigate arbitrary URLs itself |
| Ads | No advertising SDK identified in the reviewed production dependencies |

## 7. Future account deletion requirements

The current application has no identified account system. If accounts are introduced, a new review is required covering:

- in-app account deletion initiation;
- an accessible external account deletion request URL;
- deletion of associated personal data;
- retention exceptions and their disclosure;
- updated privacy policy and Play Console answers.

Do not implement speculative account functionality under #140.

## 8. Policy access and publication

The policy is published at the stable URL `https://tecruz.github.io/CountryTracker/privacy-policy.html` and is reachable from the country-list overflow menu (PR #212). The menu action opens the external browser only: no WebView and no `INTERNET` permission are added. If no browser can handle the link, the app reports it and offers to copy the URL instead of crashing.

The URL is defined once in `AppLinks.kt`; the English and pt-PT labels are `privacy_policy`. The action stays available when catalog data or transfer readiness is unavailable.

## 9. Manual verification checklist

Device-dependent items cannot be run in this environment (no emulator or device). Use synthetic notes and travel records for backup and restoration testing.

| ID | Scenario | Expected result | Status |
|---|---|---|---|
| PRIV-01 | Install and launch in airplane mode | Country list and map load from bundled assets | Not run — no device/emulator |
| PRIV-02 | Mark a country visited and save a date, note, and rating offline | Records persist after restart | Not run — no device/emulator |
| PRIV-03 | Select **Mark as not visited**, then confirm **Remove visit** | Date, notes, rating, and visited status reset | Not run — no device/emulator; covered by unit test `markAsUnvisited should reset visited fields` |
| PRIV-04 | Cancel visit removal | Existing record remains unchanged | Not run — no device/emulator |
| PRIV-05 | Clear a note and save | Note is removed without removing the visit | Not run — no device/emulator; empty notes are allowed by `UpdateCountryNotesUseCase` |
| PRIV-06 | Clear Android app storage | User travel records disappear; bundled country data is recreated | Not run — no device/emulator |
| PRIV-07 | Inspect debug and release merged manifests | Permission declarations match documented behavior | Merged manifests rechecked at `41fa066` (2026-12-22); release APK permissions rechecked with `apkanalyzer` the same day; both packaged APKs were verified in the historical #140 audit |
| PRIV-08 | Legacy backup and restore on API 30 with synthetic records | Personal records are excluded; retain evidence that the transport actually performed the operation | Not run — transport/device verification pending (#136) |
| PRIV-09 | Cloud backup and restore on API 34+, and device-to-device transfer on API 31+, with synthetic records | Personal records are excluded; retain evidence that the transport actually performed each operation | Not run — transport/device verification pending (#136) |
| PRIV-10 | Inspect release runtime behavior for unexpected network activity | Results agree with the SDK inventory | Not run — needs a device or emulator; static audit found no network use |
| PRIV-11 | Export travel records to a local document, then import them with Merge and Replace | Preview counts match, Merge preserves local visits, Replace overwrites and removes exactly as confirmed, no data changes before apply | Not run on device; JVM state-machine, dialog, picker-protocol and instrumented round-trip tests cover the logic |
| PRIV-12 | Delete all local visits, clear app data and uninstall, then inspect the exported document | The exported document still exists and is readable | Not run — no device/emulator |
| PRIV-13 | Perform export and import in airplane mode | Both work through a local provider; no app network activity | Not run on device; test-only provider covers the resolver path in instrumented tests |
| PRIV-14 | Rotate and kill the process during picker, preview and apply | Nothing is reapplied automatically; interrupted states are reported; preview after process death requires reselection | Not run on device; saved-state and recreation tests cover the state logic |

Browser-launch failure is covered by `CountryListRootEventTest` (localized message and copyable URL); `CountryListTransferMenuTest` covers discoverability in both languages and availability independent of transfer readiness.

## 10. Authoritative references

Reviewed 2026-12-13. Re-check before submission.

- [Google Play Data safety](https://support.google.com/googleplay/android-developer/answer/10787469)
- [Google Play User Data policy](https://support.google.com/googleplay/android-developer/answer/10144311)
- [Google Play account deletion requirements](https://support.google.com/googleplay/android-developer/answer/13327111)
- [Android Auto Backup](https://developer.android.com/identity/data/autobackup)
- [Google Play target audience and content](https://support.google.com/googleplay/android-developer/answer/9285070)
- [Google Play content ratings](https://support.google.com/googleplay/android-developer/answer/9859655)
