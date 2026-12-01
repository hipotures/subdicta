use crate::crc::crc32;
use crate::*;

const POLISH: &str = "Zażółć gęślą jaźń — <faktura> & \"cytat\" 'x'\nlinia 2";

fn png_chunk(kind: &[u8; 4], data: &[u8]) -> Vec<u8> {
    let mut out = (data.len() as u32).to_be_bytes().to_vec();
    out.extend_from_slice(kind);
    out.extend_from_slice(data);
    out.extend_from_slice(&crc32(&[kind, data]).to_be_bytes());
    out
}

/// A 1×1 grey PNG.
fn tiny_png() -> Vec<u8> {
    let mut out = png::SIGNATURE.to_vec();
    out.extend(png_chunk(b"IHDR", &[0, 0, 0, 1, 0, 0, 0, 1, 8, 0, 0, 0, 0]));
    out.extend(png_chunk(b"IDAT", &[0x78, 0x9C, 0x63, 0x60, 0x00, 0x00, 0x00, 0x02, 0x00, 0x01]));
    out.extend(png_chunk(b"IEND", &[]));
    out
}

/// SOI, APP0 (JFIF), a DQT stand-in, then SOS + scan data + EOI.
fn tiny_jpeg() -> Vec<u8> {
    let mut out = vec![0xFF, 0xD8];
    out.extend([0xFF, 0xE0, 0x00, 0x10]);
    out.extend(b"JFIF\0\x01\x01\0\0\x01\0\x01\0\0");
    out.extend([0xFF, 0xDB, 0x00, 0x04, 0x00, 0x01]);
    out.extend([0xFF, 0xDA, 0x00, 0x02, 0x12, 0x34, 0xFF, 0x00, 0x56, 0xFF, 0xD9]);
    out
}

fn assert_png_crcs(bytes: &[u8]) {
    let (chunks, _) = png::chunks(bytes).expect("parses");
    for c in chunks {
        let stored = u32::from_be_bytes(c.raw[c.raw.len() - 4..].try_into().unwrap());
        assert_eq!(stored, crc32(&[c.kind, c.data]), "CRC of {:?}", c.kind);
    }
}

#[test]
fn crc_of_iend() {
    assert_eq!(crc32(&[b"IEND"]), 0xAE42_6082);
}

#[test]
fn png_round_trip_keeps_polish_text_and_pixels() {
    let src = tiny_png();
    assert_eq!(read_description(&src).unwrap(), None);
    let out = with_description(&src, POLISH).unwrap();
    assert_eq!(read_description(&out).unwrap().as_deref(), Some(POLISH));
    assert_png_crcs(&out);
    let (chunks, _) = png::chunks(&out).unwrap();
    let kinds: Vec<_> = chunks.iter().map(|c| c.kind).collect();
    assert_eq!(kinds, [&b"IHDR"[..], b"iTXt", b"IDAT", b"IEND"]);
    let (orig, _) = png::chunks(&src).unwrap();
    assert_eq!(chunks[2].raw, orig[1].raw, "IDAT copied verbatim");
}

#[test]
fn png_rewrite_replaces_the_single_xmp_chunk() {
    let once = with_description(&tiny_png(), "pierwszy").unwrap();
    let twice = with_description(&once, "drugi").unwrap();
    assert_eq!(read_description(&twice).unwrap().as_deref(), Some("drugi"));
    let (chunks, _) = png::chunks(&twice).unwrap();
    assert_eq!(chunks.iter().filter(|c| c.kind == b"iTXt").count(), 1);
}

#[test]
fn existing_xmp_fields_are_kept() {
    let foreign = "<?xpacket begin=\"\"?><x:xmpmeta xmlns:x=\"adobe:ns:meta/\"><rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"><rdf:Description rdf:about=\"\" xmlns:xmp=\"http://ns.adobe.com/xap/1.0/\" xmp:CreatorTool=\"Pixel\"/></rdf:RDF></x:xmpmeta><?xpacket end=\"w\"?>";
    let with = png::with_xmp(&tiny_png(), foreign).unwrap();
    let out = with_description(&with, "opis").unwrap();
    let packet = png::xmp(&out).unwrap().unwrap();
    assert!(packet.contains("xmp:CreatorTool=\"Pixel\""), "{packet}");
    assert!(packet.contains("</rdf:Description>"), "{packet}");
    assert_eq!(read_description(&out).unwrap().as_deref(), Some("opis"));
    // And replacing it again edits in place.
    let again = with_description(&out, "nowy").unwrap();
    let packet = png::xmp(&again).unwrap().unwrap();
    assert_eq!(packet.matches("<dc:description").count(), 1);
    assert_eq!(read_description(&again).unwrap().as_deref(), Some("nowy"));
}

#[test]
fn truncated_png_is_refused() {
    let src = tiny_png();
    let cut = &src[..src.len() - 12];
    assert!(matches!(with_description(cut, "x"), Err(Error::Malformed(_))));
}

