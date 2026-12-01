//! JPEG: XMP lives in an `APP1` segment that starts with the XMP namespace,
//! placed after `APP0` (JFIF) and the Exif `APP1`. Everything from `SOS` on
//! (the compressed image and any trailer) is copied byte for byte.

use crate::Error;

const XMP_HEADER: &[u8] = b"http://ns.adobe.com/xap/1.0/\0";
const EXIF_HEADER: &[u8] = b"Exif\0\0";
const APP0: u8 = 0xE0;
const APP1: u8 = 0xE1;
const SOS: u8 = 0xDA;
const EOI: u8 = 0xD9;

pub(crate) struct Segment<'a> {
    pub marker: u8,
    pub payload: &'a [u8],
    /// The whole segment, marker (and any fill bytes before it) included.
    pub raw: &'a [u8],
}

impl Segment<'_> {
    pub(crate) fn is_xmp(&self) -> bool {
        self.marker == APP1 && self.payload.starts_with(XMP_HEADER)
    }

    fn is_exif(&self) -> bool {
        self.marker == APP1 && self.payload.starts_with(EXIF_HEADER)
    }
}

/// The header segments before `SOS`, and the rest of the file from `SOS` on.
pub(crate) fn segments(bytes: &[u8]) -> Result<(Vec<Segment<'_>>, &[u8]), Error> {
    if !bytes.starts_with(&[0xFF, 0xD8]) {
        return Err(Error::Malformed("JPEG SOI"));
    }
    let mut pos = 2;
    let mut out = Vec::new();
    loop {
        if bytes.get(pos) != Some(&0xFF) {
            return Err(Error::Malformed("JPEG marker"));
        }
        // 0xFF fill bytes may precede a marker.
        let mut m = pos + 1;
        while bytes.get(m) == Some(&0xFF) {
            m += 1;
        }
        let marker = *bytes.get(m).ok_or(Error::Malformed("JPEG ends before SOS"))?;
        if marker == SOS || marker == EOI {
            return Ok((out, &bytes[pos..]));
        }
        if (0xD0..=0xD7).contains(&marker) || marker == 0x01 {
            // Stand-alone markers carry no length.
            out.push(Segment { marker, payload: &[], raw: &bytes[pos..=m] });
            pos = m + 1;
            continue;
        }
        let len = bytes
            .get(m + 1..m + 3)
            .map(|b| usize::from(u16::from_be_bytes([b[0], b[1]])))
            .filter(|&n| n >= 2)
            .ok_or(Error::Malformed("JPEG segment length"))?;
        let end = m + 1 + len;
        if end > bytes.len() {
            return Err(Error::Malformed("JPEG segment length"));
        }
        out.push(Segment { marker, payload: &bytes[m + 3..end], raw: &bytes[pos..end] });
        pos = end;
    }
}

/// The file's XMP packet, if it has one.
pub fn xmp(bytes: &[u8]) -> Result<Option<String>, Error> {
    let (segments, _) = segments(bytes)?;
    Ok(segments
        .iter()
        .find(|s| s.is_xmp())
        .and_then(|s| String::from_utf8(s.payload[XMP_HEADER.len()..].to_vec()).ok()))
}

/// `bytes` with every XMP segment replaced by one holding `packet`.
pub fn with_xmp(bytes: &[u8], packet: &str) -> Result<Vec<u8>, Error> {
    let len = u16::try_from(2 + XMP_HEADER.len() + packet.len()).map_err(|_| Error::TooLarge)?;
    let (segments, rest) = segments(bytes)?;
    let kept: Vec<_> = segments.iter().filter(|s| !s.is_xmp()).collect();
    let at = kept
        .iter()
        .take_while(|s| s.marker == APP0 || s.is_exif())
        .count();

    let mut xmp = Vec::with_capacity(usize::from(len) + 2);
    xmp.extend_from_slice(&[0xFF, APP1]);
    xmp.extend_from_slice(&len.to_be_bytes());
    xmp.extend_from_slice(XMP_HEADER);
    xmp.extend_from_slice(packet.as_bytes());

    let mut out = Vec::with_capacity(bytes.len() + xmp.len());
    out.extend_from_slice(&[0xFF, 0xD8]);
    for (i, segment) in kept.iter().enumerate() {
        if i == at {
            out.extend_from_slice(&xmp);
        }
        out.extend_from_slice(segment.raw);
    }
    if at == kept.len() {
        out.extend_from_slice(&xmp);
    }
    out.extend_from_slice(rest);
    Ok(out)
}

fn app1(header: &[u8], body: &[u8]) -> Result<Vec<u8>, Error> {
    let len = u16::try_from(2 + header.len() + body.len()).map_err(|_| Error::TooLarge)?;
    let mut out = Vec::with_capacity(usize::from(len) + 2);
    out.extend_from_slice(&[0xFF, APP1]);
    out.extend_from_slice(&len.to_be_bytes());
    out.extend_from_slice(header);
    out.extend_from_slice(body);
    Ok(out)
}

/// `bytes` with EXIF (raw TIFF; `None` keeps the current one) and XMP
/// replaced: Exif `APP1` right after `APP0`, then the XMP `APP1`.
pub fn with_metadata(bytes: &[u8], tiff: Option<&[u8]>, packet: &str) -> Result<Vec<u8>, Error> {
    let xmp = app1(XMP_HEADER, packet.as_bytes())?;
    let exif = tiff.map(|t| app1(EXIF_HEADER, t)).transpose()?;
    let (segments, rest) = segments(bytes)?;
    let kept: Vec<_> = segments
        .iter()
        .filter(|s| !s.is_xmp() && !(exif.is_some() && s.is_exif()))
        .collect();
    let at = kept.iter().take_while(|s| s.marker == APP0 || s.is_exif()).count();
    let mut out = Vec::with_capacity(bytes.len() + xmp.len() + exif.as_ref().map_or(0, Vec::len));
    out.extend_from_slice(&[0xFF, 0xD8]);
    let insert = |out: &mut Vec<u8>| {
        if let Some(e) = &exif {
            out.extend_from_slice(e);
        }
        out.extend_from_slice(&xmp);
    };
    for (i, segment) in kept.iter().enumerate() {
        if i == at {
            insert(&mut out);
        }
        out.extend_from_slice(segment.raw);
    }
    if at == kept.len() {
        insert(&mut out);
    }
    out.extend_from_slice(rest);
    Ok(out)
}
