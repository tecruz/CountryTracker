# Country Tracker - Clean Architecture Implementation

## Architecture Overview

This app follows **Clean Architecture** principles with a **feature-based package structure** and **domain-driven design**.

### Technology Versions

<!-- versions:technology-versions:start -->
| Technology | Version |
|------------|---------|
| Kotlin | 2.5.0 |
| Jetpack Compose BOM | 2026.12.00 |
| Material 3 Expressive | 1.5.0-rc01 (declared pin) |
| Material 3 Adaptive | 1.3.0 |
| Room | 2.8.5 |
| Koin | 4.2.2 |
| Navigation Compose | 2.10.2 |
| Coroutines | 1.11.0 |
| AGP | 9.5.3 |
| KSP | 2.3.16 |
| Target SDK | 37 |
| Min SDK | 24 |
<!-- versions:technology-versions:end -->

## Toolchain compatibility

The version table above is generated from `gradle/libs.versions.toml`, the Gradle wrapper, and `app/build.gradle.kts`.

<!-- versions:toolchain-compatibility:start -->
| Requirement | Declared | Compatibility |
|-------------|----------|---------------|
| Android Gradle Plugin | 9.5.3 | Applied through the Android application plugin alias in the version catalog. |
| Gradle wrapper | 9.9.4 | CI and local builds use the Gradle wrapper. |
| JDK | 17 compile / 21 tests | Bytecode target is Java 17. JVM unit tests and screenshot recording use JDK 21 (Temurin) through a Gradle toolchain launcher because Robolectric 4.18.1 requires Java 21 for SDK 37. Other CI jobs use Temurin 17. AGP 9.5.3 runs on JDK 17 or newer. |
| Kotlin / KSP | 2.5.0 / 2.3.16 | Room's compiler is configured through KSP. |
| Compose BOM | 2026.12.00 | Pins the Compose artifact versions. The Material 3 catalog declaration is `1.5.0-rc01`; Material 3 Adaptive is `1.3.0`. |
| compileSdk / targetSdk | 37.1 / 37 | `compileSdk` is API 37.1 (Android 17 platform minor release). `targetSdk` stays on API 37 (37.0 behavior). AGP 9.5.3 supports this compileSdk. |
| minSdk | 24 | Unchanged |
<!-- versions:toolchain-compatibility:end -->

Resolved from the release runtime classpath on 2026-12-22: Compose foundation and UI `1.13.1`, Material 3 `1.5.0`, Material 3 Adaptive `1.3.0`, Core KTX `1.20.0`, Kotlin stdlib `2.5.0`. The Compose foundation and UI AAR metadata from BOM 2026.12.00 declares `minCompileSdk=37` with `minCompileMinorSdk=1`, which is why `compileSdk` uses API 37.1.

### SDK 37 and Google Play

API 37.0 is the stable Android 17 base SDK, released 16 June 2026. API 37.1 is the Android 17 platform minor release; `compileSdk` uses it because the Compose foundation and UI artifacts from the current Compose BOM require it (their AAR metadata declares `minCompileSdk=37` and `minCompileMinorSdk=1`). The 37.0 platform reports `AndroidVersion.ApiLevel=37.0`, an empty codename, and `PreviewSdkInt=0`. Google Play's target API policy, in force since 31 August 2026, requires new apps and updates to target API 36 or higher, so target 37 is accepted. Play has not published a rule that rejects API 37. `targetSdk` stays at 37 (37.0 behavior) and `minSdk` stays at 24; the API 37 behavior set does not require raising it.

Behavior changes that apply when an app targets API 37 were reviewed against this codebase:

- The app has no widgets, custom notification `RemoteViews`, SMS handling, local-network discovery, Bluetooth sockets, audio playback, or reflection on `MessageQueue` or `static final` fields.
- `AndroidManifest.xml` does not set `screenOrientation`, `resizeableActivity`, or aspect-ratio constraints. Android 17 ignores those opt-outs on large screens (smallest width above 600dp) for apps targeting API 37. Layouts already follow `WindowSizeClass`, and instrumented tests cover compact, medium, tablet, foldable, and orientation changes.
- The app's source manifest declares no permissions. The [merged-manifest audit](docs/play-data-safety.md) records only the AndroidX Core signature-level permission `com.tecruz.countrytracker.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` in the debug and release applications. Neither includes `android.permission.INTERNET`. Country data is bundled locally.

CI runs the instrumented suite on API 24 (minimum) and API 37.0 emulators (`.github/workflows/ci.yml`). API 24 uses the `default` x86_64 system image and API 37.0 uses `system-images;android-37.0;google_apis;x86_64` with a Pixel hardware profile.

### Release signing

Release APKs and bundles are unsigned by default. `app/build.gradle.kts` enables signing when `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS` and `RELEASE_KEY_PASSWORD` are all nonblank. Gradle properties take precedence over environment variables. Partial configuration produces a warning and leaves the release unsigned.

CI validates unsigned release artifacts. The separate `.github/workflows/release.yml` workflow builds and verifies a signed AAB using the `release` environment. See the [release runbook](docs/release.md) for signing, versioning and publication procedures.

### Material 3 Expressive

The version catalog requests `1.5.0-rc01` for `material3`. The resolved Compose BOM selects stable Material 3 `1.5.0` and Material 3 Adaptive `1.3.0` (see Toolchain compatibility). The generated version tables report catalog declarations rather than resolved dependency versions.

`CountryTrackerTheme` uses `MaterialExpressiveTheme`. `CountryListScreen` and `CountryDetailScreen` use expressive loading indicators. These components opt in to `ExperimentalMaterial3ExpressiveApi`.

### Detekt

Detekt `1.23.8` is configured through the version catalog. CI runs `./gradlew detekt` with `maxIssues: 0`.

### Dependabot

`.github/dependabot.yml` updates Gradle and GitHub Actions every Monday, with at most five open pull requests per ecosystem. Labels and commit prefixes match the existing history (`deps` / `ci`).

Non-Dependabot pull requests run the documentation-sync regression tests and `scripts/sync-docs-versions.py --check` for README.md, ARCHITECTURE.md and docs/play-data-safety.md. Check mode only reports drift (exit 1) and never rewrites files; running the script without `--check` writes the changed documents. On pushes to `main`, `master`, or `develop`, `.github/workflows/docs-sync.yml` opens or updates a follow-up pull request when generated documentation versions drift.

