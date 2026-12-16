# Architecture

## Modules
```
:core   Pure Kotlin/JVM. No Android dependencies. Business rules that must be correct:
        model (fields/options/values), codegen (template + generator), naming (file names),
        session (snapshots, per-photo overrides, bulk edits, default propagation),
        search (query parsing, filters, ranking), defaults (starter catalog).
:app    Android app (Kotlin, Jetpack Compose, Material 3, Hilt, Room, DataStore, Coil).
        data/db     Room entities, DAOs, database
        data/repo   Repositories: Project, Field, Compound, Session, Photo, Search, History
        data/media  AlbumStore — MediaStore album "Chemistry Photo Journal"
        data/prefs  DataStore preferences (current project, camera mode)
        ui/*        Screens + ViewModels, one package per feature
```
Keeping the rules in `:core` means they are unit-tested on the plain JVM in seconds and can't drift
between screens (Capture Setup, photo edit and bulk edit all call the same `MetadataEditor`).

## Platform
- `compileSdk = 36`, `targetSdk = 36` (Android 16), `minSdk = 29` (scoped storage + `RELATIVE_PATH`, no storage permission needed).
- Java/Kotlin target 17. Single-activity app with Navigation Compose.

## Data model (Room, schema v1, exported to `app/schemas/`)
| Table | Purpose |
|---|---|
| `projects` | name, description, **namingTemplate**, driveFolderId, timestamps, deletedAt |
| `compounds` | projectId, displayName, code, notes, deletedAt |
| `field_definitions` | per project: key (template token), displayName, category, dataType, unit, shortCode, sortOrder, active |
| `field_options` | per field: label, code (nullable = not confirmed), sortOrder, active |
| `capture_sessions` | compoundId, batch, generatedCode, codeOverride, sharedNote, applyNoteToPhotos, startedAt/endedAt, deletedAt |
| `session_field_values` | one row per selected option (or one raw value) — the session defaults |
| `photos` | mediaStoreUri (unique), localDisplayName, capturedAt, importedAt, width/height, **snapshot** of compound/batch/code/note, favorite, deletedAt |
| `photo_field_values` | the photo's own values (copied from the session at capture) |
| `notes` | extra timestamped notes on any target |
| `journal_entries` | daily log: automatic (session started/finished, notes, compounds) and later manual entries |
| `audit_events` | append-only: entityType/id, action, before/after JSON, per-entity version |
| `upload_records` | reserved for Milestone 5 so Drive work needs no migration of existing tables |

All timestamps are epoch milliseconds. Foreign keys with indices on every join column.

### Inheritance without hidden links
A session's values are **copied** onto each photo at capture (`Snapshots.forNewPhoto`). There is no
live "inherits from session" pointer, so editing one photo, or the session, can never silently change
other photos. When session defaults change later, `DefaultsPropagation` applies only the *difference*,
and only to photos whose value still equals the old default; per-photo overrides are reported and kept.

### Code generation
`CodeTemplate.parse("{compound}-{direction}{rpm}-{position}{time}{mode}")` → literal/token segments.
`CodeGenerator` replaces each token with the selected option's short code (multi-select codes are
joined in option order), skips empty tokens, then collapses leftover separators. Options without a
confirmed code produce a visible warning instead of an invented code. Every session and photo has a
`codeOverride` for manual codes.

### Search (Milestone 1)
`SearchRepository` flattens each photo into a `SearchDocument` (compound name/code, generated code,
batch, option labels + codes + "label unit", note, filename, date) and `SearchEngine` matches all terms
(AND), applies structured filters (compound, options, date range) and ranks whole-word hits first.
In-memory is fast enough for thousands of photos; Milestone 4 moves the text index to Room FTS4.

### Camera
`ActiveSessionViewModel` implements a prepare → capture → complete flow:
1. `AlbumStore.createCaptureTarget` inserts an empty MediaStore image in `Pictures/Chemistry Photo Journal/`.
2. `ActivityResultContracts.TakePicture` opens the phone's camera app with that Uri.
3. On return the image is inspected (size, dimensions, EXIF `DateTimeOriginal`) and recorded with the session snapshot; on cancel the empty entry is deleted.
The pending Uri is kept in `SavedStateHandle`, so a process death while the camera app is open does not lose the photo.
A CameraX implementation (Milestone 2) will plug into the same three steps.

### History and recovery
Every create/update/delete/restore in the repositories writes an `audit_events` row in the same
transaction, with JSON before/after snapshots for compounds, fields, options, projects and photos
(photo snapshots include their field values). `PhotoRepository.applyPatch` returns the previous
metadata so the UI can offer Undo. Deletion sets `deletedAt` (recycle bin); nothing is hard-deleted yet.

