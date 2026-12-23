# Data protection, backup and catalog policy

This document records how Country Tracker stores personal travel records, how Android backup
and device transfer are configured, how the Room schema and bundled catalog are updated, and
what remains unverified. It accompanies the implementation in issue #136.

## 1. Data stored locally

| Item | Value |
|---|---|
| Database | Room, application-private SQLite file named `country_database` |
| Schema version | 1 |
| Stable primary key | Country code (`code`) |
| Catalog-owned fields | `code`, `name`, `region`, `flagEmoji` |
| Personal fields | `visited` (default `false`), `visitedDate` (default `null`), `notes` (default `""`), `rating` (default `0`) |

The database lives in the application's private storage directory. Protection relies on the
Android application sandbox and platform storage protection. The current Room configuration
does **not** implement application-level database encryption.

Personal values are never written to logs. A failed write is logged by operation type and
exception class only; notes, ratings and visit dates are not interpolated into log messages.

## 2. Backup and restore policy

Personal records are intentionally kept local to the device. Android backup and device
transfer are excluded for the database, shared preferences and files.

| Android version | Applicable rules | Intended behavior |
|---|---|---|
| Android 7–11 (API 24–30) | `backup_rules.xml` | Exclude the Room database, WAL, SHM and journal files from framework backup and restore, including transfers that honour legacy rules |
| Android 12+ (API 31+) | `data_extraction_rules.xml` | Exclude the database, preferences and files from both cloud backup and device transfer |

`android:allowBackup` remains `true`; the explicit XML exclusions control the relevant storage
domains. The legacy rules exclude `country_database` and its SQLite sidecars
(`-wal`, `-shm`, `-journal`). The modern rules exclude the whole database domain, which also
protects future database files.

Expected behavior:

- **Uninstall or clear application data:** personal records are removed with the application's
  private storage.
- **Device replacement:** records are not transferred by backup or device-to-device transfer.
  They can be moved deliberately through the in-app export/import workflow described in
  section 8: export from the old device, keep the file somewhere trusted, install the app on
  the new device and import it there.
- **Previously created backups:** older releases may already have produced backups. Changing
  the rules does not prove that historic copies were erased.
- **OEM-specific transfer tools:** behavior varies by manufacturer and requires device
  validation.

## 3. Visit removal

Confirming removal in the country detail screen clears:

- visit status (`visited = false`),
- visit date (`visitedDate = null`),
- notes (`notes = ""`),
- rating (`rating = 0`).

The country catalog record remains available for future visits. This is logical deletion of
the personal fields; it is not a promise of forensic secure erasure from SQLite pages or
backup media.

## 4. Room schema migrations

- The exported schema `app/schemas/com.tecruz.countrytracker.core.data.database.CountryDatabase/1.json`
  is committed and must be preserved permanently.
- Increment `@Database.version` only for an actual schema change.
- Commit every newly exported schema.
- Prefer `@AutoMigration` for supported, unambiguous changes.
- Use explicit `Migration` implementations for data transformations, code changes, table
  restructuring or ambiguous operations, and register them on the production database builder.
- Test every supported upgrade path with `MigrationTestHelper.runMigrationsAndValidate()`.
- Assert personal-data preservation independently of Room's schema validation.
- Never introduce destructive migration or destructive downgrade fallback.

Unsupported schema transitions must fail without deleting or recreating the database. A
downgrade, or an upgrade with no registered migration, requires a compatible application build
or a reviewed migration; it must never silently clear data.

`CountryDatabaseMigrationTest` currently creates a real v1 database from the committed schema,
inserts personal data, reopens it with the production configuration and verifies preservation.
A genuine v1→v2 migration can only be tested once v2 exists.

## 5. Catalog updates

`countries_metadata.json` is applied on every database open by
`CountryCatalogSynchronizer`:

1. The incoming catalog is validated (non-empty, unique two-letter uppercase codes, non-blank
   name, region and flag).
2. A SQLite transaction starts.
3. Missing rows are inserted with `INSERT OR IGNORE` and explicit personal defaults
   (`visited = 0`, `visitedDate = NULL`, `notes = ''`, `rating = 0`).
4. Existing rows receive an `UPDATE` restricted to `name`, `region` and `flagEmoji`, and only
   when at least one of those values changed.
5. The transaction commits after the whole catalog succeeds, or rolls back on failure.

Personal columns are initialized for new rows and never modified on existing rows. Rows for
country codes missing from a new catalog are retained, including their personal data. Renames,
mergers or removals therefore require an explicit, reviewed mapping or migration. Updating
`countries_metadata.json` does not require a Room schema version increment unless the database
structure also changes.