### Project Structure

```
app/src/main/kotlin/com/tecruz/countrytracker/
├── CountryTrackerApplication.kt        # Koin Application entry point
├── MainActivity.kt                     # Single Activity entry
│
├── core/                               # Shared infrastructure
│   ├── data/
│   │   ├── database/
│   │   │   ├── CountryCatalogInitializer.kt # Per-database catalog readiness and retry
│   │   │   ├── CountryCatalogSynchronizer.kt # Catalog sync that preserves visit data
│   │   │   ├── CountryDao.kt          # Room Data Access Object
│   │   │   ├── CountryDatabase.kt     # Room Database configuration
│   │   │   └── CountryEntity.kt       # Database entity
│   │   ├── datasource/
│   │   │   ├── CountryDataLoader.kt   # Loads and validates country metadata
│   │   │   └── WorldMapPathData.kt    # Loads SVG path data from assets
│   │   ├── mapper/
│   │   │   └── CountryMapper.kt       # Entity-to-domain mapping
│   │   └── repository/
│   │       ├── CountryRepositoryImpl.kt
│   │       └── MapRepositoryImpl.kt
│   ├── designsystem/
│   │   ├── Color.kt
│   │   ├── Theme.kt                   # MaterialExpressiveTheme
│   │   ├── Type.kt
│   │   ├── component/
│   │   │   ├── AdaptiveGrid.kt        # Responsive grid/list component
│   │   │   ├── AdaptiveScaffold.kt    # Responsive scaffold with nav rail
│   │   │   └── ResponsiveCard.kt      # Size-adaptive card component
│   │   └── preview/
│   │       ├── DevicePreviews.kt      # Multi-device preview annotations
│   │       ├── ExcludeFromGeneratedCoverageReport.kt # Coverage exclusion annotation
│   │       ├── PreviewData.kt         # Sample data & parameter providers
│   │       └── PreviewUtil.kt         # Theme + WindowSizeClass wrapper
│   ├── di/
│   │   ├── CoreDataModule.kt          # Database, DAO, repositories, dispatchers
│   │   └── CorePresentationModule.kt  # MainViewModel
│   ├── domain/
│   │   ├── model/
│   │   │   ├── Country.kt             # Shared country model
│   │   │   ├── CountryMapOutline.kt   # Raw SVG outline per country
│   │   │   ├── Region.kt              # Stable region identifiers
│   │   │   └── WorldMapViewport.kt    # Shared world-map view box
│   │   ├── repository/
│   │   │   ├── CountryRepository.kt
│   │   │   └── MapRepository.kt
│   │   ├── DataError.kt               # Domain error hierarchy
│   │   ├── Result.kt                  # Functional result wrapper
│   │   └── ResultExtensions.kt        # Convenience functions for Result
│   ├── navigation/
│   │   ├── CountryTrackerNavHost.kt
│   │   └── Screen.kt                  # Type-safe navigation routes
│   ├── presentation/
│   │   ├── CountryLocalization.kt     # Locale-aware country names and values
│   │   ├── DataErrorExt.kt            # Error-to-UiText mapping
│   │   ├── MainViewModel.kt           # Splash / map initialization
│   │   ├── RegionResources.kt         # Region label resources
│   │   └── UiText.kt                  # String resource abstraction
│   └── util/
│       ├── DispatcherProvider.kt      # Coroutine dispatcher abstraction
│       ├── MapPathParser.kt           # SVG path parsing interface
│       ├── SvgPathParser.kt           # SVG path parsing for map
│       └── WindowSizeClassExt.kt      # WindowSizeClass extension functions
│
├── features/
│   ├── countrylist/                    # Country List feature
│   │   ├── domain/
│   │   │   ├── model/
│   │   │   │   ├── CountryListItem.kt
│   │   │   │   └── CountryStatistics.kt   # Statistics data (visited/total/percentage)
│   │   │   ├── di/
│   │   │   │   └── CountryListDomainModule.kt
│   │   │   ├── GetAllCountriesUseCase.kt
│   │   │   ├── GetAllRegionsUseCase.kt
│   │   │   ├── GetCountryStatisticsUseCase.kt
│   │   │   └── GetVisitedCountryCodesUseCase.kt
│   │   └── presentation/
│   │       ├── components/
│   │       │   ├── worldmap/
│   │       │   │   ├── WorldMapCanvas.kt          # Static map rendering
│   │       │   │   ├── WorldMapFailure.kt         # Asset and path parsing failures
│   │       │   │   ├── WorldMapGeometryLoader.kt  # Off-main-thread parsing and parsed-path cache
│   │       │   │   └── model/
│   │       │   │       ├── CountryPathData.kt     # Parsed path with bounds
│   │       │   │       └── TransformedCountry.kt  # Scaled fill/shadow paths
│   │       │   ├── CountryListItem.kt
│   │       │   ├── FilterChips.kt
│   │       │   ├── MapCountryList.kt
│   │       │   ├── ReadFailureNotice.kt
│   │       │   ├── SearchBar.kt
│   │       │   └── StatsCard.kt
│   │       ├── model/
│   │       │   └── TabItem.kt             # Tab item data class
│   │       ├── di/
│   │       │   └── CountryListPresentationModule.kt
│   │       ├── CountryListAction.kt
│   │       ├── CountryListEvent.kt
│   │       ├── CountryListLocalization.kt  # Locale-aware search and display index
│   │       ├── CountryListScreen.kt
│   │       ├── CountryListState.kt
│   │       ├── CountryListUiState.kt
│   │       ├── CountryListViewModel.kt
│   │       ├── DataReadStatus.kt           # Loading/ready/unavailable read status
│   │       └── WorldMapState.kt            # Map geometry and error state
│   │
│   └── countrydetail/                  # Country Detail feature
│       ├── domain/
│       │   ├── di/
│       │   │   └── CountryDetailDomainModule.kt
│       │   ├── GetCountryByCodeUseCase.kt
│       │   ├── MarkCountryAsVisitedUseCase.kt
│       │   ├── MarkCountryAsUnvisitedUseCase.kt
│       │   ├── UpdateCountryNotesUseCase.kt
│       │   └── UpdateCountryRatingUseCase.kt
│       └── presentation/
│           ├── components/
│           │   ├── HeroCard.kt
│           │   ├── NotesCard.kt
│           │   ├── NotesDialog.kt
│           │   ├── RatingCard.kt
│           │   ├── UnvisitedConfirmationDialog.kt
│           │   └── VisitStatusCard.kt
│           ├── di/
│           │   └── CountryDetailPresentationModule.kt
│           ├── model/
│           │   └── CountryDetailUi.kt     # Screen model mapped from Country
│           ├── CountryDetailAction.kt
│           ├── CountryDetailEvent.kt
│           ├── CountryDetailScreen.kt
│           ├── CountryDetailState.kt
│           ├── CountryDetailUiState.kt
│           └── CountryDetailViewModel.kt
```

