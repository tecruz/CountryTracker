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
- **Device replacement:** records are not transferred by backup or device-to-device transfer and
  must be re-entered.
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
| Map path entries | 246 |
| Codes shared between both assets | 244 |
| Metadata only | `UM` (U.S. Minor Outlying Islands) |
| Map only | `GO`, `JU` |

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
are rounded to the nearest integer (`visited * 100 / total`, using `roundToInt`).

## 7. Data provenance and licensing

| Asset | Purpose | Upstream source | License | Status |
|---|---|---|---|---|
| `countries_metadata.json` | Names, regions and flags | Unverified | Unverified | Owner review required |
| `world_map_paths.json` | Geographic SVG paths | Unverified | Unverified | Owner review required |

Follow-up information required before redistribution can be considered verified:

- Original source URL and publisher.
- Dataset version or retrieval date.
- Redistribution rights.
- Attribution requirements.
- Transformations performed.
- Geographic conventions and disputed territories.

The README's educational-purpose statement does not establish redistribution rights for these
assets.

## 8. Manual export/import

Manual export and import are explicitly deferred to a later phase. A future issue should
define user-controlled export/import, file-format versioning, validation, conflict resolution
and protection of exported notes. Until then there is no supported application-level recovery
mechanism for lost local records.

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
| _Pending_ | | | | | |