An empty or invalid catalog is a no-op: no row is mutated, so existing data survives a bad asset
load. `CountryCatalogInitializer` records the synchronization outcome per database instance:

- An existing database with usable persisted rows stays available even when the refresh is
  invalid or its transaction fails. Previously stored countries, visits, dates, notes and
  ratings remain visible and unchanged.
- A fresh database whose catalog cannot be read, validated or committed reports a recoverable
  error instead of an empty successful list.
- An explicit Retry re-reads the asset and reattempts synchronization against the same open
  database, without restarting the application or recreating the database.
- A readiness check that throws (for example when the database cannot be opened) is presented
  as the same recoverable catalog error; Retry starts a new attempt instead of terminating
  the screen.
- A failed transaction rolls back, so personal data is never partially overwritten.

The raw `SELECT EXISTS(SELECT 1 FROM countries LIMIT 1)` check decides whether persisted rows
are actually usable; a preference flag or a presumed prior installation is not enough.

## 6. Geographic coverage and statistics

The bundled catalog currently contains 245 country and territory entries across six region
labels. It is an application-specific catalog, not a verified list of all sovereign states or
territories worldwide.

| Measurement | Value |
|---|---:|
| Metadata entries | 245 |
| Map path entries | 243 |
| Codes shared between both assets | 243 |
| Metadata only | `GI` (Gibraltar), `UM` (U.S. Outlying Islands) |
| Map only | none |

Every map entry has at least one fillable ring, and interior rings are preserved: Lesotho is a
hole in South Africa's outline rather than being painted over. A visited country with no
outline (or no fillable geometry) remains trackable and is announced separately from visible
map highlights.

| Region | Entries |
|---|---:|
| Africa | 58 |
| Asia | 54 |
| Europe | 52 |
| North America | 41 |
| Oceania | 26 |
| South America | 14 |

A fresh installation has a statistics denominator of 245. An upgraded database may retain
historical rows that are no longer in the catalog, producing a higher denominator. Percentages
are rounded to the nearest integer, but 0% and 100% are reserved for their actual boundaries:
a partial count is clamped to 1–99%, so 1 of 245 reads 1% and 244 of 245 reads 99%.

## 7. Data provenance and licensing

| Asset | Purpose | Upstream source | License | Status |
|---|---|---|---|---|
| `countries_metadata.json` | Names, regions and flags | Names: Unicode CLDR; continents: project grouping; flags: Unicode emoji characters | Unicode License v3 for names (see `NOTICE`); project grouping under Apache-2.0 | Cleared with attribution |
| `world_map_paths.json` | Geographic SVG paths | Natural Earth 50m map units | Public domain (regenerated by `scripts/generate_world_map.py`) | Cleared |

The 2026-12-17 regeneration used Natural Earth Vector `v5.1.2`, release-tagged file
`https://raw.githubusercontent.com/nvkelso/natural-earth-vector/v5.1.2/geojson/ne_50m_admin_0_map_units.geojson`
(downloaded 2026-12-17, SHA-256
`B8D421ACA6E9E08E8CDF09CC26AF111CC3E0DEBA4FE915611D58ADE71E8A4DB0`), projected to the
1008x651 viewport, split at the antimeridian, simplified adaptively per ring, and retaining every
exterior and interior ring. The digest applies to the raw GeoJSON file, not a ZIP archive;
`scripts/generate_world_map.py` verifies it before any transformation.

Follow-up information required before redistribution can be considered verified:

- Original source URL and publisher.
- Dataset version or retrieval date.
- Redistribution rights.
- Attribution requirements.
- Transformations performed.
- Geographic conventions and disputed territories.

The README's educational-purpose statement does not establish redistribution rights for these
assets.

## 8. Manual export and import

Travel records can be exported and imported by the user through Android's Storage Access
Framework (SAF). The feature is free, offline and account-free, and it requests no storage,
media or internet permission. Android backup stays excluded (section 2).

The entry point is the overflow menu in the country-list top app bar, available on both the
Countries and Map tabs. It is enabled only while the catalog and country list are ready.
**Export travel records** first shows a privacy warning and then opens the system document
creator with `application/json` and the suggested name `country-tracker-yyyy-MM-dd.json`
(local date, ASCII digits). **Import travel records** opens the system document picker for
`application/json`, `text/json`, `text/plain` and `application/octet-stream`; file contents are
authoritative. The app never persists URI permissions, never resolves filesystem paths and
never copies records into cache files.

