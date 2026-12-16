# MASTER DEVELOPMENT PROMPT — photo_develop AI.DEV

You are the lead Android engineer for this project. Build a production-oriented Android application currently referred to as **Chemistry Photo Journal** inside the existing workspace/repository `photo_develop AI.DEV`.

Do not only produce a plan. First inspect the repository, preserve useful existing work, create/update the project documentation, then begin implementing the app in small working milestones. After each milestone, build and test the project and fix errors before moving on. Ask the user only when genuinely blocked by information that cannot be inferred or configured later (for example Google OAuth credentials or a physical Honor-device-only behavior).

## 1. Product goal

This is a **camera-first research photo journal** for a year-long chemistry project.

The user repeatedly photographs chemical samples/compounds from different angles and zoom levels. The app must make it extremely fast to:
- select/name the current compound,
- select experimental parameters/tags once,
- take many photos in one session,
- automatically attach the same session metadata to those photos,
- override metadata/notes for an individual photo when needed,
- search the year's records later,
- compare selected photos side-by-side,
- maintain a daily research log,
- safely recover accidental edits/deletions,
- selectively upload chosen photos to Google Drive.

The app must NOT force a rigid Project → Trial → Stage hierarchy. It should be photo-centric and flexible.

## 2. Target platform

Primary physical target:
- Honor X9D
- Android 16 / API 36

Development/testing:
- Android 16 emulator for normal UI/data/permissions/testing.
- Honor-specific camera behavior and OEM image processing must be verified later on the physical Honor X9D.
- Do not assume the Android emulator can reproduce Honor camera features.

Recommended implementation:
- Kotlin
- Jetpack Compose + Material 3
- target/compile SDK: current Android 16 / API 36 compatible stable setup
- sensible minSdk (prefer 29+ unless a dependency requires a different value)
- Navigation Compose
- Room
- DataStore
- Kotlin Coroutines + Flow
- Hilt for dependency injection
- Coil for image loading
- ExifInterface where EXIF access is useful
- clean architecture boundaries, but do not overengineer

Use current stable dependency versions and verify them before adding them.

## 3. Core mental model

Current usage is one main project with many compounds, but the database/UI should support multiple projects later.

Primary model:

Project
  → Compounds
  → Capture Sessions
  → Photos

Everything below Project should remain flexible.

A capture session is only a convenience grouping for photos taken together. It is NOT a mandatory scientific hierarchy. A photo can later:
- be moved to another session,
- be moved to another compound,
- have its own metadata changed,
- have different notes/tags from the rest of the session.

Trials/stages may exist later as optional metadata or tags, but must never be required to store a photo.

## 4. Fast capture workflow

Optimize the entire app around this workflow:

1. Open project.
2. Select an existing compound or create/name a new one.
3. Optionally enter/select batch number.
4. Select parameters/tags for the current session.
5. Optionally enter one session note.
6. Start capture session.
7. Take multiple photos rapidly.
8. Each new photo inherits the session's compound, parameters, tags, batch and shared note by default.
9. Show thumbnails/photo count while the session is active.
10. User can edit an individual photo without changing the rest.
11. Finish session.
12. Immediately start another session/compound.

Do not force the user through many forms before every photo.

## 5. Camera requirements

The user wants to use the phone's real camera experience and preserve high image quality.

Implement two capture approaches if practical:

### A. Honor / system camera mode — preferred
Use the Android camera intent / OEM camera app so the physical Honor device can provide its own supported zoom, image processing, sharpening and other vendor camera controls.

For a full-resolution one-shot flow, use a standards-compliant camera intent with an output Uri created by the app so the captured image can land in the Chemistry Photo Journal MediaStore album.

After returning from the camera app:
- remain inside the same capture session,
- ingest the captured photo,
- attach session metadata,
- show the new thumbnail,
- allow the user to immediately capture another photo.

Do not claim that Android can programmatically expose every Honor proprietary camera mode. Treat OEM-camera capabilities as device-dependent.

### B. Integrated CameraX mode — optional/fallback
Provide an in-app camera for a faster capture loop with controls that Android/CameraX reliably supports, such as:
- zoom,
- pinch zoom,
- tap to focus,
- exposure where supported,
- flash/torch,
- lens selection where available,
- full-resolution image capture.

Do not try to fake unsupported proprietary Honor controls.

Make the camera abstraction replaceable so device testing can determine the best default.

## 6. Local photo storage

All app-associated photos must appear in ONE Gallery album only:

`Chemistry Photo Journal`

Do not create separate Android Gallery albums for each project, compound or session.

