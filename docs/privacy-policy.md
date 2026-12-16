# Country Tracker Privacy Policy

> **DRAFT — Pending responsible owner approval.**
> Not approved for publication or Google Play submission.

Effective date: [OWNER TO CONFIRM]
Developer: [OWNER TO CONFIRM]
Support contact: [SUPPORT EMAIL TO BE PROVIDED]
Public policy URL: [APPROVED HTTPS URL REQUIRED]

Country Tracker is an Android application for keeping a personal record of the countries you have visited. This policy explains what the app stores, why it stores it, where it is kept, and how you can remove it.

## 1. Information the app stores

Country Tracker stores the following information on your device:

- **Visited countries** — the countries you mark as visited.
- **Visit dates** — the date saved when you mark a country as visited. Marking or editing a visit requires a selected date; the picker initially defaults to today for a new visit, or to the saved date when editing.
- **Personal notes** — free-form text you write for a country, up to 500 characters.
- **Country ratings** — an optional rating from one to five stars. A value of zero means “Not rated”.
- **Search and filter state** — the search text, selected region, and "visited only" filter used to restore the screen during the current session.
- **Screen state** — the selected tab, whether the map’s country list is expanded, the country currently open, and which dialogs are showing. Unsaved note text may also be restored when Android recreates the screen. Only selecting **Save** updates the saved note.
- **Export and import documents** — when you choose **Export travel records**, you create a JSON file containing your saved visits, dates, notes and ratings. When you import, the app reads a file you select. These files are created and kept only where you choose, through the Android document picker.

The app also includes built-in country information (country code, name, region, and flag emoji) and world-map shapes. This bundled reference data is shipped with the app; it is not information you provide.

The current implementation does not require an account and does not request or access the device's GPS location. Travel history is recorded manually by you; it is not collected from device sensors.

## 2. How information is used

The information is used to:

- show visit status on the world map and in its accessible country list;
- show travel statistics such as visited count, total count, and completion percentage;
- save and display your visit dates, notes, and ratings;
- search and filter the country list;
- restore the current screen or session after the app is recreated.

## 3. Storage and transmission

In the reviewed implementation, your travel records are stored locally in an on-device database (AndroidX Room, backed by SQLite) inside the app's private storage area. No application-operated server or backend was identified, and the app does not contain an account or sync feature.

You can optionally export your saved records to a document you choose and import a document later. This transfer is started only by you through Android's Storage Access Framework. The app does not choose the destination or upload the file itself; a storage provider you select (for example a cloud drive) may store or upload it under its own terms. Imported records are read from the selected document and, after a preview and your confirmation, written to the local database.

The reviewed application does not perform network requests of its own. The `INTERNET` permission was removed after review because no app code or shipped library required it. See `docs/play-data-safety.md` for the technical audit.

The app writes local diagnostic messages to the Android system log when an error occurs (for example, when a bundled file cannot be read). These messages stay on the device and are not sent anywhere by the app.

Android itself may copy app data for backup or device transfer. That behavior is controlled by the operating system and your device settings, as described below.

## 4. Backups and device transfers

Android can back up app data and transfer it to a new device, depending on your Android version, your backup settings, and your device manufacturer's configuration.

The app allows Android backup but declares explicit exclusions:

- On Android 7–11, the app excludes its travel database and associated files, shared preferences, and app files from system backup and transfers that follow these rules.
- On Android 12 and later, the app excludes its database, shared preferences, and app files from both cloud backup and device transfer.

These rules are intended to prevent your travel records from being backed up or transferred. If the rules are followed, you will need to move your records deliberately with the export/import feature on a replacement device. Actual behavior has not been verified across backup services and device manufacturers’ transfer tools. Older backups may still contain previously saved information.

If you delete information in the app, an existing platform-managed backup copy may still contain it. The developer cannot guarantee deletion of copies held by Android backup services. You can manage or disable backups in your device's settings.

## 5. Retention and deletion

Your saved records remain until you change or remove them. No automatic expiration mechanism was identified.

### Remove an individual visit

1. Open a visited country.
2. Select **Mark as not visited**.
3. Confirm **Remove visit**.

This resets the visit status, visit date, notes, and rating for that country. The built-in country entry remains.

### Delete a note without removing the visit

1. Open the visited country.
2. In **Notes**, select the **Edit notes** pencil icon.
3. Clear the text and select **Save**.

An empty note is allowed, so the note is removed while the visit remains.

### Remove all local app data

1. Open Android Settings.
2. Navigate to **Apps → Country Tracker → Storage**.
3. Select **Clear storage** or **Clear data**.

Uninstalling the app also removes its local data, subject to the backup behavior described above. After clearing or uninstalling, the bundled country list is recreated the next time the app starts.

### Exported documents

Files created with **Export travel records** live outside the app's private storage, wherever you chose to save them. Removing visits, clearing app data or uninstalling the app does not delete them. Delete them with the same document app or service you used to create them. The app keeps no copy and no persistent permission to the document; access is limited to the temporary grant for the operation you started.

## 6. Third parties and monetization

The reviewed implementation contains no advertising, analytics, crash-reporting, or billing SDK identified in production dependencies. The app does not share your travel records with third parties on its own: it makes no network requests and has no server or account. The only transfer is the one you deliberately start by exporting records to a document destination you choose in Android's system picker. If you choose a cloud-backed document provider, that provider may store or upload the file under its own terms (see §3).

> **Internal note for the owner:** confirm before publication whether the release is free, paid, ad-supported, or otherwise monetized, and whether any purchase, advertising, analytics, or related SDK will be added before release. Do not publish speculative monetization terms.

## 7. Security

Your records are kept in the Android system's application-private storage, which Android isolates from other apps. The app does not claim database-level encryption or end-to-end encryption; do not describe it as encrypted unless that is implemented and verified. Exported JSON documents are plaintext and not encrypted: anyone with access to the file can read your visit dates, notes and ratings. Store exports somewhere trusted and delete unwanted copies. Protect your device with a screen lock and keep your Android version up to date.

## 8. Changes to this policy

If this policy changes, the updated version will be published at the public policy URL and its effective date will be revised. [OWNER TO CONFIRM how users will be notified, if required.]

## 9. Contact

Questions about this policy or your data can be sent to [SUPPORT EMAIL TO BE PROVIDED].

---

## Internal approval notes (remove before publication)

- [ ] Confirm the responsible owner and developer identity.
- [ ] Provide a monitored support email.
- [ ] Provide and approve a stable public HTTPS URL.
- [ ] Confirm the final monetization model and any release SDKs.
- [ ] Confirm backup behavior against actual devices (see `docs/play-data-safety.md` and issue #136).
- [ ] Confirm the note-deletion wording on a device.
- [ ] Confirm whether a target audience / children's privacy section is required.
- [ ] Re-review against the final release artifact before submitting to Google Play.

Related documents: [Play data safety inventory](play-data-safety.md) · [Licenses and attribution register](licenses-and-attribution.md)