Only one picker request is outstanding at a time. Each invocation has a unique registration
identity that is stable across recreation while it is outstanding and retired after a result,
cancellation, abandonment or launch failure. A stale or duplicate callback is ignored. A
missing picker Activity is reported as a recoverable error.

The workflow is:

1. Export warning → destination picker → writing → success or failure.
2. Source picker → reading and validation → preview (Merge by default, Replace optional) →
   apply → success or failure.
3. Replace adds a second confirmation with the actual overwrite and removal counts.

Cancel, Back, dismissal or picker cancellation before apply leave personal data unchanged.
Only apply takes exclusive write access. The saved-state markers are non-sensitive
phase information only (`Idle`, awaiting picker identity, at most one abandoned picker
identity that still needs a discard callback, `Exporting`, `Applying`). Documents,
URIs, records, notes and executable confirmations are never saved. After process death an
outstanding picker may accept a matching restored result once; a restored `Exporting` marker
warns that the external document may be incomplete; a restored `Applying` marker is never
replayed and asks the user to review current records; a lost preview requires reselecting the
file. The app never relaunches a picker or reapplies a file automatically.

### 8.1 v1 exchange format

| Property | Contract |
|---|---|
| Encoding | Strict UTF-8; exports contain no BOM |
| Media type | `application/json` |
| File extension | `.json` |
| Suggested filename | `country-tracker-yyyy-MM-dd.json` |
| Format identifier | `com.tecruz.countrytracker.travel-records` |
| Version | Integer `1` |
| Document limit | 3,145,728 bytes (3 MiB) |
| Record limit | 676 |
| Nesting limit | 16 object/array levels |
| Structural budget | 16,384 punctuation tokens outside strings |
| Record ordering | Ascending country code on export |
| Dates | Exact positive epoch milliseconds |

```json
{
  "format": "com.tecruz.countrytracker.travel-records",
  "version": 1,
  "exportedAt": 1797465600000,
  "records": [
    {
      "code": "JP",
      "visited": true,
      "visitedDate": 1704067200000,
      "notes": "Tokyo 🌸\n京都 — wonderful trip!",
      "rating": 5
    },
    {
      "code": "PT",
      "visited": true,
      "visitedDate": 1735689600000,
      "notes": "Lisboa e São Miguel 🇵🇹",
      "rating": 0
    }
  ]
}
```

| Field | Type | Validation |
|---|---|---|
| `format` | String | Exact identifier |
| `version` | Integer | Exactly `1` |
| `exportedAt` | Integer | Positive `Long` |
| `records` | Array | 0–676 objects |
| `code` | String | Exact `[A-Z]{2}`, unique |
| `visited` | Boolean | Literal `true` |
| `visitedDate` | Integer | Positive `Long` |
| `notes` | String | Valid Unicode, 0–500 UTF-16 code units |
| `rating` | Integer | 0–5 |

All fields are mandatory. There are no decoding defaults, null substitutions, coercions or
normalizations. Only persisted visited countries are exported, independent of search, filters,
map coverage or the selected tab; saved empty notes, rating zero and exact timestamps are
included. Unvisited catalog entries, country names, flags, regions, map data, UI state, unsaved
drafts, device identifiers and application-version metadata are not exported.

Additional well-formed properties are ignored after validation and never update catalog
metadata. A future incompatible change requires a new version.

### 8.2 Validation

Import reads at most the document limit plus one byte and rejects anything larger. It then:

1. Decodes strict UTF-8, rejecting malformed and unmappable input.
2. Runs a bounded structural pre-scan tracking strings, escapes, nesting and structural
   punctuation; raw control characters, invalid escapes and excessive complexity are rejected
   before a tree is built.
3. Parses one complete JSON document with non-lenient syntax: no comments, trailing commas,
   special floating-point values, coercion or trailing content.
4. Recursively validates the decoded tree, including ignored properties. Every decoded object
   member is counted and compared with the source colon count, which rejects duplicate member
   names at every depth, including escaped equivalents, before decoded values are trusted.
5. Rejects unpaired UTF-16 surrogates in keys and string values, and validates every unquoted
   primitive as `true`, `false`, `null` or a syntactically valid JSON number.
6. Validates the format identifier and version before interpreting v1 record semantics.
   Unsupported versions are reported distinctly regardless of member order.
7. Validates every required property and record with explicit type checks: quoted numbers and
   booleans are rejected; integer fields require unquoted base-10 tokens without fractions,
   exponents, leading zeroes or overflow; notes and ratings are range-checked with the same
   semantics as the domain.