`MapRepositoryImpl` retains raw outlines; `WorldMapGeometryLoader` caches successfully parsed paths. The canvas draws those paths and caches their transformations.

## Layer Responsibilities

### 1. Domain Layer
**Purpose**: Contains business logic and is independent of frameworks

**Components**:
- **Models**: Pure Kotlin data classes (`Country`, `CountryListItem`, `CountryStatistics`). Country detail renders `CountryDetailUi`, a presentation model mapped from `Country`
- **Repository Interfaces**: Contracts for data operations (`CountryRepository`, `MapRepository`)
- **Use Cases**: Single-responsibility business operations
  - Country List: `GetAllCountriesUseCase`, `GetAllRegionsUseCase`, `GetCountryStatisticsUseCase`, `GetVisitedCountryCodesUseCase`
  - Country Detail: `GetCountryByCodeUseCase`, `MarkCountryAsVisitedUseCase`, `MarkCountryAsUnvisitedUseCase`, `UpdateCountryNotesUseCase`, `UpdateCountryRatingUseCase`

**Benefits**:
- Framework independent
- Easily testable
- Reusable across platforms

### 2. Data Layer
**Purpose**: Manages data sources and implements repositories

**Components**:
- **Entities**: Room database entities (`CountryEntity`)
- **DAOs**: Database access objects (`CountryDao`)
- **Database**: Room database configuration (`CountryDatabase`)
- **Mappers**: Entity-to-model conversion (`CountryMapper`)
- **Repository Implementations**: Concrete implementations of domain repositories (`CountryRepositoryImpl`, `MapRepositoryImpl`), both in `core/data`

**Key Features**:
- Converts between Entity (data) and Model (domain)
- Handles data persistence with Room
- Bundles 245 country and territory entries and idempotently synchronizes catalog metadata on
  database open
- Preserves visits, visit dates, notes and ratings during catalog updates; see
  [data protection and catalog coverage](docs/data-protection.md)
- `CountryCatalogInitializer` records the open-time synchronization outcome per database
  instance. A first read reports that outcome without a hidden second attempt; an explicit retry
  re-reads the asset and resynchronizes against the same open database. An invalid catalog or a
  failed transaction falls back to `ExistingData` only when usable persisted rows exist, and is
  otherwise `Unavailable` so the UI can show a recoverable error.
- Personal edits use restricted SQL statements (`notes`, `rating`, visit creation, date edit,
  removal) rather than whole-row snapshots, so a stale UI state cannot overwrite another field or
  catalog metadata. Each statement is guarded by the expected visited state, and the repository
  treats a zero-row result as a failed save.

### 3. Presentation Layer
**Purpose**: UI and user interaction

**Components**:
- **Screens**: Composable screen functions
- **ViewModels**: State management and UI logic
- **Navigation**: Centralized navigation graph
- **Theme**: Material 3 theming (colors, typography, shapes)

**Feature-Based Structure**:
Each feature (Country List, Country Detail) has its own:
- Screen composable with UI components
- ViewModel with state management
- Screen state data classes exposed through StateFlow

**Android Best Practices**:
- **Edge-to-Edge Display**: Content renders behind system bars for immersive UI
- **Process Death Handling**: UI state preserved using `SavedStateHandle` and `rememberSaveable`
- **Adaptive Layouts**: `WindowSizeClass` provided via `CompositionLocal` for responsive design
- **Themed System Bars**: Edge-to-edge with automatic light/dark icon contrast over themed backing surfaces

## Dependency Flow

```
Presentation → Domain ← Data
     ↓           ↓         ↓
  (Views)    (Use Cases) (Repos)
```

**Key Principle**: Dependencies point inward
- Presentation depends on Domain
- Data depends on Domain
- Domain depends on nothing

## Dependency Injection with Koin

### Modules:
1. **CoreDataModule**: Provides the Room database, DAO, `DispatcherProvider`, `CountryRepository`, `MapRepository`, the shared `TravelWriteGate`, the SAF document store and the travel-record transfer repository.
2. **CorePresentationModule**: Provides `MainViewModel`.
3. **CountryListDomainModule**: Provides list use cases.
4. **CountryListPresentationModule**: Provides the list ViewModel and registers `MapPathParser` and `WorldMapGeometryLoader` as singletons.
5. **CountryDetailDomainModule**: Provides detail use cases.
6. **CountryDetailPresentationModule**: Provides the detail ViewModel.
7. **TravelTransferPresentationModule**: Provides the destination-scoped `TravelTransferViewModel`.

`CountryTrackerApplication` registers those seven modules. Feature packages do not have their own data modules.

### Scopes:
- Singletons: Database, DAO, and repositories, declared in `CoreDataModule`
- ViewModels: Declared in the presentation modules and injected via `koinViewModel()` or `viewModel()`

## Design Patterns

### 1. Repository Pattern
- Abstracts data sources from business logic
- Interface in domain, implementation in data
- Easy to swap data sources (Room → API → Mock)

### 2. Use Case Pattern
- Single-responsibility operations
- Encapsulates business rules
- Named with verb phrases (Get, Mark, Update)

### 3. MVVM Pattern
- Model: Domain models + Use cases
- View: Composable screens
- ViewModel: State management + event handling