Use Android MediaStore/scoped storage correctly. Prefer a relative path such as:
`Pictures/Chemistry Photo Journal/`

Store the MediaStore Uri in the database. Avoid unnecessary duplicate image files.

Capture timestamp:
- automatically store the actual captured date and time,
- show it throughout the app,
- there is NO reaction timer/countdown requirement.

The timestamp is used as historical context so the user can recognize which day/week/batch a photo came from.

## 7. Flexible tags and parameters

A single photo can have many tags/parameters at the same time.

Create a dynamic metadata system rather than hard-coding a fixed schema.

Support user-editable field/tag definitions with categories such as:
- Compound identity / component code
- Batch number
- Rotation direction
- RPM
- Reaction position
- Processing time
- Operating mode
- Solvent
- Process/state
- Result/status
- Custom tags
- Future custom fields

Suggested field types:
- single select
- multi-select
- numeric
- text
- boolean where useful

Each field can optionally have:
- human-readable label,
- short code,
- unit,
- sort order,
- active/inactive state.

Examples of process/state tags:
- Reaction start
- After reaction
- Waiting 1 hour
- Waiting 1 day
- Transferred
- Acidic transfer/work-up
- Recrystallized
- Sent for NMR
- Final product

Examples of result/status:
- Successful
- Failed
- Other user-defined status

These are examples, not immutable enums. The user must be able to add, rename, remove/deactivate and reorder values later.

## 8. Current naming/code convention

The app needs a configurable code generator. Never hard-code the chemistry naming scheme as permanent logic.

Current general pattern is approximately:

`{compound/component codes}-{direction}{rpm code}-{position}{time code}{mode code}`

Example shape:
`ADASDA-CW7-NV1`

Treat the exact compound prefix as user-configurable; do not infer chemistry semantics from an abbreviation.

Confirmed examples/mappings include:
- CW = clockwise
- AW = anticlockwise
- 7 = 7000 RPM
- position: N / S / E / W = North / South / East / West
- processing time:
  - A = 10 minutes
  - V = 20 minutes
  - C = 40 minutes
- operating mode:
  - 1 = confined
  - 2 = continuous
- compound/component abbreviations mentioned include ADA/ADAS, DA, BMO, BOH, ANA.
- DA was described as dimethyl amino.
- The user will add/correct compound codes and mappings later.

Earlier experimental RPM values include 3000 / 5000 / 7000, but do NOT invent their shorthand codes. Only 7000 → 7 is confirmed. Make all RPM options and shorthand codes editable.

Create a Settings screen for:
- compound/component code dictionary,
- tag/parameter categories,
- option values,
- code fragments,
- naming template,
- preview of generated code.

The generated code must always be manually editable/overridable for a photo/session if required.

## 9. Session inheritance and overrides

When a session starts:
- session compound/parameters/tags become defaults for all new photos,
- session note may be applied to all photos.

However:
- each individual photo can override any parameter/tag/note,
- a photo can be reassigned to another session or compound,
- changing one photo must not silently mutate all other photos,
- editing session defaults after photos already exist should explicitly ask whether to update existing photos or only future captures.

Design the data model so inherited defaults become safe photo metadata snapshots or clear overrides; do not create confusing hidden inheritance.

## 10. Notes

Notes must be available at multiple levels:
- project
- compound if useful
- capture session/group
- optional trial/record if introduced as metadata later
- individual photo
- daily/manual journal entry

Within a capture session:
- allow one shared note to apply to all photos,
- allow per-photo note additions/overrides.

Adding notes should be fast and available from the capture/review flow.

## 11. Search and filters

Global search must support:
- compound name
- compound/code abbreviation
- generated experiment code
- batch number
- RPM and other structured parameters
- direction
- reaction position
- processing time
- operating mode
- solvent
- date/date range
- notes
- tags
- filename

Use Room FTS/search indexing for text-heavy fields where appropriate, plus structured filters for parameter values and date ranges.

A user should be able to search something like:
- `BMO`
- `7000 RPM`
- `confined`
- `failed`
- `recrystallized`
- a date
- a note phrase

Search results should allow multi-select and direct opening/comparison/upload.

## 12. Daily research log

Automatically build a daily timeline from app activity:
- photos captured,
- sessions created/finished,
- notes added,
- important metadata changes,
- manual journal entries.

Example:
09:42 — ADA — 5 photos captured — CW · 7000 RPM · 20 min
11:08 — note added — "Transferred to fresh solvent"
16:45 — manual entry — "Reaction failed. Repeat tomorrow."