8. Rejects duplicate country codes, including unknown codes.

A malformed record invalidates the entire document. File validation completes before the
database snapshot is read, and no personal data changes before a complete plan is confirmed.

The complete persisted snapshot is also validated for export, preview and apply. Every row must
have a valid catalog code; visited rows need a positive date, valid notes and a rating in range;
unvisited rows must have a null date, empty notes and rating zero. Inconsistent rows block the
operation instead of being discarded or overwritten. A usable catalog with zero visited
countries is distinct from an unavailable or unexpectedly empty catalog.

### 8.2.1 Merge and Replace

Merge is the default. Replace is destructive and requires a second explicit confirmation.

| Local | Imported | Merge | Replace |
|---|---|---|---|
| Unvisited | Visited | Add | Add |
| Visited | Identical | Unchanged | Unchanged |
| Visited | Different personal values | Keep local | Overwrite |
| Visited | Absent | Keep local | Remove |
| Unvisited | Absent | Unchanged | Unchanged |
| Unknown code | Valid visit | Skip and report | Disable Replace |

A conflict is a difference in date, notes or rating for a country visited both locally and in
the file. Merge never guesses per-field preferences. Under Replace, empty notes and rating zero
are intentional values.

Codes resolve against the persisted catalog, including historical rows and `XK`; platform ISO
lists and map geometry are not authoritative. Unknown countries are never inserted, and
malformed unknown records reject the file. Replace is disabled whenever any imported country is
unknown or the file has an empty records array. Applying is disabled when there are no
recognized records or no operations for the selected mode. Replace remains selectable when
Merge would make no changes but Replace would overwrite or remove records. Repeating the same
successful import is idempotent.

### 8.3 Atomicity and interruption

Apply acquires exclusive import access against the shared write gate, checks catalog readiness,
and then enters one Room transaction. Inside it the complete current snapshot is re-read and
validated, the retained records and baseline are revalidated from defensive snapshots, and the
baseline is compared structurally with the confirmed one. The deterministic plan is recomputed
from those validated records and the confirmed mode. Any changed personal value or known-code
membership aborts with a stale-preview result. Writes use the existing guarded repository
operations in stable code order and update only changed fields.

Failures escape the transaction block, so Room rolls back every write; they are translated to a
domain failure only afterwards. A successful commit is never reported as a normal failure.
Dismissal is disabled while apply runs, and a repeated confirmation cannot start a second apply.

Cancel, Back, dismissal or picker cancellation before apply leave personal data unchanged. If
completion cannot be established (for example the process dies during apply), the application
never replays the file automatically and the user must review the current records before
retrying. An interrupted export may leave an empty or incomplete external document; retry with
a fresh destination. Provider documents are never deleted automatically.

Document reads and writes carry a one-minute timeout and run interruptibly: cancelling or
timing out a stalled provider interrupts its worker thread instead of retaining it. A provider
that ignores interruption can still outlive the bound, in which case the failure is reported
once the call returns; the workflow itself can already be abandoned from the dialog. Export and
import-read progress can be cancelled; the apply transaction cannot, because it may already be
committing.

### 8.4 Privacy, retention and recovery

Exported files contain visit dates, notes and ratings in plaintext JSON. They are not
encrypted. Anyone with access to the file can read it, and a cloud-backed document provider may
upload it to its servers. Deleting visits, clearing application data or uninstalling the app
does not delete external copies; delete unwanted documents separately. The app keeps only
temporary SAF URI grants, does not persist URI permissions and does not copy records into cache
files. Validated records stay in memory only until cancellation or apply.

Device-replacement recovery: export on the old device, keep the file somewhere trusted, install
the app on the new device and import it there. Merge adds the file's visits while keeping
existing local ones; Replace makes local visits match the file. Keep the exported file until
the new device has been verified, then delete extra copies.

### 8.5 Verification procedure

The codec, planner, ViewModel state machine, picker identity protocol, dialogs and localization
are covered by JVM/Robolectric tests. Instrumented tests cover the real provider round trip and
activity recreation during preview. The following end-to-end checks still require a device or
emulator:

1. Export to a local Downloads document and confirm the JSON contains only the fields above.
2. Import the same file into the same installation; Merge must be a no-op and Replace must be
   disabled or a no-op.
3. Remove one visit, import again with Merge and verify it is restored exactly.
4. Change a date, notes and rating, import with Replace and verify exact overwrite and removal.
5. Try a malformed file, an unsupported version, a duplicate code and an oversized document;
   verify none changes personal data.
