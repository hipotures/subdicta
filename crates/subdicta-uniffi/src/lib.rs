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
