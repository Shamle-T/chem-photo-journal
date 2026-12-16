# Chemistry Photo Journal

Camera-first research photo journal for a year-long chemistry project. Android, Kotlin + Jetpack Compose,
targeting Android 16 (API 36) with the Honor X9D as the primary device.

- Specification (source of truth): [docs/PHOTO_DEVELOP_MASTER_PROMPT.md](docs/PHOTO_DEVELOP_MASTER_PROMPT.md)
- Product summary and milestone status: [docs/PRODUCT_SPEC.md](docs/PRODUCT_SPEC.md)
- Architecture, data model and decisions: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)

## What works now (Milestones 0–1)
- First-run project setup with editable starter parameters (direction, RPM, position, time, mode, solvent, process/state, result, tags, component codes).
- Compounds: list with photo counts, add/edit with tap-to-build codes, recycle bin with Undo.
- Settings: parameters and options (labels, short codes, order, active), naming template editor with live preview.
- Capture setup: compound, batch, parameter chips, session note, live experiment code with manual override.
- Active session: large shutter opens the phone's camera app; each photo lands in `Pictures/Chemistry Photo Journal/` and inherits a snapshot of the session metadata; thumbnails, count, note editing, Finish / Next compound.
- Search across codes, compounds, parameters, notes, dates and filenames, with date and compound filters.
- Photo detail: metadata, per-photo note, Best/Favorite, share, move to recycle bin.
- Audit history and daily-log entries are recorded in the database (viewer UI comes in Milestone 3).

## Build
Requirements: JDK 17 and the Android SDK with platform 36.
```bash
./gradlew :core:test :app:testDebugUnitTest   # unit tests
./gradlew :app:assembleDebug                  # APK in app/build/outputs/apk/debug/
```
Every push runs the same commands in GitHub Actions; the debug APK is attached to the workflow run as
the `chem-photo-journal-debug-apk` artifact.

## Install on the Honor X9D
Download the APK artifact from the latest green workflow run (or build locally), then
`adb install -r app-debug.apk`, or copy it to the phone and open it (allow installs from that source).

## Credentials
None are needed yet. Google Drive (Milestone 5) will need an OAuth client; setup steps will be added
here, and no credential files are ever committed (`.gitignore` excludes `client_secret*.json` and `.env`).