6. Rotate or kill the process during selection, preview and apply; verify nothing is applied
   automatically and the app reports the interrupted state.
7. Cancel both pickers, the preview and the destructive confirmation; verify no data changes.
8. Verify the list, visited-only filter, statistics, map highlights, accessible map list and
   country detail refresh after a successful import while tab, search and filters are kept.
9. Check Portuguese, TalkBack, large text and short-landscape layouts; verify diagnostic logs
   contain no personal content.
10. Confirm an exported file survives local visit deletion, app-data clearing and uninstall.


## 9. Backup verification procedure

Automated XML assertions cannot prove that a backup transport honours the exclusions. Run the
following against disposable test installations.

| Environment | Scenario | Expected result |
|---|---|---|
| API 30 emulator | Legacy backup and restore | Personal records excluded |
| API 34+ emulator/device | Modern cloud backup and restore | Personal records excluded |
| API 31+ source and destination devices | Device-to-device transfer | Personal records excluded |
| Existing v1 installation | Standard application upgrade | Personal records retained |

Procedure:

1. Install the debug APK on a clean test device.
2. Mark at least two countries visited.
3. Set recognizable synthetic data: distinct visit dates, unique notes and nonzero ratings.
4. Restart the app and verify the values persist locally.
5. Inspect the backup transport:
   ```bash
   adb shell bmgr enabled
   adb shell bmgr list transports
   adb shell bmgr list sets
   ```
6. Request a backup:
   ```bash
   adb shell bmgr backupnow com.tecruz.countrytracker
   ```
7. Inspect transport logs and confirm the transport actually performed an operation (use a
   positive control if necessary).
8. Record the restore set or backup token.
9. Clear or reinstall the disposable app without carrying over its local database.
10. Attempt a restore:
    ```bash
    adb shell bmgr restore <TOKEN> com.tecruz.countrytracker
    ```
11. Verify the catalog is present and the previously visited countries are unvisited with null
    dates, empty notes and zero ratings. No unique test notes may be recovered.
12. Repeat the transfer scenario through the supported device-transfer workflow.

A failed backup command, an unavailable restore set or a disabled backup service is not by
itself evidence that the exclusions work. Record transport-specific evidence. Separately verify
an ordinary APK upgrade on an existing installation and confirm the same personal records
survive.

### Evidence table

| Date | Environment | Scenario | Transport | Result | Evidence/notes |
|---|---|---|---|---|---|
| 2026-12-23 | Huawei JSN-L21, Android 10 (API 29), non-rooted, pt-PT | Legacy backup exclusion with A/B/A positive control | `adb backup` full-backup path | Excluded | Exclusions active: 894 B archive containing only `_manifest`. Control with the rules removed: 8,340 B archive containing `country_database` (36,864 B), `-shm` and `-wal`. Rules restored: 894 B again. `bmgr backupnow` was rejected by both the Google and local transports, so no restore round trip was possible. Recorded on issue #136. |
| 2026-12-23 | API 36 x86_64 Play Store emulator, pt-PT | Standard application upgrade (versionCode 1 to 2) | `adb install -r` with the same debug signing identity | Retained | JP and PT visits with Unicode and multiline notes, exact dates and ratings survived, verified both in the Room database (integrity ok, schema v1) and in the visited-only list. Recorded on issue #136. |
| 2026-12-23 | API 36 x86_64 Play Store emulator | Modern backup exclusion with positive control | `bmgr backupnow` and `bmgr restore` on the local transport | Excluded | Control with the extraction rules emptied: the package backed up 73,216 B and a restore after `pm clear` brought back the JP/PT records exactly (restore round trip). With the real rules: the full-data pass measured `/data/data/com.tecruz.countrytracker` at 0 B and the transport rejected the empty package, so no new restore set was created. Recorded on issue #136. |
| 2026-12-23 | Huawei JSN-L21, Android 10 (API 29), non-rooted, pt-PT | Standard application upgrade (versionCode 1 to 2) on physical hardware | `adb install -r` with the same debug signing identity | Retained | The same synthetic JP/PT records (Unicode and multiline notes, exact dates and ratings) survived a versionCode 1 to 2 upgrade on the physical device, verified in the Room database. A re-run of the legacy `adb backup` check against the then-current build was inconclusive: the on-device confirmation was accepted but no archive bytes were streamed, so the earlier A/B/A evidence above remains the legacy proof. Recorded on issue #136. |
