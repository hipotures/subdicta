//! WebP: metadata lives in `EXIF` and `XMP ` chunks of the extended format,
//! which needs a `VP8X` header chunk. A simple file (`VP8 ` / `VP8L` only) is
//! turned into an extended one; image chunks are copied byte for byte.

use crate::Error;

const VP8X_ICC: u8 = 0x20;
const VP8X_ALPHA: u8 = 0x10;
const VP8X_EXIF: u8 = 0x08;
const VP8X_XMP: u8 = 0x04;

pub(crate) struct Chunk<'a> {
    pub fourcc: &'a [u8],
    pub data: &'a [u8],
    /// Header, data and padding.
    pub raw: &'a [u8],
}

pub(crate) fn chunks(bytes: &[u8]) -> Result<Vec<Chunk<'_>>, Error> {
    if bytes.len() < 12 || &bytes[..4] != b"RIFF" || &bytes[8..12] != b"WEBP" {
        return Err(Error::Malformed("WebP header"));
    }
    let riff_end = 8 + u32::from_le_bytes(bytes[4..8].try_into().expect("4 bytes")) as usize;
    if riff_end > bytes.len() {
        return Err(Error::Malformed("WebP size"));
    }
    let mut pos = 12;
    let mut out = Vec::new();
    while pos + 8 <= riff_end {
        let size = u32::from_le_bytes(bytes[pos + 4..pos + 8].try_into().expect("4 bytes")) as usize;
        let end = pos + 8 + size;
        let padded = end + (size & 1);
        if end > riff_end {
            return Err(Error::Malformed("WebP chunk size"));
        }
        out.push(Chunk {
            fourcc: &bytes[pos..pos + 4],
            data: &bytes[pos + 8..end],
            raw: &bytes[pos..padded.min(riff_end)],
        });
        pos = padded;
    }
    if out.is_empty() {
        return Err(Error::Malformed("WebP without chunks"));
    }
    Ok(out)
}

/// Canvas size and alpha of a simple (`VP8 ` / `VP8L`) image chunk.
fn canvas(chunk: &Chunk) -> Result<(u32, u32, bool), Error> {
    let d = chunk.data;
    match chunk.fourcc {
        b"VP8L" => {
            if d.len() < 5 || d[0] != 0x2F {
                return Err(Error::Malformed("VP8L header"));
            }
            let bits = u32::from_le_bytes([d[1], d[2], d[3], d[4]]);
            let w = (bits & 0x3FFF) + 1;
            let h = ((bits >> 14) & 0x3FFF) + 1;
            Ok((w, h, (bits >> 28) & 1 == 1))
        }
        b"VP8 " => {
            if d.len() < 10 || d[3..6] != [0x9D, 0x01, 0x2A] {
                return Err(Error::Malformed("VP8 header"));
            }
            let w = u32::from(u16::from_le_bytes([d[6], d[7]]) & 0x3FFF);
            let h = u32::from(u16::from_le_bytes([d[8], d[9]]) & 0x3FFF);
            Ok((w, h, false))
        }
        _ => Err(Error::Malformed("WebP image chunk")),
    }
}

fn chunk(fourcc: &[u8; 4], data: &[u8]) -> Vec<u8> {
    let mut out = Vec::with_capacity(data.len() + 9);
    out.extend_from_slice(fourcc);
    out.extend_from_slice(&(data.len() as u32).to_le_bytes());
    out.extend_from_slice(data);
    if data.len() % 2 == 1 {
        out.push(0);
    }
    out
}

/// The file's XMP packet, if it has one.
pub fn xmp(bytes: &[u8]) -> Result<Option<String>, Error> {
    Ok(chunks(bytes)?
        .iter()
        .find(|c| c.fourcc == b"XMP ")
        .and_then(|c| String::from_utf8(c.data.to_vec()).ok()))
}

/// `bytes` with its EXIF (raw TIFF, `None` keeps the current one) and XMP
/// replaced; the result is always an extended (`VP8X`) file.
pub fn with_metadata(bytes: &[u8], tiff: Option<&[u8]>, packet: &str) -> Result<Vec<u8>, Error> {
    let chunks = chunks(bytes)?;
    let old_exif = chunks.iter().find(|c| c.fourcc == b"EXIF").map(|c| c.data);
    let exif = tiff.or(old_exif);

    let (mut flags, size) = match chunks.first() {
        Some(c) if c.fourcc == b"VP8X" => {
            if c.data.len() < 10 {
                return Err(Error::Malformed("VP8X chunk"));
            }
            (c.data[0], c.data[4..10].to_vec())
        }
        Some(c) => {
            let (w, h, alpha) = canvas(c)?;
            let mut size = Vec::with_capacity(6);
            size.extend_from_slice(&(w - 1).to_le_bytes()[..3]);
            size.extend_from_slice(&(h - 1).to_le_bytes()[..3]);
            (if alpha { VP8X_ALPHA } else { 0 }, size)
        }
        None => unreachable!("chunks() refuses empty files"),
    };
    if chunks.iter().any(|c| c.fourcc == b"ICCP") {
        flags |= VP8X_ICC;
    }
    flags |= VP8X_XMP;
    if exif.is_some() {
        flags |= VP8X_EXIF;
    } else {
        flags &= !VP8X_EXIF;
    }
    let mut vp8x = vec![flags, 0, 0, 0];
    vp8x.extend_from_slice(&size);

    let mut body = chunk(b"VP8X", &vp8x);
    for c in &chunks {
        if !matches!(c.fourcc, b"VP8X" | b"EXIF" | b"XMP ") {
            body.extend_from_slice(c.raw);
        }
    }
    if let Some(t) = exif {
        body.extend_from_slice(&chunk(b"EXIF", t));
    }
    body.extend_from_slice(&chunk(b"XMP ", packet.as_bytes()));

    let mut out = Vec::with_capacity(body.len() + 12);
    out.extend_from_slice(b"RIFF");
    out.extend_from_slice(&((body.len() + 4) as u32).to_le_bytes());
    out.extend_from_slice(b"WEBP");
    out.extend_from_slice(&body);
    Ok(out)
}
