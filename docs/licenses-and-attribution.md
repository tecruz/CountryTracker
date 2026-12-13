# Licenses and Attribution Register

Status: DRAFT — Release rights review incomplete
Project license: Owner decision pending
Reviewed: 2026-12-13 (release runtime graph of commit `734e161`)

Related documents: [Privacy policy draft](privacy-policy.md) · [Play data safety inventory](play-data-safety.md)

This register records what could and could not be verified. It does not choose a license and does not declare unresolved rights as cleared.

## 1. Project source code

- No root `LICENSE` file was identified in the repository.
- `README.md` only states that the project is available for educational purposes. That statement does not establish a clear redistribution or commercial-use grant.
- Ownership, contributor rights, and authorization to distribute the app on Google Play require confirmation by the responsible owner.
- The owner must decide the project licensing model. No license (MIT, Apache-2.0, GPL, or any other) is selected by this document.

## 2. Asset provenance register

| Asset | Repository location | Source / creator | Upstream URL or version | License | Permitted uses | Attribution requirement | Evidence | Status |
|---|---|---|---|---|---|---|---|---|
| World map SVG-derived paths | `app/src/main/assets/world_map_paths.json` (about 1.3 MB) | Unknown | Unknown | Unknown | Unknown | Unknown | Present since the initial commit `aeca85d`; no provenance statement in the repository | **Release blocker** — unknown provenance |
| Country metadata | `app/src/main/assets/countries_metadata.json` (about 20 KB) | Unknown | Unknown | Unknown | Unknown | Unknown | Present since the initial commit; no provenance statement | Unverified |
| Flag emoji characters | `flag` values in country metadata | Unicode emoji characters | Unicode standard | Emoji characters as text; rendering comes from the device font | Not established | Not established | Characters are stored as text; no flag artwork is bundled | Terms of the underlying metadata still unverified |
| Launcher foreground | `app/src/main/res/drawable/ic_launcher_foreground.xml` | Unknown | Unknown | Unknown | Unknown | Unknown | No creator or source statement | Unverified |
| Launcher icons | `app/src/main/res/mipmap-*/ic_launcher*.webp` | Unknown | Unknown | Unknown | Unknown | Unknown | No creator or source statement | Unverified |
| Adaptive icon definitions | `app/src/main/res/mipmap-anydpi-v26/ic_launcher*.xml` | Project files referencing the artwork above | Not applicable | Not established | Not established | Not established | XML only; underlying artwork rights come from the launcher assets | Unverified |
| Material icons | `androidx.compose.material:material-icons-extended` 1.7.8 | Google / Material Design | Material Design Icons upstream project | Apache-2.0 upstream (artifact evidence to be captured) | Per upstream license | Per upstream license | Dependency declared in the version catalog | Verify notice obligations |
| Fonts or additional artwork | Application-owned files under `app/src/main/res` | Not applicable | Not applicable | Not applicable | Not applicable | Not applicable | No font directory or other application-owned artwork found beyond the launcher assets | App-owned source resources only; dependency-provided resources are covered in section 3 |

The map and metadata assets appear in the initial commit without an identified provenance statement. Their source is not inferred from their visual appearance or JSON structure.

This asset register covers application-owned source resources. Dependency-provided resources packaged from AARs (for example Material icons and other drawables) are part of the third-party dependency review in section 3.

For unresolved assets, obtain original source evidence or permission, or replace them with properly licensed alternatives in separate work.

## 3. Third-party dependency licenses

The resolved release runtime classpath contains 116 artifacts. Each artifact was scanned for `META-INF/AL2.0`, `META-INF/LGPL2.1`, and packaged license/notice files.

