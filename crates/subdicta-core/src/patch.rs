//! Metadata patches: the description is not written into the screenshot but
//! into a small XMP file next to it, `<name>.<ext>.xmp`, marked as a B-Ring
//! patch (`bring:mode="patch"`). B-Ring applies it to its copy of the target
//! on the Ring and then removes it, so the screenshot itself never changes
//! and is never uploaded twice.
//!
//! One patch per target: a patch that is still there is updated in place and
//! keeps the fields other producers put into it.

use std::io::Write;
use std::path::{Path, PathBuf};

use crate::{Error, xmp};

pub const NS_BRING: &str = "https://github.com/hipotures/b-ring/ns/patch/1.0/";

/// The patch file for `image`: same folder, `<file name>.xmp`.
pub fn patch_path(image: &Path) -> Result<PathBuf, Error> {
    let name = image
        .file_name()
        .and_then(|n| n.to_str())
        .ok_or(Error::Malformed("no file name"))?;
    Ok(image.with_file_name(format!("{name}.xmp")))
}

/// True if `packet` is a B-Ring patch (and not, say, a darktable sidecar).
pub fn is_patch(packet: &str) -> bool {
    packet.contains(NS_BRING) && packet.contains("bring:mode=\"patch\"")
}

/// A new patch for the file named `target`, holding only `dc:description`.
pub fn new_patch(target: &str, producer: &str, text: &str) -> String {
    let attrs = format!(
        "rdf:about=\"\" xmlns:bring=\"{NS_BRING}\" bring:mode=\"patch\" \
         bring:target=\"{}\" bring:createdBy=\"{}\"",
        xmp::escape(target),
        xmp::escape(producer),
    );
    xmp::set_description(Some(&xmp::empty_packet(&attrs)), text)
}

/// Writes (or updates) the patch for `image` with its description set to
/// `text`; returns the patch path. Written atomically (hidden temp file, then
/// rename), so a reader never sees half a patch. The image is not touched.
pub fn write_patch_file(image: &Path, producer: &str, text: &str) -> Result<PathBuf, Error> {
    let path = patch_path(image)?;
    let target = image.file_name().and_then(|n| n.to_str()).unwrap_or_default();
    let packet = match std::fs::read(&path) {
        Ok(bytes) => {
            let old = String::from_utf8(bytes).map_err(|_| Error::Malformed("patch is not UTF-8"))?;
            if !is_patch(&old) {
                return Err(Error::SidecarExists);
            }
            xmp::set_description(Some(&old), text)
        }
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => new_patch(target, producer, text),
        Err(e) => return Err(e.into()),
    };
    if xmp::description(&packet).as_deref() != Some(xmp::clean(text).as_str()) {
        return Err(Error::Malformed("description did not read back"));
    }
    let tmp = path.with_file_name(format!(".{target}.xmp.tmp"));
    let written = (|| {
        let mut f = std::fs::File::create(&tmp)?;
        f.write_all(packet.as_bytes())?;
        f.sync_all()?;
        std::fs::rename(&tmp, &path)
    })();
    if let Err(e) = written {
        let _ = std::fs::remove_file(&tmp);
        return Err(e.into());
    }
    Ok(path)
}

/// The description in the patch for `image`, if the patch (still) exists.
pub fn read_patch_file(image: &Path) -> Result<Option<String>, Error> {
    match std::fs::read_to_string(patch_path(image)?) {
        Ok(p) if is_patch(&p) => Ok(xmp::description(&p)),
        Ok(_) => Ok(None),
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => Ok(None),
        Err(e) => Err(e.into()),
    }
}
