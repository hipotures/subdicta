# Subdicta

Prywatna mikroaplikacja na Androida (sideload przez ADB): po zrobieniu screenshota
na 4 s pojawia się pływający przycisk mikrofonu. Tap → okienko z dyktowaniem na żywo
(`SpeechRecognizer`, `pl-PL`) → „Zapisz”/Enter wpisuje opis do metadanych **tego pliku**
jako XMP `dc:description` (PNG: `iTXt` `XML:com.adobe.xmp`, JPEG: `APP1` XMP).

## Architektura (jak w b-ring)

| Warstwa | Gdzie | Co |
|---|---|---|
| Rust core | `crates/subdicta-core` | parsowanie/wstrzykiwanie XMP w PNG/JPEG, filtr ścieżek screenshotów, testy |
| Rust ↔ Kotlin | `crates/subdicta-uniffi` | UniFFI (proc-macro) → `libsubdicta_uniffi.so` + bindingi Kotlin (JNA) |
| Android | `android/app` | `ScreenshotService` (FGS + `ContentObserver`), `MicOverlay` (`SYSTEM_ALERT_WINDOW`), `DictateActivity` (przezroczysty dialog), `MainActivity` (Compose: uprawnienia, przełącznik, 5 ostatnich) |

`android/build-rust.sh` (cargo-ndk, NDK 30, API 30) jest wołany przez Gradle w `preBuild`;
`jniLibs/` i `src/generated/` są generowane i ignorowane przez git.

## Budowanie i instalacja

```bash
cargo test                                  # testy Rust (PNG/JPEG/XMP)
(cd android && ./gradlew :app:testDebugUnitTest)   # Kotlin → JNA → Rust na hoście, ImageIO weryfikuje pliki
dist/install-android.sh 192.168.2.100:5555 --grant --run
```

Wymagania: Rust 1.100 (`rust-toolchain.toml`), `cargo-ndk`, `rustup target add aarch64-linux-android`,
Android SDK w `~/Android/Sdk` z NDK `30.0.16248370`, JDK 17.

## Weryfikacja na telefonie

```bash
adb logcat -s Subdicta                      # wykrycia i błędy zapisu
adb pull /sdcard/Pictures/Screenshots/<plik>.png && exiftool -XMP:Description <plik>.png
```

## Uwagi

- Zapis jest w miejscu (ten sam plik/inode, wiersz MediaStore zostaje), po nim `setLastModified` + `MediaScannerConnection.scanFile`.
  Plik bez `IEND` (niedopisany) jest odrzucany; nowe bajty są weryfikowane przed nadpisaniem, a przy błędzie zapisu wracają oryginalne.
- Istniejący pakiet XMP jest zachowany — podmieniany/dodawany jest tylko `dc:description`.
- EXIF `ImageDescription` dla JPEG nie jest (jeszcze) zapisywany — tylko XMP.
- Czy rozpoznawanie działa offline, zależy od usługi mowy w telefonie (np. pakiet językowy pl w Google).