### Daily log, history and recycle bin (Milestone 3)
- **Daily log** (`journal`): `JournalRepository.observeDay` returns one local calendar day of `journal_entries` (automatic ones are written by the other repositories; manual ones have `isManual = true`, `eventType = MANUAL_ENTRY`). A manual entry has an optional title and a text, stored as `summary` + `body` (`ManualEntryText` in `:core`; without a title the summary is the first line). Date and time are free, so entries can be back-dated. Every add/edit/delete/restore writes a `JOURNAL` audit event with before/after JSON; the "Edited" marker (`updatedAt != createdAt`) links to the history screen. The day summary counts photos (by `capturedAt`), sessions (by `startedAt`) and distinct compounds touched.
- **History** (`history/{entityType}/{entityId}`): `JsonDiff` (`:core`) flattens the before/after JSON of an audit event to dotted paths and lists changed keys; plain-text events (`favorite=true`) fall back to one raw change. "Restore this version" (state after the event) and "Undo this change" (state before an UPDATE) are offered for PHOTO (`{photo, values}` snapshots, or the bare photo row of the creation event), COMPOUND and JOURNAL. `VersionRepository.restore` writes the old state back, keeps identity/file/deletion state of the live row, and appends a `RESTORE_VERSION` event; existing events are never touched.
- **Recycle bin** (`recycle`): `RecycleDao` lists rows with `deletedAt != null` for photos, compounds, sessions and journal entries. Permanent deletion appends a `PURGE` audit event holding the final state, then deletes the row (photo values and uploads cascade; photos of a purged compound/session keep their stored code and note, only the link is cleared). A photo row is removed only after its file is gone: `AlbumStore.deleteFiles` tries `ContentResolver.delete`, then on Android 11+ one batched `MediaStore.createDeleteRequest` (Android 10: `RecoverableSecurityException` prompt per file); the screen launches the `IntentSender`, then re-checks `AlbumStore.exists` before purging rows. A file deleted from the Gallery shows as "file missing" in the bin.

## Build, test and CI
- `./gradlew :core:test` — JVM unit tests for code generation, file names, snapshots/overrides/bulk edits/propagation and search.
- `./gradlew :app:testDebugUnitTest` — Robolectric + in-memory Room tests for seeding, inheritance, per-photo edits + undo, bulk tags, recycle bin, daily-log summary and search.
- `./gradlew :app:assembleDebug` — debug APK (`com.shamle.chemphotojournal.debug`).
- GitHub Actions (`.github/workflows/android.yml`) runs all three on every push and PR and uploads the APK as an artifact.

## Decisions and deviations
| Decision | Why |
|---|---|
| Build toolchain pinned to AGP 8.13 / Gradle 8.14.3 / Kotlin 2.2.20 / KSP 2.2.20-2.0.4 / Room 2.8 / Compose BOM 2025.10 / Hilt 2.57, not the newest AGP 9.x / Room 3 line. | The development container could not reach Google's Maven or the Android SDK, so the first build had to be verified in CI. A well-known compatible set minimises first-build risk; AGP 9 (built-in Kotlin) and Room 3 change build setup and APIs. Upgrading is a follow-up once CI is green. API 36 is fully supported by this set. |
| Primary note per entity stored inline (`photos.note`, `capture_sessions.sharedNote`, `compounds.notes`) plus a generic `notes` table for extra timestamped notes. | Fast to read/search, and it makes the photo's note part of its snapshot. |
| Capture target is a normal (not `IS_PENDING`) MediaStore row. | Several OEM camera apps cannot write into pending items. A cancelled capture deletes the empty row. Must be confirmed on the Honor X9D. |
| Component abbreviations (ADA, ADAS, DA = dimethyl amino, BMO, BOH, ANA) are a multi-select parameter `components`, used as tap-to-build chips in the compound editor. | Keeps the dictionary editable in the same place as every other code, without hard-coding chemistry. |
| RPM 3000/5000 seeded without codes. | Spec: only 7000 → 7 is confirmed. The generator warns instead of guessing. |
| No storage permissions requested. | API 29+ apps can create and read their own MediaStore items. |
| Cloud backup of the database is disabled (`data_extraction_rules.xml`). | Private research data; Drive upload is the explicit, user-chosen path. |
| Photo permanent deletion treats "delete returned 0 rows and the URI no longer resolves" as already gone. | After a reinstall the app cannot see files it no longer owns; those go through the system delete prompt. A file that is invisible for permission reasons but still exists could be left in Gallery after its row is purged. |

## Not yet verified
- Nothing has been run on an emulator or on the Honor X9D yet. The OEM camera intent, EXIF times,
  orientation and the Gallery album must be checked on the phone (Milestone 6).
