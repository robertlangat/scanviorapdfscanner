# Scanviora – PDF Scanner

Scanviora turns an Android phone into a portable document scanner: capture paperwork, clean it up, make it searchable, organize it and export or share it. Everything in the core workflow works offline, on the device.

- **Application ID:** `com.mobitechtechnologies.scanviora` (debug builds add `.debug`)
- **Stack:** Kotlin 2.0, Jetpack Compose + Material 3, CameraX, Room (FTS4), Coroutines/Flow, Google ML Kit on-device OCR, PDFBox-Android
- **Min SDK** 26 · **Target/compile SDK** 36 · Gradle wrapper 8.14.3 · AGP 8.11.1 · JDK 17+
- **Ads:** Google AdMob (banner + interstitial) with UMP consent; debug builds use Google test ads
- **Publishing:** see [`play-store/README.md`](play-store/README.md) for the Play Store checklist, listing text, graphics and Data safety answers

## Feature status

| Area | Status |
|---|---|
| Camera scan, single + batch; import photos (system photo picker) and PDFs (system document picker) | Implemented |
| Review: reorder, rotate, retake, delete, add pages; drafts survive calls/restarts (persisted per page) | Implemented |
| Automatic edge detection + manual 4-corner crop with perspective correction | Implemented (classical detector, runs after capture) |
| Non-destructive edits: original kept; Original / Enhanced Color / Grayscale / Black & White + brightness/contrast | Implemented |
| On-device OCR (ML Kit, Latin script); PDF text-layer reuse on import; review/correct/copy/share text | Implemented |
| Local full-text search over titles, tags and OCR text with snippets, opens matching page | Implemented |
| Library: recent scans, Scan button, folders, tags, favorites, sort by name/date | Implemented |
| Viewer: thumbnails, highlights, freehand, text notes, custom watermark, undo/redo; edits stored separately and applied on export | Implemented |
| Export: PDF, searchable PDF (invisible text layer), JPG pages, DOCX, TXT; quality, filename, page selection | Implemented |
| Save via system file picker; share via Sharesheet with FileProvider `content://` URIs; print via Android print framework | Implemented |
| App lock (biometric / screen lock); per-document password (AES-256-GCM, PBKDF2) hiding text and thumbnails from search/previews | Implemented |
| Password-encrypted PDF export (AES-256) | Implemented |
| Account sign-in, cloud sync, protected share links, desktop web portal | **Not implemented in the app.** Backend schema + share-link function scaffolded in `backend/` (untested). UI shows "Not configured". |
| Fax | **Not implemented.** Button is disabled with a setup note; provider design in `backend/README.md`. |

### OCR languages
ML Kit's bundled **Latin-script** recognizer: English, Kiswahili, French, Spanish, Portuguese, German, Italian, Dutch, Indonesian, Turkish and other Latin-alphabet languages. Arabic, Chinese, Devanagari, Japanese, Korean and Cyrillic are **not** recognized in this version (ML Kit has separate models that could be added).

## Build

```bash
./gradlew assembleDebug            # APK -> app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug             # install on a connected device/emulator
./gradlew testDebugUnitTest        # JVM unit tests (core algorithms, DOCX, crypto)
./gradlew connectedDebugAndroidTest  # on-device acceptance tests (needs a device/emulator, API 26+)
```

**CI:** `.github/workflows/android.yml` runs unit tests and builds the debug APK on every push; download it from the run's *Artifacts* (`scanviora-debug-apk`).

Android Studio Ladybug (2024.2) or newer works; it will download the SDK 35 platform on first sync.

### Signed Android App Bundle (release)

1. Create an upload key once (keep it out of Git — `*.jks` is ignored):
   ```bash
   keytool -genkeypair -v -keystore scanviora-upload.jks -alias scanviora -keyalg RSA -keysize 4096 -validity 10000
   ```
2. Create `keystore.properties` in the project root (git-ignored):
   ```properties
   storeFile=scanviora-upload.jks
   storePassword=...
   keyAlias=scanviora
   keyPassword=...
   ```