#[test]
fn jpeg_round_trip_places_xmp_after_app0() {
    let src = tiny_jpeg();
    let out = with_description(&src, POLISH).unwrap();
    assert_eq!(read_description(&out).unwrap().as_deref(), Some(POLISH));
    let (segments, rest) = jpeg::segments(&out).unwrap();
    let markers: Vec<_> = segments.iter().map(|s| s.marker).collect();
    assert_eq!(markers, [0xE0, 0xE1, 0xDB]);
    let (_, orig_rest) = jpeg::segments(&src).unwrap();
    assert_eq!(rest, orig_rest, "scan data copied verbatim");
    let twice = with_description(&out, "drugi").unwrap();
    let (segments, _) = jpeg::segments(&twice).unwrap();
    assert_eq!(segments.iter().filter(|s| s.is_xmp()).count(), 1);
    assert_eq!(read_description(&twice).unwrap().as_deref(), Some("drugi"));
}

#[test]
fn jpeg_description_too_long() {
    let long = "ą".repeat(40_000);
    assert!(matches!(with_description(&tiny_jpeg(), &long), Err(Error::TooLarge)));
}

#[test]
fn other_formats_are_unsupported() {
    assert!(matches!(read_description(b"GIF89a...."), Err(Error::Unsupported)));
}

#[test]
fn escaping_round_trips() {
    let text = "a & b < c > d \" e ' f \r g \u{1} h";
    let packet = xmp::new_packet(text);
    assert_eq!(xmp::description(&packet).unwrap(), xmp::clean(text));
    assert_eq!(xmp::unescape("&#261;&#x119;&bogus; & x"), "ąę&bogus; & x");
}

#[test]
fn file_write_in_place() {
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path().join("Screenshot_20261201.png");
    std::fs::write(&path, tiny_png()).unwrap();
    write_description_file(&path, POLISH).unwrap();
    assert_eq!(read_description_file(&path).unwrap().as_deref(), Some(POLISH));
}

#[test]
fn screenshot_paths() {
    assert!(is_screenshot("/storage/emulated/0/Pictures/Screenshots/Screenshot_20261201-101010.png"));
    assert!(is_screenshot("/storage/emulated/0/DCIM/Screenshots/Screenshot_20261201_101010_Chrome.jpg"));
    assert!(!is_screenshot("/storage/emulated/0/DCIM/Camera/IMG_1.jpg"));
    assert!(!is_screenshot("/storage/emulated/0/Pictures/Screenshots/.pending-1-Screenshot.png"));
    assert!(!is_screenshot("/storage/emulated/0/Pictures/Screenshots/clip.mp4"));
    assert!(!is_screenshot("/storage/emulated/0/Android/data/x/Screenshots/a.png"));
}

#[test]
fn patch_is_written_next_to_the_image_which_stays_untouched() {
    let dir = tempfile::tempdir().unwrap();
    let image = dir.path().join("Screenshot_20261201_121847_Google.jpg");
    std::fs::write(&image, tiny_jpeg()).unwrap();
    let path = patch::write_patch_file(&image, "io.github.hipotures.subdicta", POLISH).unwrap();
    assert_eq!(path, dir.path().join("Screenshot_20261201_121847_Google.jpg.xmp"));
    assert_eq!(std::fs::read(&image).unwrap(), tiny_jpeg());
    let packet = std::fs::read_to_string(&path).unwrap();
    assert!(patch::is_patch(&packet));
    assert!(packet.contains("bring:target=\"Screenshot_20261201_121847_Google.jpg\""));
    assert!(packet.contains("bring:createdBy=\"io.github.hipotures.subdicta\""));
    assert_eq!(patch::read_patch_file(&image).unwrap().as_deref(), Some(POLISH));
    // Only the patch is left: no temp file.
    assert_eq!(std::fs::read_dir(dir.path()).unwrap().count(), 2);
}

#[test]
fn patch_update_keeps_other_producers_fields() {
    let dir = tempfile::tempdir().unwrap();
    let image = dir.path().join("Screenshot_1.png");
    let path = patch::write_patch_file(&image, "first", "old").unwrap();
    let with_title = std::fs::read_to_string(&path)
        .unwrap()
        .replace("</rdf:Description>", "<dc:title>kept</dc:title></rdf:Description>");
    std::fs::write(&path, with_title).unwrap();
    patch::write_patch_file(&image, "second", "new").unwrap();
    let packet = std::fs::read_to_string(&path).unwrap();
    assert_eq!(xmp::description(&packet).as_deref(), Some("new"));
    assert!(packet.contains("<dc:title>kept</dc:title>"));
    assert!(packet.contains("bring:createdBy=\"first\""));
    assert_eq!(packet.matches("<dc:description").count(), 1);
}

#[test]
fn foreign_sidecar_is_not_overwritten() {
    let dir = tempfile::tempdir().unwrap();
    let image = dir.path().join("Screenshot_1.jpg");
    let sidecar = dir.path().join("Screenshot_1.jpg.xmp");
    let foreign = xmp::new_packet("darktable");
    std::fs::write(&sidecar, &foreign).unwrap();
    assert!(matches!(
        patch::write_patch_file(&image, "p", "x"),
        Err(Error::SidecarExists)
    ));
    assert_eq!(std::fs::read_to_string(&sidecar).unwrap(), foreign);
    assert_eq!(patch::read_patch_file(&image).unwrap(), None);
}

#[test]
fn no_patch_reads_as_none() {
    let dir = tempfile::tempdir().unwrap();
    assert_eq!(patch::read_patch_file(&dir.path().join("a.jpg")).unwrap(), None);
}