### 4. Unidirectional Data Flow (UDF)
```
User Action → ViewModel → Use Case → Repository → Database
                ↓
            UI State
                ↓
            Recompose
```

## Data Flow Example

### Marking a Country as Visited:

1. **User taps "Mark as Visited"** (Presentation Layer)
   ```kotlin
   CountryDetailScreen: date confirmation -> onAction(CountryDetailAction.OnMarkAsVisited(date))
   ```

2. **ViewModel processes event** (Presentation Layer)
   ```kotlin
   CountryDetailViewModel: queues the write, then calls the use case in order
   ```

3. **Use case executes business logic** (Domain Layer)
   ```kotlin
   MarkCountryAsVisitedUseCase: validates and calls repository.markAsVisited(code, date)
   ```

4. **Repository updates data** (Data Layer)
   ```kotlin
   CountryRepositoryImpl: delegates to a conditional DAO statement and requires one row
   ```

5. **DAO persists to database** (Data Layer)
   ```kotlin
   CountryDao: Room saves to SQLite, guarded by the expected visited state
   ```

6. **Flow emits new data** (Data Layer)
   ```kotlin
   Database change → Flow<Country?> emits
   ```

7. **ViewModel collects and updates state** (Presentation Layer)
   ```kotlin
   StateFlow updates → UI recomposes
   ```

### Detail reads, writes and notes:

- The detail read has an explicit status: `Loading`, `Ready`, `NotFound` or `Unavailable`.
  A successful `null` is `NotFound`. An exception is `Unavailable` with Retry and Back, never a
  missing country. Retry starts a new read generation; a failure ends only that attempt.
- `error` on `CountryDetailState` is reserved for transient write failures. Read failures are
  persistent render states and are not dismissed by `OnClearError`.
- Accepted writes (visit creation, date edit, notes, rating, removal) are processed by a
  single FIFO consumer. Pending-write accounting keeps `isSaving` true until every accepted
  write finishes, and a failure does not cancel later writes.
- Notes are acknowledged explicitly (`NotesSaveState.Saving` then a terminal
  `Saved(requestId)`, `Failed(requestId, message)`, `Cancelled(requestId)` or
  `Rejected(requestId)`). Every terminal outcome carries the submission token, so the
  dialog keeps its draft open on failure and dismisses only for the acknowledgement of the
  current submission, and consecutive identical failures still release the editor's
  in-flight guard. A stale success cannot close a newly opened editor.
- The active notes submission token is tracked independently of its outcome. While a
  submission is active, a replay of the same token is idempotent and a different token is
  ignored: neither may replace `Saving`, emit a terminal outcome for the active token, or
  clear the token the eventual acknowledgement must match. Clearing the outcome does not
  unlock the editor while a submission is still active.

### Travel-record transfer (182a/182b)

- **Feature ownership.** `features/traveltransfer/domain` owns the pure exchange models,
  snapshot validation, `ImportPlanner`, `TransferError` and the `TravelRecordRepository`
  contract. Android document access, Room projections and orchestration live in
  `core/data/*`. The domain never sees an Android `Uri`, resolver, database row or
  serialization DTO; documents are addressed by an opaque `TravelDocument` location.
- **Strict exchange boundary.** `core/data/transfer/TravelExchangeCodec` performs strict
  UTF-8 decoding, a bounded structural pre-scan, one non-lenient JSON tree parse, recursive
  validation (including ignored members), a decoded-member/source-colon comparison that
  rejects duplicate names at every depth, and explicit primitive/record validation. DTO
  decoding is never used to decide whether input is trustworthy. Additional properties are
  ignored and can never update catalog metadata.
- **Koin registrations.** `CoreDataModule` registers the application-singleton
  `TravelWriteGate`, the SAF `TravelDocumentStore` and `TravelRecordRepositoryImpl` bound to
  `TravelRecordRepository`. The existing detail ViewModel binding receives the same gate.
- **Queue-level write gate.** A detail queue acquires one editing lease when its pending
  count goes 0→1 and releases it when drained, also from the consumer Job completion handler
  idempotently. Multiple queues may coexist. Import apply is granted only while no editing
  queue and no other import owns access. A notes save during import is answered with
  `NotesSaveState.Failed(submissionId, …)` before an active submission is established, so the
  draft and editor guard stay consistent; other edits use the existing error channel.
- **Back drains accepted writes.** Toolbar and system Back dispatch `OnBackRequested`; the
  destination leaves only through a `NavigateBack` event emitted when the queue is empty. A
  write failure cancels the pending navigation so its error stays visible, and a second Back
  after the failure leaves normally. This prevents `viewModelScope` cancellation from
  discarding buffered edits.
- **Visit date policy.** `VisitDate` is the single calendar policy: a visit date is any
  positive epoch instant, while the Material 3 picker offers only 1970-01-01 through
  2100-12-31 (UTC). Imported or stored values outside that window stay valid and are
  displayed in the dialog but replaced only by an explicit confirmation. New visits seed the
  picker with the user's local calendar day as UTC midnight, not the UTC day of the instant.
- **Transaction guarantees.** Apply checks catalog readiness outside the transaction, then
  re-reads and validates the complete snapshot inside one `CountryDatabase.withTransaction`,
  compares it structurally with the confirmed baseline, recomputes the deterministic plan
  and performs only guarded repository writes in code order. Exceptions escape the block so
  Room rolls back; translation to `TransferError` happens after rollback.