3. Build: `./gradlew bundleRelease` → `app/build/outputs/bundle/release/app-release.aab`. Upload it to Play Console with Play App Signing enabled.

## Integrations and credentials

Nothing needs credentials for the offline app. Optional values go in `local.properties` (git-ignored) or CI secrets:

| Key | Purpose | Default |
|---|---|---|
| `SCANVIORA_CLOUD_API_BASE_URL` | Supabase project URL for cloud features | empty → cloud disabled |
| `SCANVIORA_CLOUD_ANON_KEY` | Supabase anon (public) key | empty → cloud disabled |
| `SCANVIORA_FAX_ENABLED` | Show fax once the backend fax function is live | `false` |

Secrets such as the Supabase service-role key and the fax provider API key live **only on the backend**. See [`backend/README.md`](backend/README.md) for the proposed architecture, sync/conflict design and setup steps.

## Privacy design
- Documents live in app-private storage (`filesDir/library`); `allowBackup=false` and data-extraction rules exclude them from cloud backup and device transfer.
- Only the transient `cache/exports` folder is exposed through the FileProvider, and it is cleared on next launch.
- Locked documents: page images and OCR text/edits are encrypted with a key derived from the user's password; the plaintext is deleted, search rows are removed and previews show a lock. Opening one decrypts to cache for the session; it is wiped when you close the document or after 30 s in the background.
- The only third-party network SDK is Google AdMob (ads, after consent where required). Ad requests never contain document content; documents, OCR text and passwords are never uploaded or logged.

## Project layout

```
app/src/main/java/com/mobitechtechnologies/scanviora/
  core/       Pure Kotlin: edge detection, filters, geometry, DOCX writer, search query, undo/redo (unit-tested)
  data/       Room entities/DAOs (FTS4 search index), FileStore, DocumentRepository, settings
  imaging/    Bitmap pipeline: EXIF, perspective warp (homography), filters, thumbnails
  ocr/        ML Kit text recognition
  export/     PDF import, PDF/searchable/encrypted PDF, JPG, DOCX, TXT export, share, print
  editing/    Annotation model codec + renderer (shared by viewer and export)
  security/   AES-GCM crypto, app lock
  cloud/      Integration flags (disabled until configured)
  ui/         Compose screens: home, camera, review, crop, viewer, OCR text, export, settings
backend/      Supabase schema with RLS + share-link edge function (scaffold)
```

## Testing

**Automated**
- `app/src/test` — edge detection on synthetic skewed pages, corner ordering/rotation, filters (B&W binarization keeps text), DOCX package structure and page order, FTS query sanitizing, page-range parsing, undo/redo, AES-GCM round trip/tamper detection.
- `app/src/androidTest/AcceptanceTest` — scan 3 pages → reorder → save → reopen from DB → OCR → find by a phrase → export searchable PDF and verify text per page in the new order; JPG/DOCX/TXT validity; password PDF refuses to open without the password; corrupt PDF/image imports fail gracefully; draft survives a simulated restart; locked docs vanish from search and come back after unlocking.

**Latest results** (GitHub Actions, run 46838374245, 2 Dec 2026)
- `testDebugUnitTest`: all JVM unit tests pass. `assembleDebug`: APK built (artifact `scanviora-debug-apk`).
- `connectedDebugAndroidTest` on an API 34 x86_64 emulator: 6/6 pass. These use the **live** on-device components (real Room DB, ML Kit OCR, PDFBox, AES encryption); the only stand-in is that page "photos" are generated bitmaps instead of camera frames.
- Not yet run: the manual checklist below (real camera, third-party PDF reader, printer). Cloud and fax: nothing to test, not implemented.

**Manual checklist (device)**
1. Deny camera permission → explanation screen, "Open app settings", and import still works.
2. Start a batch, take 2 pages, swipe the app away → reopen → "Unsaved scan" card → Resume.
3. Export a searchable PDF → open in Google Drive / Adobe Acrobat → long-press to select text.
4. Export a password PDF → open in a third-party reader → it prompts for the password.
5. Open DOCX in Word/Google Docs, TXT in a text editor, JPG in Photos.
6. Print → choose a configured Wi-Fi printer or "Save as PDF".
