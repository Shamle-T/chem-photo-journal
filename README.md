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

## Google Drive upload (Milestone 5)
- Photo detail → cloud icon → pre-upload screen: thumbnails, sizes, an editable **name on Drive**
  per photo (the Gallery file is never renamed), destination `Chemistry Photo Journal / <Project>`.
- Uploads run in the background (Android 14+: user-initiated data transfer job; Android 10–13:
  foreground service), resumable in 8 MiB chunks, with a progress notification
  ("Uploading 3 of 12 · 45%") and a completion notification.
- **Upload Center** (Settings → Google Drive → Upload Center): live progress, cancel, failed uploads
  with the reason and Retry / Retry all, history with *Open in Drive*.
- Connecting needs a one-time Google Cloud setup: **[docs/GOOGLE_DRIVE_SETUP.md](docs/GOOGLE_DRIVE_SETUP.md)**.
  Everything else in the app works offline and without a Google account.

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
No secrets are embedded or committed. Google Drive uses an Android OAuth client that Google matches by
package name + signing SHA-1; follow [docs/GOOGLE_DRIVE_SETUP.md](docs/GOOGLE_DRIVE_SETUP.md).
`.gitignore` still excludes `client_secret*.json` and `.env`.
