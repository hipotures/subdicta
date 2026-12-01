# Subdicta

A private Android micro-app (sideloaded over ADB) that **takes the screenshot itself** and
lets you dictate why: press the accessibility button or the *Screenshot* Quick Settings tile
→ Subdicta grabs the screen into memory → a sheet with a preview and live dictation
(`SpeechRecognizer`, languages from the settings, PL⇄EN switch) → **one** write of
`DCIM/Screenshots/Screenshot_YYYYMMDD_HHMMSS.<ext>` with everything inside the file.
B-Ring then uploads it once, already described.

## Capture

- **Trigger**: `CaptureService` (an `AccessibilityService`, `takeScreenshot()`) via the
  accessibility button/shortcut, or `CaptureTileService` (closes the shade, then shoots).
  At most one capture per 1/3 s. Power + volume still makes an ordinary system screenshot.
  A sideloaded app may need *App info → ⋮ → Allow restricted settings* before the service can be enabled.
- **Format**: WebP lossless (default), PNG, or JPEG with a chosen quality.
- **Crop at first**: full screen / without status and navigation bars (only cut when they are
  showing) / the app window only. *Crop* on the sheet then cuts out any part by hand (a frame
  with corners and edges to drag; the three modes as presets); OCR is redone for the part.
- **Long screenshot**: *Long* on the sheet hides it, swipes the app up half a screen at a time
  (slow, held still before lifting, so nothing flings) and stitches the screens where their
  pixels overlap (`capture/Stitch.kt`, `capture/LongShot.kt`); fixed top and bottom bars appear
  once. Stops at the end of the page, when screens stop matching, at 12 screens or 16383 px.
- **Sheet**: Save (with text), Skip / Back / tap outside (saved without text), plus the buttons
  chosen in settings: Crop, Language, Share, Edit, Copy text (OCR), Long, Discard (not saved).
- **Clipboard** (on by default): the saved file goes on the clipboard as a content URI, ready to paste.
- **Writing**: MediaStore insert with `IS_PENDING=1`, bytes, then `IS_PENDING=0`.

### Metadata in the file

Standard EXIF (Make, Model, Software, DateTime/Original/Digitized with offsets, pixel size,
GPS if *Location* is on) and XMP `xmp:CreateDate`, `xmp:CreatorTool`, plus Subdicta's own namespace
`xmlns:subdicta="https://github.com/hipotures/subdicta/ns/1.0/"`:

| Field | Value |
|---|---|
| `subdicta:Dictation`, `subdicta:DictationLanguage` | the dictated note and its language (only when there is a note) |
| `subdicta:SourceApp`, `subdicta:SourceAppLabel` | package and name of the app on screen |
| `subdicta:OcrText`, `subdicta:OcrEngine` | text recognised on the phone (ML Kit, offline); only if any was found |
| `subdicta:CapturedAt` | ISO 8601 with offset |
| `subdicta:OriginalSize`, `subdicta:Crop`, `subdicta:CropRect` | size before cropping (the whole long image for a long screenshot), crop (`none` / `system-bars` / `app-window` / `manual`), kept rectangle |
| `subdicta:ScrollFrames` | long screenshot only: how many screens were stitched |
| `subdicta:Format`, `subdicta:Quality` | `webp-lossless` / `png` / `jpeg` and JPEG quality |
| `subdicta:Version` | app version with the commit (`0.1.<n>+<hash>`) |

WebP gets an extended (`VP8X`) container with `EXIF` and `XMP ` chunks, PNG `eXIf` + `iTXt`,
JPEG `APP1` Exif + `APP1` XMP. The Rust core writes and reads all of it back before the file is saved.

## Legacy: system screenshots and metadata patches (B-Ring)

Off by default (*Legacy* switch). After a system screenshot a floating mic button shows for 4 s;
the dictated text goes into a patch next to the screenshot, `<screenshot>.xmp`, the image is not modified.

B-Ring uploads a new screenshot within seconds; rewriting the file afterwards would make
the Ring keep a second copy. So the description travels as a separate small file:

```
DCIM/Screenshots/Screenshot_20261201_121847_Google.jpg       untouched
DCIM/Screenshots/Screenshot_20261201_121847_Google.jpg.xmp   patch
```

The patch is a standard XMP packet whose `rdf:Description` carries
`xmlns:bring="https://github.com/hipotures/b-ring/ns/patch/1.0/"`, `bring:mode="patch"`,
`bring:target="<file name>"` and `bring:createdBy="<package>"`. Only the fields present
are meant to be applied; B-Ring applies the patch on the Ring and removes it.
One patch per target: a pending patch is updated in place (other producers' fields kept);
a `.xmp` that is not a B-Ring patch (e.g. a darktable sidecar) is never overwritten.
Writes are atomic (hidden temp file + rename) and announced with `MediaScannerConnection.scanFile`.

## Architecture (same layout as b-ring)

| Layer | Where | What |
|---|---|---|
| Rust core | `crates/subdicta-core` | capture metadata (EXIF TIFF writer, WebP/PNG/JPEG embedding, `subdicta:` XMP), XMP patches, tests |
| Rust ↔ Kotlin | `crates/subdicta-uniffi` | UniFFI (proc-macro) → `libsubdicta_uniffi.so` + Kotlin bindings (JNA) |
| Android | `android/app` | `capture/` (accessibility service, QS tile, capture session, OCR), `DictateActivity` (Compose sheet), `MainActivity` (setup and settings, last 5 screenshots), `watch/` (legacy watcher) |
| UI | `android/third_party/the-mechanics` | The Mechanics design system (git submodule, as in b-ring); `ui/Components.kt` mirrors b-ring's |

After cloning: `git submodule update --init`. Gradle runs `android/build-rust.sh` (cargo-ndk, NDK 30, API 30) in `preBuild`;
`jniLibs/` and `src/generated/` are generated and gitignored.

## Build and install

```bash
cargo test                                        # Rust tests (patches, PNG/JPEG/XMP)
(cd android && ./gradlew :app:testDebugUnitTest)  # Kotlin → JNA → Rust on the host; ImageIO checks the files
dist/install-android.sh --grant --run             # target: ADB_PHONE_IP:ADB_PHONE_PORT from .env
```

Requirements: Rust 1.100 (`rust-toolchain.toml`), `cargo-ndk`, `rustup target add aarch64-linux-android`,
Android SDK in `~/Android/Sdk` with NDK `30.0.16248370`, JDK 17.

## Checking on the phone

```bash
adb logcat -s Subdicta                      # captures, saves, patches, errors
exiftool -a -G1 -XMP-subdicta:all -EXIF:all pulled/<file>.webp
adb pull /sdcard/DCIM/Screenshots/<file>.jpg.xmp pulled/ && exiftool -XMP:Description pulled/<file>.jpg.xmp
```

## Notes

- The app keeps the saved text itself too, so the list still shows it after B-Ring has taken the patch.
- The core can also write the description into the image (in place, PNG `iTXt` / JPEG `APP1`, existing XMP kept);
  the app no longer uses that, it stays for tools and tests.
- Whether dictation works offline depends on the phone's speech service (e.g. the Polish language pack in Google).