- **Picker registration and lifecycle recovery.** `TravelTransferHost` at the list destination owns the SAF launchers through `TravelPickerCoordinator`, outside pager pages, menus and dialogs. Each invocation registers an explicitly keyed `ActivityResultRegistry` callback (`travel-transfer-<kind>-<identity>`) with a unique identity. The identity is stable across recreation while the request is outstanding and is retired after any result, cancellation, abandonment or launch failure. Delivery retirement is posted until after AndroidX finishes dispatching, so the request-code mapping is removed; abandoned registrations stay in discard mode until a late result arrives, and the bounded abandoned set is retired with a synthetic cancellation when an identity is evicted. Callbacks are accepted only for the matching pending kind and identity, exactly once; stale and duplicate results are ignored. The host never relaunches a picker from restored state.
- **Saved-state policy.** `TravelTransferViewModel` stores only `Idle`, `AwaitingExportPicker(identity)`, `AwaitingImportPicker(identity)`, `Exporting`, `Applying`, or a bounded list of abandoned picker identities that still need a discard callback, in `SavedStateHandle`. Documents, URIs, JSON, notes, records, snapshots, previews and executable confirmations are never saved. `Exporting` is written before export work and `Applying` before confirmed apply work; both are cleared on a terminal outcome. On restore, `Exporting` warns that the external file may be incomplete, `Applying` is never replayed and asks the user to review current records, and a lost preview requires reselection.
- **Presentation workflow.** The MVI state machine runs `Idle → ExportWarning → AwaitingExportDocument → Exporting → Success/Failure` and `Idle → AwaitingImportDocument → ReadingImport → Preview (Merge default / Replace) → ConfirmReplace → Applying → Success/Failure`, with synchronous double-submit guards. The single-flight guard is generation-tokened and released before a ready state is published, so an Apply dispatched immediately after `Preview` is observed is never dropped and a late `finally` cannot clear a successor's guard. Sensitive in-memory payloads are dropped on abandon or completion. Dialogs are scrollable and width-bounded with labelled progress, polite live regions for results and errors, selectable radio rows and explicit destructive consequences. All text is localized in English and European Portuguese.
- **Test ownership.** JVM tests cover the codec adversarial matrix, planner matrix, snapshot validation, gate semantics, SAF adapter failures and #184 queue regressions; Robolectric tests use real in-memory Room for repository success, stale-preview and rollback behavior, plus ViewModel transitions, saved-state restoration, picker identity protocol with a fake registry, dialogs, menus, localization, semantics and constrained layouts. Instrumented tests own real-device transaction rollback (test-only `RAISE(ABORT)` trigger), export→remove→import round trips through a test-only provider and activity recreation during preview.

## Android Guidelines Implementation

### Edge-to-Edge Display
The app uses modern edge-to-edge rendering where content draws behind system bars:

```kotlin
// MainActivity.kt
enableEdgeToEdge()
```

With no explicit styles, AndroidX chooses light or dark system bar icons from the system theme, and keeps its older-API navigation bar contrast fallback. The activity reserves the status bar area and lets the themed root `Surface` provide the backing color, so the icons contrast with the actual surface instead of a fixed brand color. The green app bars remain below that area.

Screens handle the remaining `WindowInsets` so content doesn't overlap system bars or the keyboard:
- `WindowInsets.safeDrawing` - Applied by screen scaffolds for system bars and display cutouts
- `imePadding()` - Applied at the list scaffold boundary; Scaffold padding is then consumed so it is not added twice
- `WindowInsets.navigationBars` - Not added a second time inside scrollable content

`android:windowSoftInputMode="adjustResize"` on `MainActivity` supports IME inset delivery on older supported Android versions. Dialog windows own their own keyboard behavior.

### Process Death Handling
State is preserved across process death using:

1. **SavedStateHandle in ViewModels**:
   ```kotlin
   private val searchQuery = savedStateHandle.getStateFlow(KEY_SEARCH_QUERY, "")
   ```

2. **rememberSaveable in Composables**:
   ```kotlin
   var showDatePicker by rememberSaveable { mutableStateOf(false) }
   ```

### Adaptive Layouts
`WindowSizeClass` is provided via `CompositionLocal` for responsive design across three breakpoints:
- **Compact** (0-599dp): Phone - single column
- **Medium** (600-839dp): Tablet portrait / foldable - two-column grid
- **Expanded** (840dp+): Tablet landscape / desktop - three-column grid

The country-list screen uses `PrimaryTabRow` and `HorizontalPager` across widths.

```kotlin
val LocalWindowSizeClass = staticCompositionLocalOf<WindowSizeClass> { ... }

// In screens
val windowSizeClass = LocalWindowSizeClass.current
val columns = windowSizeClass.gridColumns()
```

#### Reusable Adaptive Components
- `AdaptiveScaffold` - Responsive scaffold with optional navigation rail for medium/expanded
- `ResponsiveCard` - Card with adaptive padding, corner radius, and elevation
- `AdaptiveGrid` - Switches between LazyColumn (compact) and LazyVerticalGrid (medium/expanded)
- `WindowSizeClassExt` - Extension functions for responsive padding, spacing, grid columns, and touch targets

#### Foldable Support
State is preserved across fold/unfold transitions via:
- `SavedStateHandle` in ViewModels for business state
- `rememberSaveable` in Composables for UI state (dialog visibility, tab selection)
- Keyed `LazyColumn`/`LazyVerticalGrid` items for stable recomposition

### Compose Previews

Selected UI components include `@Preview` annotations rendered at the three supported screen sizes (Phone 360dp, Foldable 700dp, Tablet 1100dp).

#### Preview Infrastructure (`core/designsystem/preview/`)
- **`@DevicePreviews`** - Multi-preview annotation generating Phone, Foldable, and Tablet previews
- **`@DeviceThemePreviews`** - Generates all device sizes in both light and dark themes
- **`PreviewWrapper`** - Composable that provides `CountryTrackerTheme` and `LocalWindowSizeClass` computed from preview dimensions
- **`PreviewData`** - Sample `CountryListItem` and `CountryDetailUi` instances plus `PreviewParameterProvider` implementations

#### Previewed Components
| Screen / Package | Components |
|------------------|------------|
| Design System | `ResponsiveCard`, `AdaptiveScaffold`, `AdaptiveGrid` |
| Country List | `StatsCard`, `StatItem`, `SearchBar`, `FilterChips`, `CountryListItem` (visited/unvisited/long name) |
| Country Detail | `HeroCard`, `VisitStatusCard`, `RatingCard`, `NotesCard` (with content/empty) |
| World Map | `WorldMapCanvas` |

## Benefits of This Architecture

### 1. Separation of Concerns
- Each layer has clear responsibility
- Changes in one layer don't affect others
- Easy to understand and maintain

### 2. Testability
- Domain layer is pure Kotlin (easy unit tests)
- Can mock repositories for ViewModel tests
- Can test use cases independently

### 3. Scalability
- Easy to add new features (create new feature folder)
- Easy to add new data sources (implement interface)
- Easy to add new business rules (new use cases)

