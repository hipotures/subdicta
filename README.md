# Subdicta

**English** · [Polski](README_pl.md)

An Android app that takes a screenshot and lets you say why you took it. Press a button and
Subdicta captures the screen. A sheet opens with a preview and live dictation. You talk, tap
*Save*, and get **one file** in `DCIM/Screenshots/` with everything inside it: your note,
the app it came from, the time, the place and the text on the screen. There are no sidecar files
and no database, so any photo tool, backup app or `exiftool` sees all of it.

Subdicta runs on Android 11 and newer. It is not in Google Play: build the APK and install it
yourself (see [Build and install](#build-and-install)). It is developed and tested on a Samsung Galaxy S23 Ultra
with Android 17.

## Features

### Taking a screenshot
- **Three ways to trigger it**, each switchable in the settings, and they can all be on at once:
  the accessibility button in the navigation bar, Samsung's side key + volume up, and a
  *Screenshot* tile in Quick Settings (the shade closes first, so it is not in the picture).
  On phones other than Samsung the side key switch does nothing; Android's own accessibility
  shortcut there (usually holding both volume keys) can be set to Subdicta in the system settings.
- **Survives updates.** Android clears accessibility shortcuts when an app is updated. Subdicta
  puts the chosen ones back by itself (it needs `WRITE_SECURE_SETTINGS`, which the install script grants).
- Power + volume down still makes an ordinary system screenshot. Android handles it before any
  app can, so it cannot be taken over.

### Dictation
- Listening starts as soon as the sheet opens. You can also type.
- **It never stops by itself.** Long pauses do not end it. *Pause* stops listening and keeps what
  was said; *Resume* goes on. *Save* saves at once with whatever was said so far.
- **No beeps.** Subdicta records the microphone itself and streams the audio to the recognizer as
  one long session, so the system's start/stop sounds do not play at every pause.
- **Punctuation**, with *Speech recognition on the phone* on: the on-device recognizer works offline
  and puts in full stops and commas. The settings show which language packs are ready and can
  start a download.
- **Several languages** (e.g. `pl-PL, en-US`). The first one is the default, and a button on the sheet switches.
- *Enter* on the keyboard saves.

### On the sheet
- **Save** (with the note) or **Skip** (saved without text; Back or a tap outside does the same).
- Buttons you choose in the settings:
  - **Crop**: cut out any part by hand (see below).
  - **Long**: a long, scrolling screenshot (see below).
  - **Language**: switch the dictation language.
  - **Share** and **Edit**: save, then share the file or open it in an editor.
  - **Copy text**: copy the recognised (OCR) text.
  - **Discard**: drop the screenshot; nothing is saved.

### Crop
- **Crop at first** (setting): the whole screen, the screen without the status and navigation bars,
  or the app window only.
- **Crop** on the sheet opens the screenshot with a frame. Drag a corner or an edge to resize it,
  drag inside to move it. The *Full / No bars / App only* switch chooses what is shown at all
  (with *No bars* the bars are gone), and the frame is kept when you switch.

### Long screenshot
*Long* hides the sheet, scrolls the app by itself and stitches the screens into one tall image.
Then the sheet comes back with what you had already said.
- It scrolls with a slow finger swipe, held still before lifting, so the page does not fling on.
  This works in any app that scrolls under your finger; no "page down" support is needed.
- The real shift between screens is found from the pixels. Bars, text fields and floating buttons
  over the content are recognised and appear only once, not on every screen.
- It stops at the end of the page, when the next screen does not fit, at 20 screens or at
  16383 px (the most a WebP can hold). If it cannot scroll, a message says why.

### The file
- **Format**: WebP lossless (default), PNG, or JPEG with a chosen quality.
- **Name**: `Screenshot_YYYYMMDD_HHMMSS.<ext>`. It is written once (through MediaStore, pending until
  complete), so a backup app never sees half a file or a second version.
- **Inside it** (EXIF + XMP, details below): the note and its language, the source app, the time
  with the time zone, GPS (optional), the recognised text (optional), the crop, the format and the app version.
- **Clipboard** (optional, on by default): the saved screenshot is copied, ready to paste into a chat.

### Also
- **Text recognition (OCR)** on the phone, offline (ML Kit, bundled model). It is optional and can be
  turned off if you do not want the text in the file. A long screenshot is read in screen-sized parts.
- **Location** in EXIF, optional.
- **Recent screenshots**: the last five with their notes, in the app.
- **Themes**: System, Light, Dark, Coffee (the [The Mechanics](https://github.com/hipotures/the-mechanics) design system).
- **Legacy mode** (off by default): describe *system* screenshots instead. The note goes into a
  small patch file next to the image (see below).

### Privacy
Subdicta itself sends nothing anywhere. OCR runs on the phone. Speech goes to the phone's recognizer:
on-device when *Speech recognition on the phone* is on, otherwise the system's (Google's) online service.
The screen is read only when you trigger a screenshot. The accessibility service also reads which app
is in front and where the bars are, and performs the swipes of a long screenshot.

## Metadata in the file

Standard EXIF (Make, Model, Software, DateTime/Original/Digitized with offsets, pixel size,
GPS if *Location* is on) and XMP `xmp:CreateDate`, `xmp:CreatorTool`, plus Subdicta's own namespace
`xmlns:subdicta="https://github.com/hipotures/subdicta/ns/1.0/"`:

| Field | Value |
|---|---|
| `subdicta:Dictation`, `subdicta:DictationLanguage` | the dictated note and its language (only when there is a note) |
| `subdicta:SourceApp`, `subdicta:SourceAppLabel` | package and name of the app on screen |
| `subdicta:OcrText`, `subdicta:OcrEngine` | text recognised on the phone; only if any was found |
| `subdicta:CapturedAt` | ISO 8601 with offset |
| `subdicta:OriginalSize`, `subdicta:Crop`, `subdicta:CropRect` | size before cropping (the whole image for a long screenshot), crop (`none` / `system-bars` / `app-window` / `manual`), kept rectangle |
| `subdicta:ScrollFrames` | long screenshot only: how many screens were stitched |
| `subdicta:Format`, `subdicta:Quality` | `webp-lossless` / `png` / `jpeg` and JPEG quality |
| `subdicta:Version` | app version with the commit (`0.1.<n>+<hash>`) |

WebP gets an extended (`VP8X`) container with `EXIF` and `XMP ` chunks, PNG `eXIf` + `iTXt`,
JPEG `APP1` Exif + `APP1` XMP. The Rust core writes all of it and reads it back before the file is saved.

```bash
exiftool -a -G1 -XMP-subdicta:all -EXIF:all Screenshot_20261201_150929.webp
```

## Legacy: system screenshots and metadata patches

Off by default. After a system screenshot a floating mic button shows for 4 s. The dictated
text goes into a patch next to the screenshot, `<screenshot>.xmp`, and the image is not modified:
a backup app (such as B-Ring) has usually uploaded it already, and rewriting it would make a second copy.

```
DCIM/Screenshots/Screenshot_20261201_121847_Google.jpg       untouched
DCIM/Screenshots/Screenshot_20261201_121847_Google.jpg.xmp   patch
```

The patch is a standard XMP packet whose `rdf:Description` carries
`xmlns:bring="https://github.com/hipotures/b-ring/ns/patch/1.0/"`, `bring:mode="patch"`,
`bring:target="<file name>"` and `bring:createdBy="<package>"`. Only the fields present
are meant to be applied; the consumer applies the patch and removes it. There is one patch per target:
a pending patch is updated in place (other producers' fields are kept), and a `.xmp` that is not such a
patch (e.g. a darktable sidecar) is never overwritten. Writes are atomic (hidden temp file + rename).

## Architecture

| Layer | Where | What |
|---|---|---|
| Rust core | `crates/subdicta-core` | capture metadata (EXIF TIFF writer, WebP/PNG/JPEG embedding, `subdicta:` XMP), XMP patches, tests |
| Rust ↔ Kotlin | `crates/subdicta-uniffi` | UniFFI (proc-macro) → `libsubdicta_uniffi.so` + Kotlin bindings (JNA) |
| Android | `android/app` | `capture/` (accessibility service, QS tile, capture session, OCR, long screenshot, shortcuts), `dictate/` (Compose sheet, crop view, dictation, microphone), `MainActivity` (permissions and settings), `watch/` (legacy watcher) |
| UI | `android/third_party/the-mechanics` | The Mechanics design system (git submodule) |

Kotlin 2.4, Jetpack Compose, minSdk 30, targetSdk 36. Gradle builds the Rust part in `preBuild`
(`android/build-rust.sh`, cargo-ndk); `jniLibs/` and `src/generated/` are generated and gitignored.

## Build and install

The simplest way, with any Android 11+ phone:

```bash
git submodule update --init
(cd android && ./gradlew :app:assembleDebug)
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
```

Or copy `app-debug.apk` to the phone and open it (allow installing from that app when asked).

For development, with tests and the phone's address in `.env`:

```bash
cargo test                                        # Rust tests
(cd android && ./gradlew :app:testDebugUnitTest)  # Kotlin → JNA → Rust on the host, stitching tests
dist/install-android.sh --grant --run             # adb target: ADB_PHONE_IP:ADB_PHONE_PORT from .env
```

`install-android.sh` options: `--release` (R8), `--grant` (grant the runtime permissions over adb),
`--no-rust` (reuse the last `.so`), `--run` (open the app). It always grants `WRITE_SECURE_SETTINGS`,
so the app can restore its shortcuts after an update.

Requirements: Rust (`rust-toolchain.toml`), `cargo-ndk`, `rustup target add aarch64-linux-android`,
the Android SDK in `~/Android/Sdk` with NDK `30.0.16248370`, JDK 17.

After the first install, enable *Subdicta* under *Settings → Accessibility → Installed apps*.
A sideloaded app may first need *App info → ⋮ → Allow restricted settings*.

```bash
adb logcat -s Subdicta    # captures, long screenshots, saves, errors
```

## License

[CC0 1.0](LICENSE)
