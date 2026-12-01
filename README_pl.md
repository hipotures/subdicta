# Subdicta

[English](README.md) · **Polski**

Aplikacja na Androida, która robi zrzut ekranu i pozwala powiedzieć, po co go robisz. Naciskasz
przycisk i Subdicta zapisuje ekran. Otwiera się okienko z podglądem i dyktowaniem na żywo. Mówisz,
stukasz *Save* i dostajesz **jeden plik** w `DCIM/Screenshots/`, a w nim wszystko: Twoją notatkę,
aplikację, z której pochodzi zrzut, czas, miejsce i tekst z ekranu. Nie ma plików obok ani bazy
danych, więc każdy program do zdjęć, backup czy `exiftool` widzi to wszystko.

Subdicta działa na Androidzie 11 i nowszym. Nie ma jej w Google Play: APK buduje się i instaluje
samemu (zobacz [Budowanie i instalacja](#budowanie-i-instalacja)). Jest rozwijana i testowana na Samsungu Galaxy S23 Ultra
z Androidem 17.

## Funkcje

### Robienie zrzutu
- **Trzy sposoby**, każdy włączany osobno w ustawieniach; mogą działać wszystkie naraz:
  przycisk dostępności na pasku nawigacji, boczny klawisz Samsunga + głośniej oraz kafelek
  *Screenshot* w szybkich ustawieniach (panel najpierw się zamyka, więc nie ma go na zrzucie).
  Na telefonach innych niż Samsung przełącznik bocznego klawisza nic nie robi; tam skrót dostępności
  Androida (zwykle przytrzymanie obu klawiszy głośności) ustawia się na Subdictę w ustawieniach systemu.
- **Przetrwa aktualizację.** Android przy aktualizacji aplikacji kasuje jej skróty dostępności.
  Subdicta sama przywraca te, które wybrałeś (potrzebuje do tego `WRITE_SECURE_SETTINGS`, które
  nadaje skrypt instalacyjny).
- Power + ciszej dalej robi zwykły systemowy zrzut. Android obsługuje tę kombinację, zanim dostanie
  ją jakakolwiek aplikacja, więc nie da się jej przejąć.

### Dyktowanie
- Nasłuchiwanie zaczyna się od razu po otwarciu okienka. Można też pisać.
- **Nigdy nie kończy się samo.** Długie przerwy go nie przerywają. *Pause* wstrzymuje i zostawia to,
  co już powiedziałeś; *Resume* wznawia. *Save* od razu zapisuje to, co zostało powiedziane.
- **Bez piknięć.** Subdicta sama nagrywa mikrofon i przesyła dźwięk do rozpoznawania jako jedną długą
  sesję, więc systemowe dźwięki start/stop nie odzywają się przy każdej przerwie.
- **Interpunkcja**, gdy włączone jest *Speech recognition on the phone*: rozpoznawanie na telefonie
  działa offline i wstawia kropki i przecinki. Ustawienia pokazują, które pakiety językowe są gotowe,
  i pozwalają uruchomić ich pobieranie.
- **Kilka języków** (np. `pl-PL, en-US`). Pierwszy jest domyślny, a przycisk w okienku je przełącza.
- *Enter* na klawiaturze zapisuje.

### W okienku po zrzucie
- **Save** (z notatką) albo **Skip** (zapis bez tekstu; to samo robi cofnij i stuknięcie obok okienka).
- Przyciski wybierane w ustawieniach:
  - **Crop**: ręczne wycięcie dowolnego fragmentu (niżej).
  - **Long**: długi, przewijany zrzut (niżej).
  - **Language**: zmiana języka dyktowania.
  - **Share** i **Edit**: zapis, a potem udostępnienie pliku albo otwarcie go w edytorze.
  - **Copy text**: kopiowanie rozpoznanego tekstu (OCR).
  - **Discard**: wyrzucenie zrzutu; nic się nie zapisuje.

### Kadrowanie
- **Crop at first** (ustawienie): cały ekran, ekran bez paska stanu i nawigacji albo tylko okno aplikacji.
- **Crop** w okienku otwiera zrzut z ramką. Rogi i boki ramki się ciągnie, a całą ramkę przesuwa
  przeciągnięciem w środku. Przełącznik *Full / No bars / App only* wybiera, co w ogóle jest
  na obrazku (przy *No bars* paski znikają), a ramka zostaje po przełączeniu.

### Długi zrzut
*Long* chowa okienko, sama przewija aplikację i skleja ekrany w jeden wysoki obraz. Potem okienko
wraca z tym, co już powiedziałeś.
- Przewija powolnym przesunięciem palca, zatrzymanym przed podniesieniem, żeby strona nie poleciała
  dalej rozpędem. Działa w każdej aplikacji, którą da się przewinąć palcem; nie potrzebuje obsługi
  „page down”.
- Prawdziwe przesunięcie między ekranami jest liczone z pikseli. Paski, pola tekstowe i pływające
  przyciski nad treścią są rozpoznawane i pojawiają się tylko raz, a nie na każdym ekranie.
- Kończy na końcu strony, gdy kolejny ekran nie pasuje, po 20 ekranach albo przy 16383 px (najwięcej,
  ile mieści WebP). Gdy nie da się przewinąć, komunikat mówi dlaczego.

### Plik
- **Format**: WebP bezstratny (domyślnie), PNG albo JPEG z wybraną jakością.
- **Nazwa**: `Screenshot_YYYYMMDD_HHMMSS.<ext>`. Plik jest zapisywany raz (przez MediaStore, ukryty do
  końca zapisu), więc aplikacja do backupu nigdy nie zobaczy połowy pliku ani drugiej wersji.
- **W środku** (EXIF + XMP, szczegóły niżej): notatka i jej język, aplikacja źródłowa, czas ze strefą
  czasową, GPS (opcjonalnie), rozpoznany tekst (opcjonalnie), kadrowanie, format i wersja aplikacji.
- **Schowek** (opcjonalnie, domyślnie włączony): zapisany zrzut jest kopiowany, gotowy do wklejenia na czacie.

### Poza tym
- **Rozpoznawanie tekstu (OCR)** na telefonie, offline (ML Kit, model wbudowany w aplikację). Jest opcjonalne
  i można je wyłączyć, jeśli nie chcesz tekstu w pliku. Długi zrzut jest czytany w kawałkach wielkości ekranu.
- **Lokalizacja** w EXIF, opcjonalnie.
- **Ostatnie zrzuty**: pięć ostatnich z notatkami, w aplikacji.
- **Motywy**: System, Light, Dark, Coffee (system projektowy [The Mechanics](https://github.com/hipotures/the-mechanics)).
- **Tryb legacy** (domyślnie wyłączony): opisywanie *systemowych* zrzutów. Notatka trafia wtedy do małego
  pliku-łatki obok obrazu (niżej).

### Prywatność
Subdicta sama niczego nigdzie nie wysyła. OCR działa na telefonie. Mowa trafia do rozpoznawania mowy
w telefonie: na urządzeniu, gdy włączone jest *Speech recognition on the phone*, a w przeciwnym razie do
systemowej (Google) usługi online. Ekran jest odczytywany tylko wtedy, gdy wywołasz zrzut. Usługa dostępności
odczytuje jeszcze, która aplikacja jest na wierzchu i gdzie są paski, oraz wykonuje przesunięcia przy długim zrzucie.

## Metadane w pliku

Standardowy EXIF (Make, Model, Software, DateTime/Original/Digitized z przesunięciem strefy, rozmiar w pikselach,
GPS, jeśli włączona jest *Location*) i XMP `xmp:CreateDate`, `xmp:CreatorTool`, a do tego własna przestrzeń nazw
Subdicty `xmlns:subdicta="https://github.com/hipotures/subdicta/ns/1.0/"`:

| Pole | Wartość |
|---|---|
| `subdicta:Dictation`, `subdicta:DictationLanguage` | podyktowana notatka i jej język (tylko gdy jest notatka) |
| `subdicta:SourceApp`, `subdicta:SourceAppLabel` | pakiet i nazwa aplikacji na ekranie |
| `subdicta:OcrText`, `subdicta:OcrEngine` | tekst rozpoznany na telefonie; tylko jeśli jakiś znaleziono |
| `subdicta:CapturedAt` | ISO 8601 z przesunięciem strefy |
| `subdicta:OriginalSize`, `subdicta:Crop`, `subdicta:CropRect` | rozmiar przed kadrowaniem (cały obraz przy długim zrzucie), kadrowanie (`none` / `system-bars` / `app-window` / `manual`), zachowany prostokąt |
| `subdicta:ScrollFrames` | tylko długi zrzut: ile ekranów sklejono |
| `subdicta:Format`, `subdicta:Quality` | `webp-lossless` / `png` / `jpeg` i jakość JPEG |
| `subdicta:Version` | wersja aplikacji z commitem (`0.1.<n>+<hash>`) |

WebP dostaje rozszerzony kontener (`VP8X`) z blokami `EXIF` i `XMP `, PNG `eXIf` + `iTXt`,
JPEG `APP1` Exif + `APP1` XMP. Rdzeń w Rust zapisuje to wszystko i przed zapisem pliku odczytuje z powrotem dla kontroli.

```bash
exiftool -a -G1 -XMP-subdicta:all -EXIF:all Screenshot_20261201_150929.webp
```

## Legacy: systemowe zrzuty i łatki metadanych

Domyślnie wyłączone. Po systemowym zrzucie przez 4 s widać pływający przycisk mikrofonu. Podyktowany
tekst trafia do łatki obok zrzutu, `<zrzut>.xmp`, a sam obraz nie jest zmieniany: aplikacja do backupu
(np. B-Ring) zwykle już go wysłała, a przepisanie pliku dałoby drugą kopię.

```
DCIM/Screenshots/Screenshot_20261201_121847_Google.jpg       nietknięty
DCIM/Screenshots/Screenshot_20261201_121847_Google.jpg.xmp   łatka
```

Łatka to standardowy pakiet XMP, którego `rdf:Description` ma
`xmlns:bring="https://github.com/hipotures/b-ring/ns/patch/1.0/"`, `bring:mode="patch"`,
`bring:target="<nazwa pliku>"` i `bring:createdBy="<pakiet>"`. Stosuje się tylko pola, które w niej są;
odbiorca nakłada łatkę i ją usuwa. Na jeden plik przypada jedna łatka: oczekująca łatka jest aktualizowana
na miejscu (pola innych producentów zostają), a plik `.xmp`, który nie jest taką łatką (np. sidecar
darktable), nigdy nie jest nadpisywany. Zapis jest atomowy (ukryty plik tymczasowy + zmiana nazwy).

## Architektura

| Warstwa | Gdzie | Co |
|---|---|---|
| Rdzeń w Rust | `crates/subdicta-core` | metadane zrzutu (zapis EXIF/TIFF, osadzanie w WebP/PNG/JPEG, XMP `subdicta:`), łatki XMP, testy |
| Rust ↔ Kotlin | `crates/subdicta-uniffi` | UniFFI (proc-macro) → `libsubdicta_uniffi.so` + powiązania dla Kotlina (JNA) |
| Android | `android/app` | `capture/` (usługa dostępności, kafelek, sesja zrzutu, OCR, długi zrzut, skróty), `dictate/` (okienko w Compose, kadrowanie, dyktowanie, mikrofon), `MainActivity` (uprawnienia i ustawienia), `watch/` (obserwator legacy) |
| UI | `android/third_party/the-mechanics` | system projektowy The Mechanics (submoduł git) |

Kotlin 2.4, Jetpack Compose, minSdk 30, targetSdk 36. Gradle buduje część w Rust w `preBuild`
(`android/build-rust.sh`, cargo-ndk); `jniLibs/` i `src/generated/` są generowane i ignorowane przez git.

## Budowanie i instalacja

Najprościej, na dowolnym telefonie z Androidem 11+:

```bash
git submodule update --init
(cd android && ./gradlew :app:assembleDebug)
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
```

Albo skopiuj `app-debug.apk` na telefon i go otwórz (gdy telefon zapyta, zezwól na instalowanie z tej aplikacji).

Do rozwijania, z testami i adresem telefonu w `.env`:

```bash
cargo test                                        # testy w Rust
(cd android && ./gradlew :app:testDebugUnitTest)  # Kotlin → JNA → Rust na komputerze, testy sklejania
dist/install-android.sh --grant --run             # cel adb: ADB_PHONE_IP:ADB_PHONE_PORT z .env
```

Opcje `install-android.sh`: `--release` (R8), `--grant` (nadanie uprawnień przez adb),
`--no-rust` (użycie ostatniego `.so`), `--run` (otwarcie aplikacji). Skrypt zawsze nadaje
`WRITE_SECURE_SETTINGS`, żeby aplikacja mogła przywrócić skróty po aktualizacji.

Wymagania: Rust (`rust-toolchain.toml`), `cargo-ndk`, `rustup target add aarch64-linux-android`,
Android SDK w `~/Android/Sdk` z NDK `30.0.16248370`, JDK 17.

Po pierwszej instalacji włącz *Subdicta* w *Ustawienia → Dostępność → Zainstalowane aplikacje*.
Aplikacja instalowana spoza sklepu może najpierw wymagać *Informacje o aplikacji → ⋮ → Zezwól na ustawienia
z ograniczeniami*.

```bash
adb logcat -s Subdicta    # zrzuty, długie zrzuty, zapisy, błędy
```

## Licencja

[CC0 1.0](LICENSE)