### 4. Maintainability
- Feature-based structure makes navigation easy
- Clear boundaries between layers
- Consistent patterns throughout

### 5. Flexibility
- Can replace Room with API easily
- Can add caching layer without changing domain
- Can create multiplatform shared domain layer

## Testing Strategy

### Test Structure

```
app/src/test/kotlin/com/tecruz/countrytracker/     # Selected JVM tests and test helpers
├── core/
│   ├── data/
│   │   ├── database/
│   │   │   └── CountryFieldUpdatesTest.kt  # Real Room field-update regressions
│   │   └── repository/
│   │       ├── CountryRepositoryImplTest.kt
│   │       └── MapRepositoryImplTest.kt
│   ├── designsystem/component/
│   │   ├── AdaptiveGridTest.kt
│   │   ├── AdaptiveScaffoldTest.kt
│   │   └── ResponsiveCardTest.kt
│   ├── domain/
│   │   ├── DataErrorTest.kt
│   │   └── ResultExtensionsTest.kt
│   ├── navigation/
│   │   └── ScreenTest.kt
│   ├── presentation/
│   │   ├── DataErrorExtTest.kt
│   │   ├── MainViewModelTest.kt
│   │   └── UiTextTest.kt
│   └── util/
│       ├── DispatcherProviderTest.kt
│       └── WindowSizeClassExtTest.kt
├── features/
│   ├── countrylist/
│   │   ├── domain/
│   │   │   ├── GetAllCountriesUseCaseTest.kt
│   │   │   ├── GetCountryStatisticsUseCaseTest.kt
│   │   │   └── model/
│   │   │       ├── CountryListItemTest.kt
│   │   │       └── CountryStatisticsTest.kt
│   │   └── presentation/
│   │       ├── components/
│   │       │   └── worldmap/
│   │       │       └── WorldMapGeometryLoaderTest.kt
│   │       ├── CountryListScreenComposableTest.kt  # Composable UI tests (Robolectric)
│   │       ├── CountryListRowResponsiveTest.kt
│   │       ├── CountryListUiStateTest.kt
│   │       ├── CountryListViewModelTest.kt
│   │       └── MapAccessibilityTest.kt
│   └── countrydetail/
│       ├── domain/
│       │   ├── GetCountryByCodeUseCaseTest.kt
│       │   ├── MarkCountryAsVisitedUseCaseTest.kt
│       │   ├── MarkCountryAsUnvisitedUseCaseTest.kt
│       │   ├── UpdateCountryNotesUseCaseTest.kt
│       │   └── UpdateCountryRatingUseCaseTest.kt
│       └── presentation/
│           ├── CountryDetailUiStateTest.kt
│           ├── CountryDetailViewModelTest.kt
│           └── CountryDetailWriteQueueTest.kt
└── test/
    ├── KoinResetRule.kt
    └── KoinTestHelper.kt

app/src/androidTest/kotlin/com/tecruz/countrytracker/ # Selected instrumented tests
├── core/
│   ├── data/
│   │   ├── database/
│   │   │   └── CountryDaoTest.kt
│   │   └── datasource/
│   │       └── CountryDataLoaderInstrumentedTest.kt
│   └── designsystem/
│       ├── ThemeInstrumentedTest.kt
│       └── component/
│           ├── AdaptiveGridInstrumentedTest.kt
│           ├── AdaptiveScaffoldInstrumentedTest.kt
│           └── ResponsiveCardInstrumentedTest.kt
├── features/
│   ├── countrylist/
│   │   ├── data/
│   │   │   ├── datasource/
│   │   │   │   └── WorldMapPathDataTest.kt
│   │   │   ├── repository/
│   │   │   │   └── CountryListRepositoryIntegrationTest.kt
│   │   │   └── MapLoadFailureInstrumentedTest.kt
│   │   └── presentation/
│   │       ├── CountryListScreenCompactTest.kt
│   │       ├── CountryListScreenMediumTest.kt
│   │       ├── CountryListScreenStatesInstrumentedTest.kt
│   │       ├── WorldMapCanvasCompactTest.kt
│   │       ├── WorldMapCanvasPreviewTest.kt
│   │       └── WorldMapCanvasTabletTest.kt
│   └── countrydetail/
│       ├── data/repository/
│       │   └── CountryDetailRepositoryIntegrationTest.kt
│       └── presentation/
│           ├── components/
│           │   └── HeroCardInstrumentedTest.kt
│           ├── CountryDetailScreenCompactTest.kt
│           ├── CountryDetailScreenDialogsTest.kt  # Includes the expressive loading indicator
│           └── CountryDetailScreenTabletTest.kt
├── AdaptiveLayoutE2ETest.kt
├── CountryDetailScreenTest.kt
├── CountryListScreenTest.kt
├── CountryTrackerE2ETest.kt
├── FoldableTransitionTest.kt
├── OrientationChangeTest.kt
└── WorldMapColoringTest.kt
```

Instrumented tests use `androidx.test.runner.AndroidJUnitRunner`.

### Testing Libraries

<!-- versions:testing-libraries:start -->
| Library | Purpose |
|---------|---------|
| JUnit 4.13.2 | Unit test framework |
| MockK 1.14.13 | Mocking library |
| Turbine 1.2.1 | Flow testing |
| Coroutines Test 1.11.0 | Coroutine testing |
| Arch Core Testing 2.2.0 | Architecture component testing |
| Robolectric 4.18.1 (SDK 37) | JVM-based Android framework simulation |
| Compose UI Test (BOM 2026.12.00) | Compose UI testing |
| Room Testing 2.8.5 | Room in-memory database testing |
<!-- versions:testing-libraries:end -->

### Running Tests

```bash
# Documentation version script regression tests (Python 3.11+)
python3 -B -m unittest discover -s scripts/tests -p 'test_*.py' -v

# Unit tests
./gradlew testDebugUnitTest

# Instrumented tests (requires connected device or emulator)
./gradlew connectedDebugAndroidTest

# Unit test coverage (Kover - Compose-aware)
./gradlew koverHtmlReport

# Instrumented test coverage (JaCoCo)
./gradlew jacocoAndroidTestReport

# Combined coverage report (JaCoCo - unit + instrumented, requires device)
./gradlew jacocoCombinedReport
```