| SDK / library family | Maven coordinates (resolved) | Upstream license expectation | Packaged notice evidence | Status / remaining action |
|---|---|---|---|---|
| AndroidX Core / Activity / Lifecycle / SavedState | `androidx.core:core-ktx:1.19.1`, `androidx.activity:activity-compose:1.13.0`, `androidx.lifecycle:*:2.11.0`, `androidx.savedstate:savedstate:1.5.0` | Apache-2.0 | Apache-2.0 `LICENSE.txt` packaged for `lifecycle-common` and `lifecycle-common-java8`; not verified for every artifact | Capture per-artifact license evidence |
| AndroidX Room / SQLite | `androidx.room:room-runtime:2.8.5`, `androidx.room:room-ktx:2.8.5`, `androidx.sqlite:sqlite:2.6.2` | Apache-2.0 | Apache-2.0 `LICENSE.txt` packaged for `room-common`; not verified for all artifacts | Capture per-artifact evidence |
| AndroidX DataStore Preferences | `androidx.datastore:datastore-preferences:1.3.0` and transitive DataStore artifacts | Apache-2.0, except `datastore-preferences-external-protobuf:1.3.0` (BSD-3-Clause) | Apache-2.0 `LICENSE.txt` packaged for `datastore-core-okio` and `datastore-preferences-proto`; BSD-3-Clause `LICENSE.txt` packaged for `datastore-preferences-external-protobuf` | Declared but unused in production; retain the BSD copyright notice, conditions, and disclaimer in distributions |
| Jetpack Compose / Material / Adaptive | Compose UI 1.13.0, Material 3 1.5.0, Adaptive 1.3.0 | Apache-2.0 | Version markers packaged; full license text not verified for every artifact | Capture per-artifact evidence |
| Navigation Compose | `androidx.navigation:navigation-compose:2.10.2` | Apache-2.0 | Not verified | Capture upstream license |
| Material Icons Extended | `androidx.compose.material:material-icons-extended:1.7.8` | Apache-2.0 | Version marker only | Verify icon upstream terms and notices |
| Koin | `io.insert-koin:koin-android:4.2.2`, `koin-androidx-compose:4.2.2`, `koin-compose*`, `koin-core*` | Apache-2.0 (upstream) | Not verified | Capture upstream license and notice |
| Kotlin stdlib / Coroutines / Serialization | `org.jetbrains.kotlin:kotlin-stdlib:2.4.21`, `kotlinx-coroutines-*:1.11.0`, `kotlinx-serialization-*:1.13.0` | Apache-2.0 | Not verified | Capture upstream license and notice |
| Okio | `com.squareup.okio:okio-jvm:3.17.0` | Apache-2.0 (upstream) | Not verified | Capture upstream license |
| Guava ListenableFuture | `com.google.guava:listenablefuture:1.0` | Apache-2.0 (upstream) | Not verified | Capture upstream license |
| Emoji2 / Window / ProfileInstaller / Startup | `androidx.emoji2:emoji2:1.7.0`, `androidx.window:window:1.5.0`, `androidx.profileinstaller:profileinstaller:1.4.0`, `androidx.startup:startup-runtime:1.1.1` | Apache-2.0 | Not verified for every artifact | Capture per-artifact evidence |
| Stately | `co.touchlab:stately-*:2.1.0` | Apache-2.0 (upstream) | Not verified | Capture upstream license |
| Annotations / JSpecify | `org.jetbrains:annotations:23.0.0`, `org.jspecify:jspecify:1.0.0` | Apache-2.0 for both (confirmed in POM metadata) | Not verified in packaged artifacts | Capture per-artifact notice evidence |

`datastore-preferences-external-protobuf:1.3.0` is BSD-3-Clause per its POM and its packaged `META-INF/androidx/datastore/datastore-preferences-external-protobuf/LICENSE.txt`. BSD-3-Clause requires redistributions to retain the copyright notice, the list of conditions, and the disclaimer; the license text is currently packaged in the release APK.

No attribution text is listed as confirmed unless upstream evidence is captured. "Upstream license expectation" is not a verified artifact-level license.

### Packaging exclusion review

`app/build.gradle.kts` contains:

```kotlin
excludes += "/META-INF/{AL2.0,LGPL2.1}"
```

All 116 release runtime artifacts were scanned, including `classes.jar` inside AARs. No artifact in this build contains `META-INF/AL2.0` or `META-INF/LGPL2.1`, so this exclusion removes no license text from the current release runtime classpath. It remains a fragility: a future dependency could add those marker files and lose required notice text. No Gradle packaging change is made under #140; recheck after dependency updates.

### Build-only and test-only components

KSP, Kover, JaCoCo, Detekt, Spotless, ktlint, JUnit, MockK, Turbine, Robolectric, Espresso, AndroidX Test, Compose UI Test, and Coroutines Test are build/test tooling and are not shipped in the release runtime. They do not require production attribution, though their own use may be governed by their licenses.

## 4. Owner approval checklist

- [ ] Project licensing decision.
- [ ] Source code distribution rights.
- [ ] Map provenance and commercial distribution rights.
- [ ] Country metadata rights.
- [ ] Launcher artwork rights.
- [ ] Third-party dependency notices.
- [ ] Final approval of required attribution placement.

## 5. Release blockers

1. World map asset provenance is unknown.
2. Country metadata source and redistribution rights are unverified.
3. Launcher artwork rights are unverified.
4. The project has no chosen license or clear distribution grant.
5. Required third-party notices have not been fully verified against the release artifact.
