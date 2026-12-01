//! PNG: XMP lives in an uncompressed `iTXt` chunk keyed `XML:com.adobe.xmp`,
//! written right after `IHDR`. Every other chunk is copied byte for byte.

use crate::Error;
use crate::crc::crc32;

pub const SIGNATURE: [u8; 8] = [0x89, b'P', b'N', b'G', b'\r', b'\n', 0x1A, b'\n'];
const XMP_KEYWORD: &[u8] = b"XML:com.adobe.xmp";

pub(crate) struct Chunk<'a> {
    pub kind: &'a [u8],
    pub data: &'a [u8],
    /// The whole chunk: length, type, data and CRC.
    pub raw: &'a [u8],
}

impl Chunk<'_> {
    fn is_xmp(&self) -> bool {
        self.kind == b"iTXt"
            && self.data.starts_with(XMP_KEYWORD)
            && self.data.get(XMP_KEYWORD.len()) == Some(&0)
    }
}

/// The chunks up to and including `IEND`, and whatever trails it. A file
/// without `IEND` (still being written, or cut short) is an error, so it is
/// never rewritten.
pub(crate) fn chunks(bytes: &[u8]) -> Result<(Vec<Chunk<'_>>, &[u8]), Error> {
    if !bytes.starts_with(&SIGNATURE) {
        return Err(Error::Malformed("PNG signature"));
    }
    let mut pos = SIGNATURE.len();
    let mut out = Vec::new();
    loop {
        let header = bytes
            .get(pos..pos + 8)
            .ok_or(Error::Malformed("PNG ends before IEND"))?;
        let len = u32::from_be_bytes(header[..4].try_into().expect("4 bytes")) as usize;
        let end = (pos + 12)
            .checked_add(len)
            .filter(|&e| e <= bytes.len())
            .ok_or(Error::Malformed("PNG chunk length"))?;
        let chunk = Chunk {
            kind: &header[4..8],
            data: &bytes[pos + 8..end - 4],
            raw: &bytes[pos..end],
        };
        let last = chunk.kind == b"IEND";
        out.push(chunk);
        pos = end;
        if last {
            return Ok((out, &bytes[pos..]));
        }
    }
}

/// The text of an XMP `iTXt` chunk; `None` when it is zlib-compressed.
fn xmp_text(data: &[u8]) -> Result<Option<String>, Error> {
    let bad = || Error::Malformed("PNG iTXt chunk");
    let rest = &data[XMP_KEYWORD.len() + 1..];
    let (&compressed, rest) = rest.split_first().ok_or_else(bad)?;
    let (_method, rest) = rest.split_first().ok_or_else(bad)?;
    if compressed != 0 {
        return Ok(None);
    }
    let mut parts = rest.splitn(3, |&b| b == 0);
    let _language = parts.next();
    let _translated = parts.next().ok_or_else(bad)?;
    let text = parts.next().ok_or_else(bad)?;
    String::from_utf8(text.to_vec()).map(Some).map_err(|_| bad())
}

/// The file's XMP packet, if it has a readable one.
pub fn xmp(bytes: &[u8]) -> Result<Option<String>, Error> {
    let (chunks, _) = chunks(bytes)?;
    for chunk in chunks.iter().filter(|c| c.is_xmp()) {
        if let Some(text) = xmp_text(chunk.data)? {
            return Ok(Some(text));
        }
    }
    Ok(None)
}

/// `bytes` with every XMP chunk replaced by one holding `packet`.
pub fn with_xmp(bytes: &[u8], packet: &str) -> Result<Vec<u8>, Error> {
    let (chunks, tail) = chunks(bytes)?;
    if chunks.first().is_none_or(|c| c.kind != b"IHDR") {
        return Err(Error::Malformed("PNG without IHDR first"));
    }
    let mut out = Vec::with_capacity(bytes.len() + packet.len() + 64);
    out.extend_from_slice(&SIGNATURE);
    for (i, chunk) in chunks.iter().enumerate() {
        if chunk.is_xmp() {
            continue;
        }
        out.extend_from_slice(chunk.raw);
        if i == 0 {
            out.extend_from_slice(&itxt_chunk(packet));
        }
    }
    out.extend_from_slice(tail);
    Ok(out)
}

fn itxt_chunk(packet: &str) -> Vec<u8> {
    let mut data = Vec::with_capacity(XMP_KEYWORD.len() + 5 + packet.len());
    data.extend_from_slice(XMP_KEYWORD);
    // Keyword NUL, uncompressed, method 0, empty language NUL, empty translated keyword NUL.
    data.extend_from_slice(&[0, 0, 0, 0, 0]);
    data.extend_from_slice(packet.as_bytes());
    let mut out = Vec::with_capacity(data.len() + 12);
    out.extend_from_slice(&(data.len() as u32).to_be_bytes());
    out.extend_from_slice(b"iTXt");
    out.extend_from_slice(&data);
    out.extend_from_slice(&crc32(&[b"iTXt", &data]).to_be_bytes());
    out
}

/// `bytes` with EXIF (`eXIf`, raw TIFF; `None` keeps the current one) and XMP
/// replaced, both placed right after `IHDR`.
pub fn with_metadata(bytes: &[u8], tiff: Option<&[u8]>, packet: &str) -> Result<Vec<u8>, Error> {
    let (chunks, tail) = chunks(bytes)?;
    if chunks.first().is_none_or(|c| c.kind != b"IHDR") {
        return Err(Error::Malformed("PNG without IHDR first"));
    }
    let mut out = Vec::with_capacity(bytes.len() + packet.len() + 1024);
    out.extend_from_slice(&SIGNATURE);
    for (i, chunk) in chunks.iter().enumerate() {
        if chunk.is_xmp() || (tiff.is_some() && chunk.kind == b"eXIf") {
            continue;
        }
        out.extend_from_slice(chunk.raw);
        if i == 0 {
            if let Some(t) = tiff {
                out.extend_from_slice(&raw_chunk(b"eXIf", t));
            }
            out.extend_from_slice(&itxt_chunk(packet));
        }
    }
    out.extend_from_slice(tail);
    Ok(out)
}

fn raw_chunk(kind: &[u8; 4], data: &[u8]) -> Vec<u8> {
    let mut out = Vec::with_capacity(data.len() + 12);
    out.extend_from_slice(&(data.len() as u32).to_be_bytes());
    out.extend_from_slice(kind);
    out.extend_from_slice(data);
    out.extend_from_slice(&crc32(&[kind, data]).to_be_bytes());
    out
}
