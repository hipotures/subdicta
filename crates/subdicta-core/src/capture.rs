//! A screenshot taken by Subdicta itself: the encoded image gets its EXIF and
//! an XMP packet with Subdicta's own fields (`subdicta:`) before it is ever
//! written to storage, so the file appears once, complete.

use crate::exif::{self, Exif};
use crate::{Error, Format, jpeg, png, webp, xmp};

pub const NS_SUBDICTA: &str = "https://github.com/hipotures/subdicta/ns/1.0/";
const NS_XMP: &str = "http://ns.adobe.com/xap/1.0/";

/// Subdicta's fields. Empty / `None` fields are left out of the packet.
#[derive(Debug, Clone, Default, PartialEq)]
pub struct Capture {
    pub dictation: Option<String>,
    /// BCP 47 tag of the language the dictation was recognised in.
    pub dictation_language: Option<String>,
    pub source_app: Option<String>,
    pub source_app_label: Option<String>,
    pub ocr_text: Option<String>,
    pub ocr_engine: Option<String>,
    /// ISO 8601 with offset, e.g. `2026-12-01T13:15:00.123+01:00`.
    pub captured_at: String,
    pub original_width: u32,
    pub original_height: u32,
    /// `none`, `system-bars` or `app-window`.
    pub crop: String,
    /// The kept area in the original screenshot: left, top, right, bottom.
    pub crop_rect: Option<[u32; 4]>,
    /// e.g. `webp-lossless`, `png`, `jpeg`.
    pub format: String,
    pub quality: Option<u32>,
    /// A long (scrolling) screenshot: how many screens were stitched.
    pub scroll_frames: Option<u32>,
    /// The app that wrote the file: version and commit.
    pub version: String,
}

fn field(out: &mut String, name: &str, value: Option<&str>) {
    if let Some(v) = value.filter(|v| !v.is_empty()) {
        out.push_str(&format!("<subdicta:{name}>{}</subdicta:{name}>", xmp::escape(v)));
    }
}

/// The XMP packet for a capture.
pub fn packet(c: &Capture) -> String {
    let mut body = String::new();
    field(&mut body, "Dictation", c.dictation.as_deref());
    field(&mut body, "DictationLanguage", c.dictation_language.as_deref());
    field(&mut body, "SourceApp", c.source_app.as_deref());
    field(&mut body, "SourceAppLabel", c.source_app_label.as_deref());
    field(&mut body, "OcrText", c.ocr_text.as_deref());
    field(&mut body, "OcrEngine", c.ocr_engine.as_deref());
    field(&mut body, "CapturedAt", Some(&c.captured_at));
    field(&mut body, "OriginalSize", Some(&format!("{}x{}", c.original_width, c.original_height)));
    field(&mut body, "Crop", Some(&c.crop));
    let rect = c.crop_rect.map(|[l, t, r, b]| format!("{l},{t},{r},{b}"));
    field(&mut body, "CropRect", rect.as_deref());
    field(&mut body, "Format", Some(&c.format));
    field(&mut body, "Quality", c.quality.map(|q| q.to_string()).as_deref());
    field(&mut body, "ScrollFrames", c.scroll_frames.map(|n| n.to_string()).as_deref());
    field(&mut body, "Version", Some(&c.version));
    let attrs = format!(
        "rdf:about=\"\" xmlns:subdicta=\"{NS_SUBDICTA}\" xmlns:xmp=\"{NS_XMP}\" \
         xmp:CreateDate=\"{}\" xmp:CreatorTool=\"Subdicta {}\"",
        xmp::escape(&c.captured_at),
        xmp::escape(&c.version),
    );
    xmp::empty_packet(&attrs).replace("></rdf:Description>", &format!(">{body}</rdf:Description>"))
}

/// The encoded image (WebP, PNG or JPEG) with EXIF and the capture's XMP.
pub fn embed(image: &[u8], c: &Capture, e: &Exif) -> Result<Vec<u8>, Error> {
    let tiff = exif::tiff(e);
    let packet = packet(c);
    let out = match Format::detect(image).ok_or(Error::Unsupported)? {
        Format::Png => png::with_metadata(image, Some(&tiff), &packet)?,
        Format::Jpeg => jpeg::with_metadata(image, Some(&tiff), &packet)?,
        Format::Webp => webp::with_metadata(image, Some(&tiff), &packet)?,
    };
    if read(&out)?.as_ref() != Some(&summary(c)) {
        return Err(Error::Malformed("capture metadata did not read back"));
    }
    Ok(out)
}

/// What the app shows about a file it wrote.
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct Summary {
    pub dictation: Option<String>,
    pub source_app_label: Option<String>,
    pub captured_at: Option<String>,
}

fn summary(c: &Capture) -> Summary {
    let clean = |v: &Option<String>| v.as_deref().filter(|v| !v.is_empty()).map(xmp::clean);
    Summary {
        dictation: clean(&c.dictation),
        source_app_label: clean(&c.source_app_label),
        captured_at: Some(xmp::clean(&c.captured_at)),
    }
}

/// The text of `<subdicta:name>` in `packet`.
pub fn element(packet: &str, name: &str) -> Option<String> {
    let open = format!("<subdicta:{name}>");
    let start = packet.find(&open)? + open.len();
    let end = start + packet[start..].find(&format!("</subdicta:{name}>"))?;
    Some(xmp::unescape(&packet[start..end]))
}

/// Subdicta's fields in an image, `None` if it has no Subdicta packet.
pub fn read(image: &[u8]) -> Result<Option<Summary>, Error> {
    let Some(p) = crate::xmp_packet(image)? else { return Ok(None) };
    if !p.contains(NS_SUBDICTA) {
        return Ok(None);
    }
    Ok(Some(Summary {
        dictation: element(&p, "Dictation"),
        source_app_label: element(&p, "SourceAppLabel"),
        captured_at: element(&p, "CapturedAt"),
    }))
}
