# Licenses and Attribution Register

Status: APPROVED — all asset-level rights recorded
Project license: Apache-2.0 (owner decision, 2026-12-16)
Reviewed: 2026-12-16 (release runtime graph of commit `9ec1fea` on `fix/review-2026-12-16`)

Related documents: [Privacy policy draft](privacy-policy.md) · [Play data safety inventory](play-data-safety.md)

This register records what could and could not be verified. It does not choose a license and does not declare unresolved rights as cleared.

## 1. Project source code

- Apache-2.0 was selected by the owner on 2026-12-16; `LICENSE` and `NOTICE` (Copyright 2026 tecruz) are in the repository root and `README.md` states the licence.
- The licence grants redistribution and commercial use, but ownership of every contributed file and authorization to publish the app on Google Play still require confirmation by the responsible owner.
- Historical: the owner still had to decide how the app assets (map, metadata, launcher artwork) are licensed when this register was first drafted. Those asset rights were subsequently reviewed, regenerated where needed, and approved on 2026-12-17 (sections 2 and 4); the map is Natural Earth public domain, the metadata is CLDR with the packaged Unicode notice, and the launcher artwork is original.

## 2. Asset provenance register

| Asset | Repository location | Source / creator | Upstream URL or version | License | Permitted uses | Attribution requirement | Evidence | Status |
|---|---|---|---|---|---|---|---|---|
| World map SVG-derived paths | `app/src/main/assets/world_map_paths.json` (about 400 KB) | Natural Earth 50m Admin 0 map units | Natural Earth Vector v5.1.2 (https://www.naturalearthdata.com/), raw GeoJSON: https://raw.githubusercontent.com/nvkelso/natural-earth-vector/v5.1.2/geojson/ne_50m_admin_0_map_units.geojson | Public domain | Any use, including commercial and redistribution | None required ("Made with Natural Earth" optional) | Regenerated 2026-12-17 by `scripts/generate_world_map.py` from `ne_50m_admin_0_map_units.geojson` (retrieved 2026-12-17; SHA-256 `B8D421ACA6E9E08E8CDF09CC26AF111CC3E0DEBA4FE915611D58ADE71E8A4DB0` covers the raw GeoJSON file, not a ZIP archive, and is verified before transformation); the previous unverified asset was replaced | **Cleared** |
| Country metadata | `app/src/main/assets/countries_metadata.json` (about 20 KB) | Names: Unicode CLDR; continents: project grouping; flags: Unicode emoji characters | https://cldr.unicode.org/ | Unicode License v3 for the names; Apache-2.0 for the project grouping | Any use with the required notice | CLDR attribution and the full Unicode License v3 notice in `NOTICE`, which is packaged in the app as the `NOTICE` asset | Regenerated 2026-12-17 by `scripts/generate_country_metadata.py` from the CLDR English territory names | **Cleared with attribution** |
| Flag emoji characters | `flag` values in country metadata | Unicode emoji characters | Unicode standard | Character data only; the glyphs are rendered by the device font | Text storage and display through the device emoji font | Covered by the packaged Unicode notice; no emoji artwork is redistributed | Characters are stored as text; no flag artwork is bundled | **Cleared as text** — no artwork bundled |
| Launcher foreground | `app/src/main/res/drawable/ic_launcher_foreground.xml` | Original vector artwork authored for this project (2026-12-17) | This repository | Apache-2.0 (project licence) | All uses permitted by the project licence | None | Owner requested and approved the generated artwork | **Cleared** — original work |
| Launcher icons | `app/src/main/res/mipmap-*/ic_launcher*.png` | Original raster artwork generated for this project (2026-12-17) | This repository | Apache-2.0 (project licence) | All uses permitted by the project licence | None | Generated at 48/72/96/144/192 px from the same design; the previous unverified webp files were removed | **Cleared** — original work |
| Adaptive icon definitions | `app/src/main/res/mipmap-anydpi-v26/ic_launcher*.xml` | Project files referencing the artwork above | Not applicable | Apache-2.0 (project licence) | All uses permitted by the project licence | None | XML only; both referenced assets are original | **Cleared** |
| Material icons | `androidx.compose.material:material-icons-extended` 1.7.8 | Google / Material Design | Material Design Icons upstream project | Apache-2.0 upstream (artifact evidence to be captured) | Per upstream license | Per upstream license | Dependency declared in the version catalog | Verify notice obligations |
| Fonts or additional artwork | Application-owned files under `app/src/main/res` | Not applicable | Not applicable | Not applicable | Not applicable | Not applicable | No font directory or other application-owned artwork found beyond the launcher assets | App-owned source resources only; dependency-provided resources are covered in section 3 |

The world-map paths were replaced with Natural Earth data (public domain) in 2026-12-17 and regenerated by a committed script. Historical observation: the country metadata originally appeared in the initial commit without an identified provenance statement, and its source was not inferred from its visual appearance or JSON structure. It was subsequently regenerated on 2026-12-17 from CLDR English territory names by `scripts/generate_country_metadata.py`, with the Unicode License v3 notice packaged as the `NOTICE` asset; the register entry above records the current provenance.

This asset register covers application-owned source resources. Dependency-provided resources packaged from AARs (for example Material icons and other drawables) are part of the third-party dependency review in section 3.

For unresolved assets, obtain original source evidence or permission, or replace them with properly licensed alternatives in separate work.

## 3. Third-party dependency licenses

The release runtime classpath audited at `9ec1fea` contained 117 artifacts from 116 modules. Declared licences were read from each module's POM (from the Gradle cache, or fetched from Google Maven / Maven Central when Gradle had not cached it) and every artifact was scanned for `META-INF/AL2.0`, `META-INF/LGPL2.1`, and packaged license/notice files, including `classes.jar` inside AARs. 76 artifacts package at least one license or notice file, no artifact contains an `AL2.0` or `LGPL2.1` marker, and the only BSD-3-Clause artifact in that graph was `datastore-preferences-external-protobuf`. The complete per-artifact table is in section 3.1.

AndroidX DataStore and its transitive artifacts were removed from the release graph on 2026-12-17 (#222): `./gradlew :app:dependencies --configuration releaseRuntimeClasspath` no longer resolves `datastore` or `okio`. The DataStore rows below describe the earlier audited graph at `9ec1fea` and no longer ship; the current graph is smaller and must be re-audited when dependencies change.

| SDK / library family | Maven coordinates (resolved) | Upstream license expectation | Packaged notice evidence | Status / remaining action |
|---|---|---|---|---|
| AndroidX Core / Activity / Lifecycle / SavedState | `androidx.core:core-ktx:1.19.1`, `androidx.activity:activity-compose:1.13.0`, `androidx.lifecycle:*:2.11.0`, `androidx.savedstate:savedstate:1.5.0` | Apache-2.0 | Apache-2.0 `LICENSE.txt` packaged for `lifecycle-common` and `lifecycle-common-java8`; not verified for every artifact | Capture per-artifact license evidence |
| AndroidX Room / SQLite | `androidx.room:room-runtime:2.8.5`, `androidx.room:room-ktx:2.8.5`, `androidx.sqlite:sqlite:2.6.2` | Apache-2.0 | Apache-2.0 `LICENSE.txt` packaged for `room-common`; not verified for all artifacts | Capture per-artifact evidence |
| AndroidX DataStore Preferences | `androidx.datastore:datastore-preferences:1.3.0` and transitive DataStore artifacts | Apache-2.0, except `datastore-preferences-external-protobuf:1.3.0` (BSD-3-Clause) | Apache-2.0 `LICENSE.txt` packaged for `datastore-core-okio` and `datastore-preferences-proto`; BSD-3-Clause `LICENSE.txt` packaged for `datastore-preferences-external-protobuf` | Removed from the release graph in #222; no longer shipped |
| Jetpack Compose / Material / Adaptive | Compose UI 1.13.0, Material 3 1.5.0, Adaptive 1.3.0 | Apache-2.0 | Version markers packaged; full license text not verified for every artifact | Capture per-artifact evidence |
| Navigation Compose | `androidx.navigation:navigation-compose:2.10.2` | Apache-2.0 | Not verified | Capture upstream license |
| Material Icons Extended | `androidx.compose.material:material-icons-extended:1.7.8` | Apache-2.0 | Version marker only | Verify icon upstream terms and notices |
| Koin | `io.insert-koin:koin-android:4.2.2`, `koin-androidx-compose:4.2.2`, `koin-compose*`, `koin-core*` | Apache-2.0 (upstream) | Not verified | Capture upstream license and notice |
| Kotlin stdlib / Coroutines / Serialization | `org.jetbrains.kotlin:kotlin-stdlib:2.5.0`, `kotlinx-coroutines-*:1.11.0`, `kotlinx-serialization-*:1.13.0` | Apache-2.0 | Not verified | Capture upstream license and notice |
| Okio | `com.squareup.okio:okio-jvm:3.17.0` (transitive via DataStore until #222) | Apache-2.0 (upstream) | Not verified | Removed with DataStore in #222; no longer in the release graph |
| Guava ListenableFuture | `com.google.guava:listenablefuture:1.0` | Apache-2.0 (upstream) | Not verified | Capture upstream license |
| Emoji2 / Window / ProfileInstaller / Startup | `androidx.emoji2:emoji2:1.7.0`, `androidx.window:window:1.5.0`, `androidx.profileinstaller:profileinstaller:1.4.0`, `androidx.startup:startup-runtime:1.1.1` | Apache-2.0 | Not verified for every artifact | Capture per-artifact evidence |
| Stately | `co.touchlab:stately-*:2.1.0` | Apache-2.0 (upstream) | Not verified | Capture upstream license |
| Annotations / JSpecify | `org.jetbrains:annotations:23.0.0`, `org.jspecify:jspecify:1.0.0` | Apache-2.0 for both (confirmed in POM metadata) | Not verified in packaged artifacts | Capture per-artifact notice evidence |

`datastore-preferences-external-protobuf:1.3.0` is BSD-3-Clause per its POM and its packaged `META-INF/androidx/datastore/datastore-preferences-external-protobuf/LICENSE.txt`. BSD-3-Clause requires redistributions to retain the copyright notice, the list of conditions, and the disclaimer; the license text was packaged in the release APK until the dependency was removed in #222.

No attribution text is listed as confirmed unless upstream evidence is captured. "Upstream license expectation" is not a verified artifact-level license.

### Packaging exclusion review

`app/build.gradle.kts` contains:

```kotlin
excludes += "/META-INF/{AL2.0,LGPL2.1}"
```

All 117 release runtime artifacts of the audited graph were scanned, including `classes.jar` inside AARs. No artifact contains `META-INF/AL2.0` or `META-INF/LGPL2.1`, so this exclusion removes no license text from that release runtime classpath. The release AAB built for the #174 signing exercise confirms it at the packaged level: 497 entries, 9 packaged `LICENSE.txt` files under `base/root/META-INF` (8 Apache-2.0 AndroidX artifacts and the BSD-3-Clause `datastore-preferences-external-protobuf`), and no `AL2.0`/`LGPL2.1` entry. After #222 removed DataStore, the release AAB packages six AndroidX `LICENSE.txt` files and no BSD-3-Clause notice. It remains a fragility: a future dependency could add those marker files and lose required notice text. The `/META-INF/{AL2.0,LGPL2.1}` exclusion patterns are unchanged under #140. Separately, #140 adds `PackageNoticeTask`, which generates the `NOTICE` asset from the repository's `NOTICE` file for the packaged application; that generated asset is distinct from the excluded `META-INF` markers. Recheck the exclusion after dependency updates.

### 3.1 Per-artifact inventory

Generated from the resolved `releaseRuntimeClasspath` of commit `9ec1fea`. "Declared licence" is POM metadata; "Packaged notice evidence" is what the artifact itself contains. A declared licence is not artifact-level verification.

| Artifact | Version | Declared licence (POM) | Packaged notice evidence |
|---|---|---|---|
| `androidx.activity:activity` | 1.13.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/activity/activity/LICENSE.txt` (Apache-2.0 text) |
| `androidx.activity:activity-compose` | 1.13.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/activity/activity-compose/LICENSE.txt` (Apache-2.0 text) |
| `androidx.activity:activity-ktx` | 1.13.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/activity/activity-ktx/LICENSE.txt` (Apache-2.0 text) |
| `androidx.annotation:annotation-experimental` | 1.5.1 | The Apache Software License, Version 2.0 | `META-INF/androidx/annotation/annotation-experimental/LICENSE.txt` (Apache-2.0 text) |
| `androidx.annotation:annotation-jvm` | 1.10.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/annotation/annotation/LICENSE.txt` (Apache-2.0 text) |
| `androidx.appcompat:appcompat` | 1.7.1 | The Apache Software License, Version 2.0 | none packaged |
| `androidx.appcompat:appcompat-resources` | 1.7.1 | The Apache Software License, Version 2.0 | none packaged |
| `androidx.arch.core:core-common` | 2.2.0 | The Apache Software License, Version 2.0 | none packaged |
| `androidx.arch.core:core-runtime` | 2.2.0 | The Apache Software License, Version 2.0 | none packaged |
| `androidx.autofill:autofill` | 1.0.0 | The Apache Software License, Version 2.0 | none packaged |
| `androidx.collection:collection-jvm` | 1.6.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/collection/collection/LICENSE.txt` (Apache-2.0 text) |
| `androidx.collection:collection-ktx` | 1.6.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/collection/collection-ktx/LICENSE.txt` (Apache-2.0 text) |
| `androidx.compose.animation:animation-android` | 1.13.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/compose/animation/animation/LICENSE.txt` (Apache-2.0 text) |
| `androidx.compose.animation:animation-core-android` | 1.13.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/compose/animation/animation-core/LICENSE.txt` (Apache-2.0 text) |
| `androidx.compose.foundation:foundation-android` | 1.13.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/compose/foundation/foundation/LICENSE.txt` (Apache-2.0 text) |
| `androidx.compose.foundation:foundation-layout-android` | 1.13.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/compose/foundation/foundation-layout/LICENSE.txt` (Apache-2.0 text) |
| `androidx.compose.material3.adaptive:adaptive-android` | 1.3.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/compose/material3/adaptive/adaptive/LICENSE.txt` (Apache-2.0 text) |
| `androidx.compose.material3.adaptive:adaptive-layout-android` | 1.3.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/compose/material3/adaptive/adaptive-layout/LICENSE.txt` (Apache-2.0 text) |
| `androidx.compose.material3.adaptive:adaptive-navigation-android` | 1.3.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/compose/material3/adaptive/adaptive-navigation/LICENSE.txt` (Apache-2.0 text) |
| `androidx.compose.material3:material3-android` | 1.5.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/compose/material3/material3/LICENSE.txt` (Apache-2.0 text) |
| `androidx.compose.material3:material3-ripple-android` | 1.5.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/compose/material3/material3-ripple/LICENSE.txt` (Apache-2.0 text) |
| `androidx.compose.material3:material3-window-size-class-android` | 1.5.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/compose/material3/material3-window-size-class/LICENSE.txt` (Apache-2.0 text) |
| `androidx.compose.material:material-icons-core-android` | 1.7.8 | The Apache Software License, Version 2.0 | none packaged |
| `androidx.compose.material:material-icons-extended-android` | 1.7.8 | The Apache Software License, Version 2.0 | none packaged |
| `androidx.compose.material:material-ripple-android` | 1.13.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/compose/material/material-ripple/LICENSE.txt` (Apache-2.0 text) |
| `androidx.compose.runtime:runtime-android` | 1.13.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/compose/runtime/runtime/LICENSE.txt` (Apache-2.0 text) |
| `androidx.compose.runtime:runtime-annotation-android` | 1.13.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/compose/runtime/runtime-annotation/LICENSE.txt` (Apache-2.0 text) |
| `androidx.compose.runtime:runtime-retain-android` | 1.13.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/compose/runtime/runtime-retain/LICENSE.txt` (Apache-2.0 text) |
| `androidx.compose.runtime:runtime-saveable-android` | 1.13.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/compose/runtime/runtime-saveable/LICENSE.txt` (Apache-2.0 text) |
| `androidx.compose.ui:ui-android` | 1.13.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/compose/ui/ui/LICENSE.txt` (Apache-2.0 text) |
| `androidx.compose.ui:ui-geometry-android` | 1.13.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/compose/ui/ui-geometry/LICENSE.txt` (Apache-2.0 text) |
| `androidx.compose.ui:ui-graphics-android` | 1.13.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/compose/ui/ui-graphics/LICENSE.txt` (Apache-2.0 text) |
| `androidx.compose.ui:ui-text-android` | 1.13.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/compose/ui/ui-text/LICENSE.txt` (Apache-2.0 text) |
| `androidx.compose.ui:ui-tooling-preview-android` | 1.13.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/compose/ui/ui-tooling-preview/LICENSE.txt` (Apache-2.0 text) |
| `androidx.compose.ui:ui-unit-android` | 1.13.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/compose/ui/ui-unit/LICENSE.txt` (Apache-2.0 text) |
| `androidx.compose.ui:ui-util-android` | 1.13.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/compose/ui/ui-util/LICENSE.txt` (Apache-2.0 text) |
| `androidx.concurrent:concurrent-futures` | 1.1.0 | The Apache Software License, Version 2.0 | none packaged |
| `androidx.core:core` | 1.19.1 | The Apache Software License, Version 2.0 | `META-INF/androidx/core/core/LICENSE.txt` (Apache-2.0 text) |
| `androidx.core:core` | 1.19.1 | The Apache Software License, Version 2.0 | `META-INF/androidx/core/core/LICENSE.txt` (Apache-2.0 text) |
| `androidx.core:core-ktx` | 1.19.1 | The Apache Software License, Version 2.0 | `META-INF/androidx/core/core-ktx/LICENSE.txt` (Apache-2.0 text) |
| `androidx.core:core-splashscreen` | 1.2.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/core/core-splashscreen/LICENSE.txt` (Apache-2.0 text) |
| `androidx.core:core-viewtree` | 1.0.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/core/core-viewtree/LICENSE.txt` (Apache-2.0 text) |
| `androidx.cursoradapter:cursoradapter` | 1.0.0 | The Apache Software License, Version 2.0 | none packaged |
| `androidx.customview:customview` | 1.0.0 | The Apache Software License, Version 2.0 | none packaged |
| `androidx.customview:customview-poolingcontainer` | 1.0.0 | The Apache Software License, Version 2.0 | none packaged |
| `androidx.datastore:datastore-android` | 1.3.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/datastore/datastore/LICENSE.txt` (Apache-2.0 text) |
| `androidx.datastore:datastore-core-android` | 1.3.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/datastore/datastore-core/LICENSE.txt` (Apache-2.0 text) |
| `androidx.datastore:datastore-core-okio-jvm` | 1.3.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/datastore/datastore-core-okio/LICENSE.txt` (Apache-2.0 text) |
| `androidx.datastore:datastore-preferences-android` | 1.3.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/datastore/datastore-preferences/LICENSE.txt` (Apache-2.0 text) |
| `androidx.datastore:datastore-preferences-core-android` | 1.3.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/datastore/datastore-preferences-core/LICENSE.txt` (Apache-2.0 text) |
| `androidx.datastore:datastore-preferences-external-protobuf` | 1.3.0 | BSD-3-Clause | `META-INF/androidx/datastore/datastore-preferences-external-protobuf/LICENSE.txt` (BSD-3-Clause text) |
| `androidx.datastore:datastore-preferences-proto` | 1.3.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/datastore/datastore-preferences-proto/LICENSE.txt` (Apache-2.0 text) |
| `androidx.drawerlayout:drawerlayout` | 1.0.0 | The Apache Software License, Version 2.0 | none packaged |
| `androidx.emoji2:emoji2` | 1.7.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/emoji2/emoji2/LICENSE.txt` (Apache-2.0 text) |
| `androidx.emoji2:emoji2-views-helper` | 1.7.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/emoji2/emoji2-views-helper/LICENSE.txt` (Apache-2.0 text) |
| `androidx.fragment:fragment` | 1.8.9 | The Apache Software License, Version 2.0 | none packaged |
| `androidx.fragment:fragment-ktx` | 1.8.9 | The Apache Software License, Version 2.0 | none packaged |
| `androidx.graphics:graphics-path` | 1.1.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/graphics/graphics-path/LICENSE.txt` (Apache-2.0 text) |
| `androidx.graphics:graphics-shapes-android` | 1.0.1 | The Apache Software License, Version 2.0 | `META-INF/androidx/graphics/graphics-shapes/LICENSE.txt` (Apache-2.0 text) |
| `androidx.interpolator:interpolator` | 1.0.0 | The Apache Software License, Version 2.0 | none packaged |
| `androidx.lifecycle:lifecycle-common-java8` | 2.11.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/lifecycle/lifecycle-common-java8/LICENSE.txt` (Apache-2.0 text) |
| `androidx.lifecycle:lifecycle-common-jvm` | 2.11.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/lifecycle/lifecycle-common/LICENSE.txt` (Apache-2.0 text) |
| `androidx.lifecycle:lifecycle-livedata` | 2.11.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/lifecycle/lifecycle-livedata/LICENSE.txt` (Apache-2.0 text) |
| `androidx.lifecycle:lifecycle-livedata-core` | 2.11.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/lifecycle/lifecycle-livedata-core/LICENSE.txt` (Apache-2.0 text) |
| `androidx.lifecycle:lifecycle-livedata-core-ktx` | 2.11.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/lifecycle/lifecycle-livedata-core-ktx/LICENSE.txt` (Apache-2.0 text) |
| `androidx.lifecycle:lifecycle-process` | 2.11.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/lifecycle/lifecycle-process/LICENSE.txt` (Apache-2.0 text) |
| `androidx.lifecycle:lifecycle-runtime-android` | 2.11.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/lifecycle/lifecycle-runtime/LICENSE.txt` (Apache-2.0 text) |
| `androidx.lifecycle:lifecycle-runtime-compose-android` | 2.11.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/lifecycle/lifecycle-runtime-compose/LICENSE.txt` (Apache-2.0 text) |
| `androidx.lifecycle:lifecycle-runtime-ktx-android` | 2.11.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/lifecycle/lifecycle-runtime-ktx/LICENSE.txt` (Apache-2.0 text) |
| `androidx.lifecycle:lifecycle-viewmodel` | 2.11.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/lifecycle/lifecycle-viewmodel/LICENSE.txt` (Apache-2.0 text) |
| `androidx.lifecycle:lifecycle-viewmodel-android` | 2.11.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/lifecycle/lifecycle-viewmodel/LICENSE.txt` (Apache-2.0 text) |
| `androidx.lifecycle:lifecycle-viewmodel-compose-android` | 2.11.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/lifecycle/lifecycle-viewmodel-compose/LICENSE.txt` (Apache-2.0 text) |
| `androidx.lifecycle:lifecycle-viewmodel-ktx` | 2.11.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/lifecycle/lifecycle-viewmodel-ktx/LICENSE.txt` (Apache-2.0 text) |
| `androidx.lifecycle:lifecycle-viewmodel-savedstate-android` | 2.11.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/lifecycle/lifecycle-viewmodel-savedstate/LICENSE.txt` (Apache-2.0 text) |
| `androidx.loader:loader` | 1.0.0 | The Apache Software License, Version 2.0 | none packaged |
| `androidx.navigation:navigation-common-android` | 2.10.2 | The Apache Software License, Version 2.0 | `META-INF/androidx/navigation/navigation-common/LICENSE.txt` (Apache-2.0 text) |
| `androidx.navigation:navigation-compose-android` | 2.10.2 | The Apache Software License, Version 2.0 | `META-INF/androidx/navigation/navigation-compose/LICENSE.txt` (Apache-2.0 text) |
| `androidx.navigation:navigation-runtime-android` | 2.10.2 | The Apache Software License, Version 2.0 | `META-INF/androidx/navigation/navigation-runtime/LICENSE.txt` (Apache-2.0 text) |
| `androidx.navigationevent:navigationevent-android` | 1.1.2 | The Apache Software License, Version 2.0 | `META-INF/androidx/navigationevent/navigationevent/LICENSE.txt` (Apache-2.0 text) |
| `androidx.navigationevent:navigationevent-compose-android` | 1.1.2 | The Apache Software License, Version 2.0 | `META-INF/androidx/navigationevent/navigationevent-compose/LICENSE.txt` (Apache-2.0 text) |
| `androidx.profileinstaller:profileinstaller` | 1.4.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/profileinstaller/profileinstaller/LICENSE.txt` (Apache-2.0 text) |
| `androidx.resourceinspection:resourceinspection-annotation` | 1.0.1 | The Apache Software License, Version 2.0 | none packaged |
| `androidx.room:room-common-jvm` | 2.8.5 | The Apache Software License, Version 2.0 | `META-INF/androidx/room/room-common/LICENSE.txt` (Apache-2.0 text) |
| `androidx.room:room-ktx` | 2.8.5 | The Apache Software License, Version 2.0 | `META-INF/androidx/room/room-ktx/LICENSE.txt` (Apache-2.0 text) |
| `androidx.room:room-runtime-android` | 2.8.5 | The Apache Software License, Version 2.0 | `META-INF/androidx/room/room-runtime/LICENSE.txt` (Apache-2.0 text) |
| `androidx.savedstate:savedstate-android` | 1.5.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/savedstate/savedstate/LICENSE.txt` (Apache-2.0 text) |
| `androidx.savedstate:savedstate-compose-android` | 1.5.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/savedstate/savedstate-compose/LICENSE.txt` (Apache-2.0 text) |
| `androidx.savedstate:savedstate-ktx` | 1.5.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/savedstate/savedstate-ktx/LICENSE.txt` (Apache-2.0 text) |
| `androidx.sqlite:sqlite-android` | 2.6.2 | The Apache Software License, Version 2.0 | `META-INF/androidx/sqlite/sqlite/LICENSE.txt` (Apache-2.0 text) |
| `androidx.sqlite:sqlite-framework-android` | 2.6.2 | The Apache Software License, Version 2.0 | `META-INF/androidx/sqlite/sqlite-framework/LICENSE.txt` (Apache-2.0 text) |
| `androidx.startup:startup-runtime` | 1.1.1 | The Apache Software License, Version 2.0 | none packaged |
| `androidx.tracing:tracing-android` | 2.0.1 | The Apache Software License, Version 2.0 | `META-INF/androidx/tracing/tracing/LICENSE.txt` (Apache-2.0 text) |
| `androidx.vectordrawable:vectordrawable` | 1.1.0 | The Apache Software License, Version 2.0 | none packaged |
| `androidx.vectordrawable:vectordrawable-animated` | 1.1.0 | The Apache Software License, Version 2.0 | none packaged |
| `androidx.versionedparcelable:versionedparcelable` | 1.1.1 | The Apache Software License, Version 2.0 | none packaged |
| `androidx.viewpager:viewpager` | 1.0.0 | The Apache Software License, Version 2.0 | none packaged |
| `androidx.window:window` | 1.5.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/window/window/LICENSE.txt` (Apache-2.0 text) |
| `androidx.window:window-core-android` | 1.5.0 | The Apache Software License, Version 2.0 | `META-INF/androidx/window/window-core/LICENSE.txt` (Apache-2.0 text) |
| `co.touchlab:stately-concurrency-jvm` | 2.1.0 | The Apache Software License, Version 2.0 | none packaged |
| `co.touchlab:stately-concurrent-collections-jvm` | 2.1.0 | The Apache Software License, Version 2.0 | none packaged |
| `co.touchlab:stately-strict-jvm` | 2.1.0 | The Apache Software License, Version 2.0 | none packaged |
| `com.google.guava:listenablefuture` | 1.0 | not declared in POM | none packaged |
| `com.squareup.okio:okio-jvm` | 3.17.0 | The Apache Software License, Version 2.0 | none packaged |
| `io.insert-koin:koin-android` | 4.2.2 | The Apache Software License, Version 2.0 | none packaged |
| `io.insert-koin:koin-androidx-compose` | 4.2.2 | The Apache Software License, Version 2.0 | none packaged |
| `io.insert-koin:koin-compose-android` | 4.2.2 | The Apache Software License, Version 2.0 | none packaged |
| `io.insert-koin:koin-compose-viewmodel-android` | 4.2.2 | The Apache Software License, Version 2.0 | none packaged |
| `io.insert-koin:koin-core-jvm` | 4.2.2 | The Apache Software License, Version 2.0 | none packaged |
| `io.insert-koin:koin-core-viewmodel-android` | 4.2.2 | The Apache Software License, Version 2.0 | none packaged |
| `org.jetbrains.kotlin:kotlin-stdlib` | 2.5.0 | Apache-2.0 | none packaged |
| `org.jetbrains.kotlinx:atomicfu-jvm` | 0.28.0 | Apache-2.0 | none packaged |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` | 1.11.0 | Apache-2.0 | none packaged |
| `org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm` | 1.11.0 | Apache-2.0 | none packaged |
| `org.jetbrains.kotlinx:kotlinx-serialization-core-jvm` | 1.13.0 | Apache-2.0 | none packaged |
| `org.jetbrains.kotlinx:kotlinx-serialization-json-jvm` | 1.13.0 | Apache-2.0 | none packaged |
| `org.jetbrains:annotations` | 23.0.0 | The Apache Software License, Version 2.0 | none packaged |
| `org.jspecify:jspecify` | 1.0.0 | The Apache License, Version 2.0 | none packaged |

### Build-only and test-only components

KSP, Kover, JaCoCo, Detekt, Spotless, ktlint, JUnit, MockK, Turbine, Robolectric, Espresso, AndroidX Test, Compose UI Test, and Coroutines Test are build/test tooling and are not shipped in the release runtime. They do not require production attribution, though their own use may be governed by their licenses.

## 4. Owner approval checklist

- [x] Project licensing decision (Apache-2.0, 2026-12-16).
- [x] Source code distribution rights (granted by the chosen licence).
- [x] Map provenance and commercial distribution rights (Natural Earth, public domain).
- [x] Country metadata rights (CLDR names with attribution; continents are a project grouping).
- [x] Launcher artwork rights (original artwork, 2026-12-17).
- [x] Third-party dependency notices (inventory in section 3.1).
- [x] Final approval of required attribution placement.

## 5. Release blockers

None at the asset level as of 2026-12-17: the map is Natural Earth (public domain), the metadata is CLDR with attribution, and the launcher artwork is original. Owner approvals are recorded in section 4.