Also allow the user to:
- create a manual log entry with no photo,
- enter/edit an entry later,
- backdate an entry,
- edit prior entries,
- preserve edit history of those edits.

Do not use a reaction countdown timer.

## 13. Edit history, undo and recovery

Research records must be recoverable.

Implement:
- append-only audit/history records for meaningful metadata edits,
- timestamps,
- before/after state or version snapshots,
- entity type/id,
- action type.

The user should be able to inspect a photo/session/manual-entry history and restore an older version when practical.

Add short-term Undo after destructive/move/edit operations where useful.

## 14. Recycle bin / deletion

Do not permanently delete immediately.

Use soft deletion/recycle bin:
- deleted items get `deletedAt`,
- normal views hide them,
- Recycle Bin shows them,
- Restore is supported,
- permanent deletion is a separate explicit action.

For images owned by the app, use MediaStore trash semantics when appropriate so recovery works cleanly and Gallery behavior is reasonable. If platform/OEM limitations require a fallback, preserve the physical file until permanent deletion.

Clearly handle the limitation that a user can delete a file externally from the Honor Gallery outside our control.

## 15. Photo comparison

Comparison must be completely user-selectable.

Allow selection of 2, 3 or 4 photos from anywhere:
- same session,
- same compound,
- different sessions,
- completely different compounds.

Use cases:
- compare different angles and choose the best image,
- compare progress/states,
- compare different compounds.

Comparison view:
- 2 photos: side-by-side
- 3 photos: sensible adaptive layout
- 4 photos: 2×2 grid
- tap/full-screen one image
- independent pan/zoom
- optional synchronized zoom/pan for like-for-like comparison
- show basic metadata on demand
- ability to mark a photo as Favorite / Best Photo

Do not restrict comparison by hierarchy.

## 16. Google Drive integration

Google Drive is a core feature, but uploads are USER-SELECTED, not automatic bulk backup.

Authentication:
- use the current recommended Google authorization approach for Android,
- request the minimum Drive permission that satisfies the design (prefer `drive.file` if it supports the required app-created folder workflow),
- do not use obsolete sign-in APIs without checking current Google documentation.

On account setup:
1. Link the user's Google account.
2. Find or create ONE root Drive folder:
   `Chemistry Photo Journal`
3. Give that folder an app-specific identifier/appProperty when possible to avoid ambiguous duplicates.
4. For every app project, find or create one project subfolder inside that root.
5. Store Drive folder IDs locally.

Current Drive structure:
Chemistry Photo Journal/
  <Project Name>/
    uploaded photos...

Do NOT create extra compound/session Drive folders in v1 unless the user later requests that behavior.

## 17. Selective upload workflow

Do not upload every photo automatically.

Support:
- select one or multiple photos,
- `Upload to Drive`,
- quick `Upload to Project Drive` action from photo detail,
- upload selected photos to the current project's Drive folder.

Before upload:
- show selected files,
- show destination project/folder,
- allow upload filename editing,
- default upload filename = current local photo filename,
- changing the upload filename should NOT rename the local Gallery file unless the user explicitly chooses a separate local rename action.

Track each upload:
- queued
- uploading
- percentage / bytes uploaded
- completed
- failed
- cancelled
- retrying if appropriate

Provide:
- Upload Center screen
- active transfer progress
- upload history
- destination
- final Drive file ID/link if available
- retry failed items
- cancel active transfer if technically safe

Use resumable uploads for robustness where appropriate.

For Android 16:
- follow current Android background-transfer guidance,
- prefer a user-initiated data transfer job for genuinely long user-triggered uploads where applicable,
- do not blindly depend on long-running WorkManager jobs that can hit Android 16 job quotas,
- short/retryable work may still use WorkManager when appropriate.

Show an ongoing system notification for a long upload and a completion notification such as:
`12 photos uploaded to Chemistry Photo Journal / <Project>`.

## 18. Sharing

Use Android Sharesheet for normal sharing:
- WhatsApp
- email
- other installed apps

Also provide the app-specific:
`Upload to Project Drive`
action, which uses the configured Drive destination rather than opening a generic share flow.

## 19. Screens / navigation

Create a clean, research-focused UI. Avoid visual clutter.

Minimum screens:

1. Onboarding / first-run setup
   - create project
   - optional Google account/Drive connection
   - explain Gallery album

2. Home / Project dashboard
   - current project
   - recent compounds
   - recent capture sessions
   - today summary
   - large `Start Capture` action
   - Search
   - Daily Log

