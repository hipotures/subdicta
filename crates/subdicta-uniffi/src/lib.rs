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
            subdicta_core::Error::Malformed(_) | subdicta_core::Error::TooLarge => {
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