### Code Coverage

The project uses a hybrid coverage setup:

<!-- versions:coverage-tools:start -->
- **Kover 0.9.11** for unit test coverage (Compose-aware instrumentation, accurate for `@Composable` functions)
- **JaCoCo 0.8.14** for instrumented test coverage and combined reports
<!-- versions:coverage-tools:end -->

| Task | Engine | Scope |
|------|--------|-------|
| `koverHtmlReport` / `koverXmlReport` | Kover | Unit tests (Compose-aware) |
| `koverVerify` | Kover | Enforces the minimum line-coverage threshold |
| `jacocoAndroidTestReport` | JaCoCo | Instrumented tests only |
| `jacocoCombinedReport` | JaCoCo | Unit + instrumented (merged `.exec` + `.ec`) |

Both Kover and JaCoCo reports are uploaded to Codecov. Codecov merges them and picks the highest coverage per line, giving accurate numbers for Compose code (from Kover) alongside instrumented test coverage (from JaCoCo). Codecov is an additional signal; the local Gradle coverage gate is the mandatory one.

#### Coverage threshold

`koverVerify` enforces aggregate line coverage (`CoverageUnit.LINE`, `AggregationType.COVERED_PERCENTAGE`) with a fixed minimum of **65%**. The measured baseline after the exclusion cleanup was **67.59%** (1491 covered of 2206 lines), so the initial policy is the floor of the measurement minus two percentage points. The threshold is a fixed integer in `app/build.gradle.kts`; it is never recalculated from a CI run, because a dynamic value would let a regression lower the gate.

When coverage legitimately rises, raise the threshold in a separate, reviewed change. Passing coverage never compensates for a failing functional test.

#### Coverage exclusions and reports

Exclusions are limited to generated, test-only, or infrastructure code: Android resource and `BuildConfig` classes, Room-generated implementations (`*_Impl`), the `@Database`-annotated Room database class, test classes (`*Test*`), and preview-only infrastructure (`*.preview`, `@DevicePreviews`, `@DeviceThemePreviews`). JaCoCo applies the same generated, test and preview exclusions. Handwritten production packages (`model`, `navigation`, `dao`, `entity`, `theme`, `di`) are measured. The Hilt/Dagger exclusions were removed because the project uses Koin.

Report locations:

| Report | Path |
|--------|------|
| Kover XML / HTML | `app/build/reports/kover/report.xml` / `app/build/reports/kover/html/` |
| Instrumented JaCoCo XML / HTML | `app/build/reports/jacoco/jacocoAndroidTestReport/` |
| Combined JaCoCo | `app/build/reports/jacoco/jacocoCombinedReport/` |

#### Visual regression

<!-- versions:screenshot-tooling:start -->
Screenshot regression testing uses Roborazzi 1.84.0 (Gradle plugin plus the Compose artifact, both in the version catalog) on the existing Robolectric 4.18.1 (SDK 37), Compose UI testing and JUnit 4.13.2 stack.
<!-- versions:screenshot-tooling:end -->

`ScreenshotRegressionTest` pins SDK 37, density, fixed non-dynamic colours, the window size class and its data, and captures the country list at 360dp and 1100dp, the dark list, and the visited and unvisited detail screens. Nine cases have approved baselines, including the real world map, the notes dialog in short landscape, the import preview and the Replace confirmation. A new case stays skipped until its baseline is approved.

Recording writes candidates to `app/build/outputs/roborazzi/candidates/` and never to the golden path. Run the manual **Record Screenshots** workflow (`record-screenshots.yml`) on Linux (it uses JDK 21, matching unit-test verification), download the `screenshot-candidates` artifact, review it, and only then commit the approved images. Goldens are committed only after the owner approves them, and because Robolectric's native rendering differs between host operating systems they must be recorded on Linux CI. Cases without an approved baseline are skipped, but the approved baselines are declared explicitly: deleting one fails verification instead of silently dropping coverage. CI runs the unit tests with `-Proborazzi.test.verify=true` and uploads `app/build/outputs/roborazzi/` and `app/src/test/screenshots/` when the job fails. Record with `./gradlew recordRoborazziDebug` and verify with `./gradlew verifyRoborazziDebug`. Existing semantic Compose assertions remain in place and are not replaced by the screenshots.

### CI Pipeline

The GitHub Actions workflow (`.github/workflows/ci.yml`) separates fast JVM checks from the emulator jobs:

| Job | Description |
|-----|-------------|
| **Build & Unit Tests** | Runs on Temurin JDK 21: compiles debug APK, runs the offline release CI gate self-tests, runs JVM/Robolectric tests at SDK 37, generates Kover reports, runs `koverVerify`, and uploads unit coverage to Codecov |
| **Instrumented Tests** | Matrix of API 24 (`default`, fresh cold boot, no coverage) and API 37.0 (`google_apis`, cached AVD, JaCoCo coverage). Both run the complete applicable instrumented suite; the target entry uploads coverage to Codecov |
| **Android Lint** | Static analysis via blocking `lintDebug` against `app/lint-baseline.xml` |
| **Detekt Analysis** | Kotlin static analysis with `maxIssues: 0` |
| **Code Formatting** | Checks formatting via Spotless |
| **Documentation Versions** | On non-Dependabot pull requests, checks that README and this file match the version catalog |