3. Compound browser
   - list/grid compounds
   - names/codes
   - photo count
   - recent activity
   - add/edit compound

4. Capture Setup
   - select/create compound
   - optional batch number
   - parameter/tag chips
   - note
   - generated code preview
   - Start Session

5. Active Capture Session
   - compound/code
   - active parameter chips
   - session note shortcut
   - capture button
   - thumbnails
   - photo count
   - edit session metadata
   - Finish Session
   - Finish & Next Compound

6. Session Review
   - photo grid
   - multi-select
   - apply tags/notes/parameters in bulk
   - per-photo edit
   - move/reassign photo
   - compare
   - upload/share

7. Photo Detail / Edit
   - large image
   - capture date/time
   - filename
   - compound
   - tags/parameters
   - notes
   - Favorite/Best
   - history
   - compare
   - share
   - upload to Drive
   - delete to recycle bin

8. Search
   - text search
   - filter chips
   - compound
   - batch
   - date range
   - parameters
   - tags/status
   - results grid/list

9. Daily Log
   - date navigation
   - automatic entries
   - manual entries
   - backdated entry creation/edit

10. Compare
   - 2–4 image layout
   - pan/zoom
   - synced zoom toggle
   - metadata toggle
   - Favorite/Best

11. Drive / Upload Center
   - account
   - destination
   - active queue
   - progress percentages
   - history
   - retry/cancel
   - sync/upload selected action

12. Settings
   - project settings
   - compound/code dictionary
   - parameter/tag definitions
   - naming template
   - camera mode
   - Google Drive account
   - Gallery album info
   - notifications
   - recycle bin
   - export/data-management hooks for future work

## 20. Suggested database model

Do not copy this blindly if a cleaner normalized design emerges, but retain these capabilities.

Project
- id
- name
- createdAt
- updatedAt
- driveFolderId

Compound
- id
- projectId
- displayName
- code/manualCode
- notes
- createdAt
- updatedAt
- deletedAt

CaptureSession
- id
- projectId
- compoundId nullable
- batchNumber nullable
- generatedCode
- codeOverride nullable
- startedAt
- endedAt
- createdAt
- updatedAt
- deletedAt

Photo
- id
- projectId
- sessionId nullable
- compoundId nullable
- mediaStoreUri
- localDisplayName
- capturedAt
- importedAt
- width/height where available
- favorite/best flag
- deletedAt
- createdAt
- updatedAt

FieldDefinition
- id
- projectId or global scope
- key
- displayName
- category
- dataType
- unit nullable
- sortOrder
- active

FieldOption
- id
- fieldDefinitionId
- label
- code nullable
- normalizedValue nullable
- sortOrder
- active

SessionFieldValue
- sessionId
- fieldDefinitionId
- optionId/raw value

PhotoFieldValue
- photoId
- fieldDefinitionId
- optionId/raw value

Note
- id
- projectId
- targetType
- targetId
- body
- createdAt
- updatedAt
- deletedAt

JournalEntry
- id
- projectId
- eventType
- targetType/targetId nullable
- occurredAt
- body/summary
- isManual
- createdAt
- updatedAt
- deletedAt

AuditEvent
- id
- projectId
- entityType
- entityId
- action
- occurredAt
- beforeJson nullable
- afterJson nullable
- version

UploadRecord
- id
- photoId
- projectId
- driveFolderId
- driveFileId nullable
- uploadFilename
- status
- bytesUploaded
- totalBytes
- error nullable
- queuedAt
- startedAt nullable
- completedAt nullable

Use foreign keys, indices and Room transactions carefully.

## 21. Metadata editing behavior

Bulk operations are critical.

Allow multi-select:
- change compound
- change/reassign session
- set batch
- add/remove tags
- change parameters
- apply shared note
- upload
- share
- compare (limit 2–4)
- delete

Do not overwrite unrelated metadata during bulk edits.

For mistakes:
- show Undo when possible,
- write audit history,
- support restore.

## 22. Filename behavior

Every local photo has a safe default filename.

The user can optionally use the generated experiment code in naming, but do not make filenames the sole source of metadata.

A filename might eventually look like:
`ADASDA-CW7-NV1_2026-10-07_143205_01.jpg`

but the database must store all structured metadata separately.

Drive upload:
- default to the local filename,
- allow a per-upload rename before transfer.

Local renaming should be a separate explicit action.

## 23. Notifications

Request notification permission only when needed/appropriate.

Use notifications for:
- long Drive upload progress,
- upload completion,
- upload failure requiring attention.

Do NOT create reaction timer/reminder notifications unless requested in the future.

