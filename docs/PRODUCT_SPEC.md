# Product specification — Chemistry Photo Journal

> Source of truth: [`PHOTO_DEVELOP_MASTER_PROMPT.md`](PHOTO_DEVELOP_MASTER_PROMPT.md). This file is the
> working summary of that specification. Where the two differ, the master prompt wins unless a
> deviation is recorded in [ARCHITECTURE.md › Decisions](ARCHITECTURE.md#decisions-and-deviations).

## Goal
A camera-first research photo journal for a year-long chemistry project. It must be faster than
managing Gallery folders by hand: pick the compound and parameters once, shoot many photos, and find
any of them months later.

## Primary user and device
- One chemistry student, working in a lab, often in a hurry or with gloves on.
- Primary device: **Honor X9D, Android 16 (API 36)**. Emulator for UI/data testing; Honor camera
  behaviour must be verified on the real phone.

## Mental model
`Project → Compounds → Capture sessions → Photos`. A session is only a convenience grouping. A photo can
be moved to another session or compound and carry its own metadata. No forced Trial/Stage hierarchy.

## Core workflow (fast capture)
1. Open project → 2. pick or create compound → 3. optional batch → 4. tap parameter/tag chips →
5. optional shared note → 6. start session → 7. shoot repeatedly → 8. each photo inherits a **snapshot**
of the session metadata → 9. thumbnails and count stay visible → 10. edit any single photo →
11. finish → 12. "Next compound" keeps parameters and starts again.

## Requirements by area
| Area | Requirement |
|---|---|
| Camera | System/OEM camera intent preferred (Honor processing). Optional in-app CameraX fallback behind a replaceable abstraction. Never fake proprietary Honor controls. |
| Storage | One Gallery album only: `Pictures/Chemistry Photo Journal/`. MediaStore Uri stored in the DB. Actual capture timestamp stored and shown everywhere. |
| Parameters | Dynamic, user-editable definitions (single/multi select, number, text, yes/no) with label, short code, unit, order, active flag. |
| Naming | Configurable template, e.g. `{compound}-{direction}{rpm}-{position}{time}{mode}` → `ADASDA-CW7-NV1`. Codes always manually overridable. Only confirmed mappings are pre-filled (CW/AW, 7000→7, N/S/E/W, 10/20/40 min → A/V/C, confined/continuous → 1/2). |
| Inheritance | New photos get a copy of session defaults. Editing one photo never changes others. Editing session defaults after photos exist asks: future only, or existing too. |
| Notes | Project, compound, session (shared), photo, daily journal. |
| Search | Compound, codes, batch, parameters, dates, notes, tags, filename; multi-select results. |
| Daily log | Automatic timeline + manual, back-dated, editable entries with edit history. |
| History | Append-only audit events with before/after snapshots; restore older versions; short-term Undo. |
| Recycle bin | Soft delete (`deletedAt`), restore, separate explicit permanent delete; MediaStore trash where appropriate. |
| Compare | 2–4 photos from anywhere; side-by-side / adaptive / 2×2; independent or synced pan/zoom; Favorite/Best. |
| Google Drive | User-selected uploads only, minimum scope (`drive.file`), one root folder + one subfolder per project, upload center with progress/retry/cancel, resumable uploads, Android 16 background-transfer rules. |
| Sharing | Android Sharesheet + app-specific "Upload to Project Drive". |
| Privacy | Offline-first. No analytics, no AI/cloud processing, no automatic upload, no permanent delete without confirmation. |

## Out of scope for v1
QR codes, reaction timers, iOS, web, multi-user, AI classification, automatic bulk upload, forced Trial/Stage hierarchy.

## Milestones
| # | Scope | Status |
|---|---|---|
| 0 | Repo inspection, README, docs, Android project, `assembleDebug` | Done (CI builds) |
| 1 | Room data model + repositories, projects/compounds, configurable fields, code generator, home dashboard, capture setup/session models, basic search | Done — plus an initial system-camera capture loop and photo detail |
| 2 | MediaStore album, OEM camera path, CameraX fallback, photo grid/detail, bulk editing | Done (CI) — camera permission flow, in-app CameraX mode, session review with multi-select bulk edit/move/share/delete + Undo, per-photo editing with code regeneration, editing session defaults with propagation. Compare/Upload/History buttons await M3–M5 routes. Not yet tried on a device |
| 3 | Daily log UI, manual/backdated entries, history viewer + restore, Undo, recycle bin UI | Data layer ready (journal + audit tables written today) |
| 4 | Advanced filters, FTS, 2–4 photo compare, synced zoom, Favorite/Best | Favorite flag exists |
| 5 | Google Drive authorization, folders, upload queue, Upload Center, notifications | `upload_records` table exists |
| 6 | Honor X9D validation | Not started — needs the physical phone |
