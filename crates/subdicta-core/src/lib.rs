//! Subdicta core: a screenshot's description as XMP `dc:description`, either
//! in a B-Ring metadata patch next to the image ([`patch`], what the app uses)
//! or in the image file itself (PNG `iTXt`, JPEG `APP1`).
//!
//! Byte-level only, no image decoding: pixels and every other chunk/segment
//! are copied verbatim.

pub mod capture;
mod crc;
pub mod exif;
pub mod jpeg;
pub mod patch;
pub mod png;
pub mod webp;
pub mod xmp;

#[cfg(test)]
mod tests;

use std::io::Write;
use std::path::Path;

#[derive(Debug, thiserror::Error)]
pub enum Error {
    #[error("unsupported file format (PNG, JPEG or WebP expected)")]
    Unsupported,
    #[error("malformed file: {0}")]
    Malformed(&'static str),
    #[error("description too long for a JPEG XMP segment")]
    TooLarge,
    #[error("a .xmp sidecar that is not a B-Ring patch is in the way")]
    SidecarExists,
    #[error(transparent)]
    Io(#[from] std::io::Error),
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Format {
    Png,
    Jpeg,
    Webp,
}

impl Format {
    pub fn detect(bytes: &[u8]) -> Option<Self> {
        if bytes.starts_with(&png::SIGNATURE) {
            Some(Self::Png)
        } else if bytes.starts_with(&[0xFF, 0xD8, 0xFF]) {
            Some(Self::Jpeg)
        } else if bytes.len() >= 12 && &bytes[..4] == b"RIFF" && &bytes[8..12] == b"WEBP" {
            Some(Self::Webp)
        } else {
            None
        }
    }
}

/// The image's XMP packet, if any.
pub fn xmp_packet(bytes: &[u8]) -> Result<Option<String>, Error> {
    match Format::detect(bytes).ok_or(Error::Unsupported)? {
        Format::Png => png::xmp(bytes),
        Format::Jpeg => jpeg::xmp(bytes),
        Format::Webp => webp::xmp(bytes),
    }
}

/// The description stored in an image, if any.
pub fn read_description(bytes: &[u8]) -> Result<Option<String>, Error> {
    Ok(xmp_packet(bytes)?.as_deref().and_then(xmp::description))
}

/// The image with its description set to `text`; other XMP fields are kept.
pub fn with_description(bytes: &[u8], text: &str) -> Result<Vec<u8>, Error> {
    match Format::detect(bytes).ok_or(Error::Unsupported)? {
        Format::Png => {
            let packet = xmp::set_description(png::xmp(bytes)?.as_deref(), text);
            png::with_xmp(bytes, &packet)
        }
        Format::Jpeg => {
            let packet = xmp::set_description(jpeg::xmp(bytes)?.as_deref(), text);
            jpeg::with_xmp(bytes, &packet)
        }
        Format::Webp => {
            let packet = xmp::set_description(webp::xmp(bytes)?.as_deref(), text);
            webp::with_metadata(bytes, None, &packet)
        }
    }
}

pub fn read_description_file(path: &Path) -> Result<Option<String>, Error> {
    read_description(&std::fs::read(path)?)
}

/// Sets the description of the image at `path`, in place (same inode, so the
/// MediaStore row and the file's identity stay; the mtime moves forward).
///
/// The new bytes are checked to read back before the file is touched; if the
/// write fails part-way, the original bytes are put back.
pub fn write_description_file(path: &Path, text: &str) -> Result<(), Error> {
    let old = std::fs::read(path)?;
    let new = with_description(&old, text)?;
    if read_description(&new)?.as_deref() != Some(xmp::clean(text).as_str()) {
        return Err(Error::Malformed("description did not read back"));
    }
    if let Err(e) = overwrite(path, &new) {
        let _ = overwrite(path, &old);
        return Err(e.into());
    }
    Ok(())
}

fn overwrite(path: &Path, bytes: &[u8]) -> std::io::Result<()> {
    let mut f = std::fs::OpenOptions::new()
        .write(true)
        .truncate(true)
        .open(path)?;
    f.write_all(bytes)?;
    f.sync_all()
}

/// True for a screenshot this app can describe: a PNG/JPEG in a
/// `Screenshots` folder or named `Screenshot…`, not hidden, not app-private.
pub fn is_screenshot(path: &str) -> bool {
    let lower = path.to_lowercase();
    let name = lower.rsplit('/').next().unwrap_or(&lower);
    !name.starts_with('.')
        && !lower.contains("/android/data/")
        && [".png", ".jpg", ".jpeg"].iter().any(|e| name.ends_with(e))
        && lower.contains("screenshot")
}