## 24. Offline-first behavior

All core project, tagging, capture, search, daily log, notes, history and comparison functionality must work offline.

Google Drive is an optional external sync/upload layer.

Never make the user's ability to view their research dependent on internet access.

## 25. Privacy/data safety

This is private research data.

- Store app metadata locally.
- Do not send photos to any AI/cloud service unless the user explicitly chooses a feature requiring it in the future.
- Google Drive receives only photos the user explicitly selected for upload.
- Do not add analytics/telemetry without explicit approval.
- Do not permanently delete without explicit confirmation.

## 26. Not required for v1

Do NOT spend time on:
- QR codes
- reaction countdown timers
- iOS
- web app
- multi-user collaboration
- automatic AI image classification
- automatic uploading of every captured photo
- forced Trial/Stage hierarchy

Keep architecture open to future additions, but prioritize the core workflow.

## 27. First development milestones

### Milestone 0 — inspect/scaffold
- inspect repo
- create/update README
- create `docs/PRODUCT_SPEC.md` from this prompt
- create `docs/ARCHITECTURE.md`
- configure Android project
- ensure `./gradlew assembleDebug` works

### Milestone 1 — local data/UI foundation
- Room entities/DAOs/repositories
- project + compound management
- configurable field/tag definitions
- code generator/template
- home/project dashboard
- capture setup/session models
- basic search

### Milestone 2 — photo capture/storage
- MediaStore album `Chemistry Photo Journal`
- OEM/system-camera capture path
- CameraX fallback if feasible
- session inheritance
- photo grid/detail
- full-resolution handling
- timestamps
- notes/tags/bulk editing

### Milestone 3 — journal/history/recovery
- daily log
- manual/backdated entries
- audit trail/version history
- undo where appropriate
- recycle bin + restore

### Milestone 4 — compare/search polish
- advanced filters
- 2–4 photo compare
- zoom/pan
- synced zoom toggle
- Favorite/Best

### Milestone 5 — Google Drive
- current Google OAuth/authorization integration
- create/find `Chemistry Photo Journal` root
- create/find project subfolder
- selective upload queue
- upload rename
- resumable upload/progress
- Upload Center/history
- notifications
- retry/cancel

### Milestone 6 — Honor X9D validation
- install on physical Honor X9D
- test permissions
- test OEM camera intent
- test quality/orientation/EXIF
- verify Gallery album
- verify large uploads/background behavior
- fix OEM-specific issues

Do not try to implement all milestones in one unverified code dump.

## 28. Testing requirements

At minimum add tests for:
- code generation/template behavior
- session metadata snapshot/override behavior
- metadata bulk edits
- search/filter logic
- audit history creation
- restore from edit history
- recycle bin restore
- Drive folder resolution logic with mocked service
- upload state/progress reducer
- filename sanitization

Use Compose UI/instrumentation tests for important flows where practical.

For emulator:
- API 36
- test rotation/process recreation
- no-network states
- permission denial
- notification permission denial
- large photo grids

Physical Honor device testing is required before declaring the camera integration production-ready.

## 29. UX principles

The app should feel faster than manually using Gallery folders.

Priorities:
1. minimum taps during chemistry work,
2. large obvious capture action,
3. metadata selected once per session,
4. easy batch edits,
5. easy recovery from mistakes,
6. strong search months later,
7. no hidden destructive behavior.

Use chips, quick-select presets and recent values rather than long forms whenever possible.

Keep UI clean and touch-friendly for use in a lab.

## 30. Development behavior

When working in the repository:
- inspect existing code before replacing anything,
- keep changes modular,
- build frequently,
- run tests,
- report what was implemented and what remains,
- do not fabricate successful device tests,
- do not say Honor-specific behavior is verified until tested on the Honor X9D,
- use TODOs only for genuinely blocked setup (for example OAuth client ID),
- never commit secrets,
- create `.env`/local properties guidance where credentials are needed,
- update project docs when architectural decisions change.

If Google OAuth configuration is required, implement everything possible first, then give the user exact setup steps and tell them exactly where to place the generated client configuration.

## 31. Start now

Begin by:
1. inspecting the current `photo_develop AI.DEV` repository/workspace,
2. summarizing what already exists,
3. creating the Android app scaffold if needed,
4. creating `docs/PRODUCT_SPEC.md` and `docs/ARCHITECTURE.md`,
5. implementing Milestone 1,
6. building/testing it,
7. showing the user the resulting structure and the next concrete step.

Do not stop after writing a plan unless the repository is inaccessible or a required user credential is the only blocker.
