# Subdicta

A private Android micro-app (sideloaded over ADB): after you take a screenshot, a floating
mic button shows for 4 s. Tap it → a small dialog with live dictation (`SpeechRecognizer`,
`pl-PL`) → "Save"/Enter writes the description into **that file's** metadata as XMP
`dc:description` (PNG: `iTXt` `XML:com.adobe.xmp`, JPEG: `APP1` XMP).

## Architecture (same layout as b-ring)

| Layer | Where | What |
|---|---|---|
| Rust core | `crates/subdicta-core` | XMP parsing/injection for PNG/JPEG, screenshot path filter, tests |
| Rust ↔ Kotlin | `crates/subdicta-uniffi` | UniFFI (proc-macro) → `libsubdicta_uniffi.so` + Kotlin bindings (JNA) |
| Android | `android/app` | `ScreenshotService` (FGS + `ContentObserver`), `MicOverlay` (`SYSTEM_ALERT_WINDOW`), `DictateActivity` (translucent dialog), `MainActivity` (Compose: permissions, on/off switch, last 5 screenshots) |

Gradle runs `android/build-rust.sh` (cargo-ndk, NDK 30, API 30) in `preBuild`;
`jniLibs/` and `src/generated/` are generated and gitignored.

## Build and install

```bash
cargo test                                        # Rust tests (PNG/JPEG/XMP)
(cd android && ./gradlew :app:testDebugUnitTest)  # Kotlin → JNA → Rust on the host; ImageIO checks the files
dist/install-android.sh --grant --run             # target: ADB_PHONE_IP:ADB_PHONE_PORT from .env
```

Requirements: Rust 1.100 (`rust-toolchain.toml`), `cargo-ndk`, `rustup target add aarch64-linux-android`,
Android SDK in `~/Android/Sdk` with NDK `30.0.16248370`, JDK 17.

## Checking on the phone

```bash
adb logcat -s Subdicta                      # detections and write errors
adb pull /sdcard/Pictures/Screenshots/<file>.png pulled/ && exiftool -XMP:Description pulled/<file>.png
```

## Notes

- Writes are in place (same file/inode, the MediaStore row stays), followed by `setLastModified` + `MediaScannerConnection.scanFile`.
  A file without `IEND` (still being written) is refused; the new bytes must read back before the file is touched, and the original bytes are restored if the write fails.
- An existing XMP packet is kept; only `dc:description` is replaced or added.
- JPEG EXIF `ImageDescription` is not written (yet), only XMP.
- Whether dictation works offline depends on the phone's speech service (e.g. the Polish language pack in Google).
