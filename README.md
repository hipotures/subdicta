# Subdicta

A private Android micro-app (sideloaded over ADB): after you take a screenshot, a floating
mic button shows for 4 s. Tap it → a small dialog with live dictation (`SpeechRecognizer`,
`pl-PL`) → "Save"/Enter writes the description as XMP `dc:description` into a **metadata
patch** next to the screenshot, `<screenshot>.xmp`. The screenshot itself is not modified.

## Metadata patches (B-Ring)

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
| Rust core | `crates/subdicta-core` | XMP patches, XMP parsing/injection for PNG/JPEG, screenshot path filter, tests |
| Rust ↔ Kotlin | `crates/subdicta-uniffi` | UniFFI (proc-macro) → `libsubdicta_uniffi.so` + Kotlin bindings (JNA) |
| Android | `android/app` | `ScreenshotService` (FGS + `ContentObserver`), `MicOverlay` (`SYSTEM_ALERT_WINDOW`), `DictateActivity` (translucent dialog), `MainActivity` (Compose: permissions, on/off switch, last 5 screenshots) |

Gradle runs `android/build-rust.sh` (cargo-ndk, NDK 30, API 30) in `preBuild`;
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
adb logcat -s Subdicta                      # detections, patches written, errors
adb pull /sdcard/DCIM/Screenshots/<file>.jpg.xmp pulled/ && exiftool -XMP:Description pulled/<file>.jpg.xmp
```

## Notes

- The app keeps the saved text itself too, so the list still shows it after B-Ring has taken the patch.
- The core can also write the description into the image (in place, PNG `iTXt` / JPEG `APP1`, existing XMP kept);
  the app no longer uses that, it stays for tools and tests.
- Whether dictation works offline depends on the phone's speech service (e.g. the Polish language pack in Google).