The API 24 matrix entry creates a fresh Pixel AVD with snapshots disabled (`force-avd-creation: true` and `-no-snapshot`) and never reuses or generates the AVD cache. The API 37.0 entry keeps its cached AVD and snapshot-based boot and produces JaCoCo coverage. Both entries execute the complete applicable instrumented suite through `scripts/ci/run-instrumented.sh` with an explicit `INSTRUMENTED_API_LEVEL`. The debug and androidTest APKs are assembled before the emulator starts, so the wrapper's watchdog covers installation and tests rather than a cold compile. Before running tests, the wrapper waits for adb to report the device, Android to report `sys.boot_completed=1` and the package manager to answer (`scripts/ci/wait-for-emulator.sh`), with every probe bounded by a shared deadline. Each inner invocation runs under one absolute Gradle deadline covering its attempts (20 minutes by default; 12 minutes per invocation on API 24, where the outer wrapper may retry once on the warm emulator only when the inner classifier explicitly authorizes it for an unambiguous pre-test connected installation stall with no conflicting failure evidence; a timeout after test start, during result verification, or with conflicting evidence is not retried), with a 30-second forced-termination grace period, a 120-second AGP APK-installer timeout and a single retry allowed only for an explicit connected-test installer failure observed before any test execution marker. The logcat buffer is cleared before each attempt, and bounded, namespace-aware connected XML inspection (including aggregate suite counts and non-regular files) plus execution-marker, instrumentation-progress, test-summary and assertion checks across Gradle output, the streamed logcat and the diagnostic snapshot veto unsafe retries; the retry minimum is enforced again immediately before attempt 2 launches, returning the first failure status when it is insufficient. A background stall monitor runs beside the logcat capture: after five minutes without new `TestRunner` or Gradle-log progress, it makes one bounded, best-effort capture under `stall-dump/` (SIGQUIT via `run-as`, ANR trace read via `run-as` and then `su 0` on debuggable images, dumpsys independent of SIGQUIT) without affecting the wrapper's exit status, and its whole process group is stopped and reaped with the capture. It covers both a started test with no matching finish/failure and the pre-test installation stall where no test has started. The wrapper verifies the result XML once inside the runner after a successful Gradle invocation, under a bounded verification timeout whose expiry is a terminal verification failure. For failures that occur after the runner script starts, it collects diagnostics (emulator version, adb state, streamed and snapshot logcat, kernel messages, disk, memory, Gradle log, last test markers and partial XML) under an outer timeout into `instrumented-diagnostics-api-<level>`, retained for 7 days, with the first failure preserved under `attempt-1/` for an inner retry and under the sibling `instrumented-diagnostics-attempt-1/` for an outer retry; if the emulator fails to start before the script runs, no diagnostics artifact may exist. The 35-minute API 24 and 45-minute API 37.0 job timeouts leave room for setup, teardown and diagnostics. See [`docs/ci-instrumentation.md`](docs/ci-instrumentation.md) for the full policy.

The **Release Validation** job runs on pull requests targeting `main`/`master` and on pushes to `main`/`master`, after build, lint, detekt, spotless and the whole instrumented matrix pass. It runs `lintRelease assembleRelease bundleRelease`, checks the APK/AAB/mapping outputs, validates the unsigned AAB with pinned bundletool (including manifest package, base DEX and unsigned status), installs a debug-signed universal APK derived from the AAB on an API 37.0 emulator, and runs `scripts/ci/release-smoke.py`. The smoke script checks startup, Koin/Room initialization, the country list and detail navigation, back navigation and the map statistics. Unsigned APK and AAB artifacts are retained only for successful pushes to `main`/`master`; pull requests get diagnostic reports only.

The separate `.github/workflows/release.yml` workflow handles manual and release-tag signing. A read-only preflight requires successful default-branch push CI for the exact release commit, including both instrumented matrix entries and Release Validation. Documentation Versions is conditional and may be skipped on pushes. Missing or cancelled evidence blocks signing. Only after preflight succeeds does the protected `release` job check out the verified SHA, build the signed AAB, verify its signature and upload-certificate fingerprint, and upload the bundle, checksum and matching R8 mapping. Play publication remains owner-controlled. See the [release runbook](docs/release.md).

`app/lint-baseline.xml` records reviewed pre-existing lint findings. CI never regenerates it. Maintainers refresh it with `./gradlew :app:updateLintBaseline` only for confirmed pre-existing findings, review the resulting diff, and remove entries as the underlying issues are fixed. New code must not be added to the baseline.

## Naming Conventions

### Packages:
- Lowercase, no underscores
- Feature-based in presentation layer

### Classes:
- **Entities**: `CountryEntity`
- **Models**: `Country`
- **Use Cases**: `VerbNounUseCase` (e.g., `GetAllCountriesUseCase`)
- **ViewModels**: `FeatureViewModel` (e.g., `CountryListViewModel`)
- **Screens**: `FeatureScreen` (e.g., `CountryListScreen`)

### Files:
- One class per file
- File name matches class name

## Key Technologies

<!-- versions:key-technologies:start -->
| Technology | Version | Purpose |
|------------|---------|---------|
| Kotlin | 2.5.0 | Primary language |
| Jetpack Compose (BOM) | 2026.12.00 | Declarative UI framework |
| Material 3 Expressive | 1.5.0-rc01 (declared pin) | Design system |
| Material 3 Adaptive | 1.3.0 | Responsive layouts for all screen sizes |
| Room | 2.8.5 | Local SQLite database |
| Koin | 4.2.2 | Dependency injection |
| Coroutines | 1.11.0 | Asynchronous operations |
| Flow | (with Coroutines) | Reactive data streams |
| Navigation Compose | 2.10.2 | Screen navigation |
| Splash Screen | 1.2.0 | Native splash screen API |
| SavedStateHandle | (with Lifecycle 2.11.0) | Process death survival |
<!-- versions:key-technologies:end -->

## Future Enhancements

### Potential Additions:
1. **Remote Data Source**
   - Add API module in data layer
   - Implement RemoteDataSource
   - Update repository to handle both local and remote

2. **Caching Strategy**
   - Add cache layer between repository and data sources
   - Implement cache invalidation logic

3. **Offline-First**
   - Repository checks local first
   - Syncs with remote when online
   - Handles conflicts

4. **Multiplatform**
   - Extract domain layer to shared module
   - Platform-specific data and presentation layers

5. **Analytics**
   - Add analytics use cases in domain
   - Inject analytics service in data layer

6. **Testing**
   - Expand UI test coverage with Compose Testing
   - Extend the approved Roborazzi screenshot goldens beyond the current nine (remaining adaptive, error and removal states)

## Code Style Guidelines

- Use explicit types for public APIs
- Prefer immutability (val over var, data classes)
- Use meaningful names (no abbreviations)
- Keep functions small and focused
- Document complex logic with comments
- Follow Kotlin coding conventions

---

This architecture provides a solid foundation for a scalable, maintainable, and testable Android application following industry best practices.
