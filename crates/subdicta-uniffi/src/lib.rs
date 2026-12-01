//! UniFFI bindings: what the Android app calls in Rust.
//!
//! Proc-macro mode (no UDL). Blocking calls: Kotlin runs them off the main
//! thread. Paths are plain filesystem paths (the app holds
//! `MANAGE_EXTERNAL_STORAGE`).

uniffi::setup_scaffolding!();

use std::path::Path;

/// The one error type Kotlin sees (`MetaException`).
#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum MetaError {
    #[error("{msg}")]
    Io { msg: String },
    #[error("{msg}")]
    Unsupported { msg: String },
    #[error("{msg}")]
    Malformed { msg: String },
}

impl From<subdicta_core::Error> for MetaError {
    fn from(e: subdicta_core::Error) -> Self {
        let msg = e.to_string();
        match e {
            subdicta_core::Error::Io(_) => Self::Io { msg },
            subdicta_core::Error::Unsupported => Self::Unsupported { msg },
            subdicta_core::Error::Malformed(_)
            | subdicta_core::Error::TooLarge
            | subdicta_core::Error::SidecarExists => {
                Self::Malformed { msg }
            }
        }
    }
}

/// The version of the core library (shown in the app).
#[uniffi::export]
pub fn core_version() -> String {
    env!("CARGO_PKG_VERSION").to_owned()
}

/// True for a screenshot file the app should offer to describe.
#[uniffi::export]
pub fn is_screenshot(path: String) -> bool {
    subdicta_core::is_screenshot(&path)
}

/// The XMP `dc:description` of the PNG/JPEG at `path`, or null.
#[uniffi::export]
pub fn read_description(path: String) -> Result<Option<String>, MetaError> {
    Ok(subdicta_core::read_description_file(Path::new(&path))?)
}

/// Writes `text` as the XMP `dc:description` of the PNG/JPEG at `path`, in place.
#[uniffi::export]
pub fn write_description(path: String, text: String) -> Result<(), MetaError> {
    Ok(subdicta_core::write_description_file(Path::new(&path), &text)?)
}

/// Writes (or updates) the B-Ring metadata patch `<path>.xmp` next to the
/// image with `text` as its description; returns the patch path.
#[uniffi::export]
pub fn write_patch(path: String, producer: String, text: String) -> Result<String, MetaError> {
    let patch = subdicta_core::patch::write_patch_file(Path::new(&path), &producer, &text)?;
    Ok(patch.to_string_lossy().into_owned())
}

/// The description in the image's pending patch, or null when there is none
/// (never written, or already picked up by B-Ring).
#[uniffi::export]
pub fn read_patch(path: String) -> Result<Option<String>, MetaError> {
    Ok(subdicta_core::patch::read_patch_file(Path::new(&path))?)
}

/// Subdicta's own XMP fields for a capture (see `subdicta_core::capture`).
#[derive(uniffi::Record)]
pub struct CaptureFields {
    pub dictation: Option<String>,
    pub dictation_language: Option<String>,
    pub source_app: Option<String>,
    pub source_app_label: Option<String>,
    pub ocr_text: Option<String>,
    pub ocr_engine: Option<String>,
    pub captured_at: String,
    pub original_width: u32,
    pub original_height: u32,
    pub crop: String,
    /// left, top, right, bottom in the original screenshot; empty for none.
    pub crop_rect: Vec<u32>,
    pub format: String,
    pub quality: Option<u32>,
    /// A long (scrolling) screenshot: how many screens were stitched.
    #[uniffi(default = None)]
    pub scroll_frames: Option<u32>,
    pub version: String,
}

/// The EXIF written into a capture.
#[derive(uniffi::Record)]
pub struct ExifFields {
    pub make: String,
    pub model: String,
    pub software: String,
    /// `YYYY:MM:DD HH:MM:SS`, local time.
    pub date_time: String,
    /// `+HH:MM`.
    pub offset: String,
    pub width: u32,
    pub height: u32,
    pub latitude: Option<f64>,
    pub longitude: Option<f64>,
    pub altitude: Option<f64>,
}

/// What the app lists about a file it wrote.
#[derive(uniffi::Record)]
pub struct CaptureSummary {
    pub dictation: Option<String>,
    pub source_app_label: Option<String>,
    pub captured_at: Option<String>,
}

/// The encoded image (WebP, PNG or JPEG) with EXIF and Subdicta's XMP.
#[uniffi::export]
pub fn embed_capture(image: Vec<u8>, fields: CaptureFields, exif: ExifFields) -> Result<Vec<u8>, MetaError> {
    use subdicta_core::{capture, exif as x};
    let crop_rect = <[u32; 4]>::try_from(fields.crop_rect.as_slice()).ok();
    let c = capture::Capture {
        dictation: fields.dictation,
        dictation_language: fields.dictation_language,
        source_app: fields.source_app,
        source_app_label: fields.source_app_label,
        ocr_text: fields.ocr_text,
        ocr_engine: fields.ocr_engine,
        captured_at: fields.captured_at,
        original_width: fields.original_width,
        original_height: fields.original_height,
        crop: fields.crop,
        crop_rect,
        format: fields.format,
        quality: fields.quality,
        scroll_frames: fields.scroll_frames,
        version: fields.version,
    };
    let gps = match (exif.latitude, exif.longitude) {
        (Some(latitude), Some(longitude)) => Some(x::Gps { latitude, longitude, altitude: exif.altitude }),
        _ => None,
    };
    let e = x::Exif {
        make: exif.make,
        model: exif.model,
        software: exif.software,
        date_time: exif.date_time,
        offset: exif.offset,
        width: exif.width,
        height: exif.height,
        gps,
    };
    Ok(capture::embed(&image, &c, &e)?)
}

/// Subdicta's fields in the image at `path`, or null if it has none.
#[uniffi::export]
pub fn read_capture(path: String) -> Result<Option<CaptureSummary>, MetaError> {
    let bytes = std::fs::read(&path).map_err(subdicta_core::Error::from)?;
    Ok(subdicta_core::capture::read(&bytes)?.map(|s| CaptureSummary {
        dictation: s.dictation,
        source_app_label: s.source_app_label,
        captured_at: s.captured_at,
    }))
}
