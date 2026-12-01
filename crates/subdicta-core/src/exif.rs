//! A minimal EXIF writer: a little-endian TIFF structure with IFD0, the Exif
//! IFD and (optionally) the GPS IFD. Only what a screenshot needs; no reader.

/// What goes into EXIF.
#[derive(Debug, Clone, Default, PartialEq)]
pub struct Exif {
    pub make: String,
    pub model: String,
    pub software: String,
    /// Local time as `YYYY:MM:DD HH:MM:SS`.
    pub date_time: String,
    /// The local time's UTC offset as `+HH:MM`.
    pub offset: String,
    pub width: u32,
    pub height: u32,
    pub gps: Option<Gps>,
}

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Gps {
    pub latitude: f64,
    pub longitude: f64,
    pub altitude: Option<f64>,
}

const BYTE: u16 = 1;
const ASCII: u16 = 2;
const SHORT: u16 = 3;
const LONG: u16 = 4;
const RATIONAL: u16 = 5;
const UNDEFINED: u16 = 7;

enum Value {
    Ascii(String),
    Short(u16),
    Long(u32),
    Bytes(Vec<u8>),
    /// Opaque bytes, e.g. ExifVersion "0232" (readers show BYTE as numbers).
    Undefined(Vec<u8>),
    Rationals(Vec<(u32, u32)>),
}

impl Value {
    fn encode(&self) -> (u16, u32, Vec<u8>) {
        match self {
            Value::Ascii(s) => {
                let mut b: Vec<u8> = s.bytes().filter(|&c| c != 0).collect();
                b.push(0);
                (ASCII, b.len() as u32, b)
            }
            Value::Short(v) => (SHORT, 1, v.to_le_bytes().to_vec()),
            Value::Long(v) => (LONG, 1, v.to_le_bytes().to_vec()),
            Value::Bytes(b) => (BYTE, b.len() as u32, b.clone()),
            Value::Undefined(b) => (UNDEFINED, b.len() as u32, b.clone()),
            Value::Rationals(r) => {
                let mut b = Vec::with_capacity(r.len() * 8);
                for (n, d) in r {
                    b.extend_from_slice(&n.to_le_bytes());
                    b.extend_from_slice(&d.to_le_bytes());
                }
                (RATIONAL, r.len() as u32, b)
            }
        }
    }
}

/// Writes one IFD at `at` (offset from the TIFF header) into `out`, with its
/// out-of-line values right after it. Entries are sorted by tag.
fn ifd(out: &mut Vec<u8>, mut entries: Vec<(u16, Value)>) {
    entries.sort_by_key(|(tag, _)| *tag);
    let at = out.len();
    let mut data_at = at + 2 + entries.len() * 12 + 4;
    let mut data = Vec::new();
    out.extend_from_slice(&(entries.len() as u16).to_le_bytes());
    for (tag, value) in &entries {
        let (kind, count, bytes) = value.encode();
        out.extend_from_slice(&tag.to_le_bytes());
        out.extend_from_slice(&kind.to_le_bytes());
        out.extend_from_slice(&count.to_le_bytes());
        if bytes.len() <= 4 {
            let mut inline = bytes.clone();
            inline.resize(4, 0);
            out.extend_from_slice(&inline);
        } else {
            out.extend_from_slice(&(data_at as u32).to_le_bytes());
            data.extend_from_slice(&bytes);
            if bytes.len() % 2 == 1 {
                data.push(0);
            }
            data_at = at + 2 + entries.len() * 12 + 4 + data.len();
        }
    }
    out.extend_from_slice(&0u32.to_le_bytes()); // no next IFD
    out.extend_from_slice(&data);
}

fn dms(value: f64) -> Vec<(u32, u32)> {
    let v = value.abs();
    let deg = v.trunc();
    let min = ((v - deg) * 60.0).trunc();
    let sec = (v - deg - min / 60.0) * 3600.0;
    vec![(deg as u32, 1), (min as u32, 1), ((sec * 10_000.0).round() as u32, 10_000)]
}

/// The TIFF bytes (what JPEG puts after `Exif\0\0`, PNG in `eXIf`, WebP in `EXIF`).
pub fn tiff(e: &Exif) -> Vec<u8> {
    // Sizes are not known up front: lay out IFD0 with placeholder pointers,
    // then patch them once the sub-IFDs are placed.
    let build = |exif_at: u32, gps_at: u32| {
        let mut out = b"II*\0".to_vec();
        out.extend_from_slice(&8u32.to_le_bytes());
        let mut ifd0 = vec![
            (0x010F, Value::Ascii(e.make.clone())),
            (0x0110, Value::Ascii(e.model.clone())),
            (0x0131, Value::Ascii(e.software.clone())),
            (0x0132, Value::Ascii(e.date_time.clone())),
            (0x8769, Value::Long(exif_at)),
        ];
        if e.gps.is_some() {
            ifd0.push((0x8825, Value::Long(gps_at)));
        }
        ifd(&mut out, ifd0);
        let exif_pos = out.len() as u32;
        ifd(
            &mut out,
            vec![
                (0x9000, Value::Undefined(b"0232".to_vec())),
                (0x9003, Value::Ascii(e.date_time.clone())),
                (0x9004, Value::Ascii(e.date_time.clone())),
                (0x9010, Value::Ascii(e.offset.clone())),
                (0x9011, Value::Ascii(e.offset.clone())),
                (0xA001, Value::Short(1)), // sRGB
                (0xA002, Value::Long(e.width)),
                (0xA003, Value::Long(e.height)),
            ],
        );
        let gps_pos = out.len() as u32;
        if let Some(g) = e.gps {
            let mut entries = vec![
                (0x0000, Value::Bytes(vec![2, 3, 0, 0])),
                (0x0001, Value::Ascii(if g.latitude < 0.0 { "S" } else { "N" }.into())),
                (0x0002, Value::Rationals(dms(g.latitude))),
                (0x0003, Value::Ascii(if g.longitude < 0.0 { "W" } else { "E" }.into())),
                (0x0004, Value::Rationals(dms(g.longitude))),
            ];
            if let Some(alt) = g.altitude {
                entries.push((0x0005, Value::Bytes(vec![u8::from(alt < 0.0)])));
                entries.push((0x0006, Value::Rationals(vec![((alt.abs() * 100.0).round() as u32, 100)])));
            }
            ifd(&mut out, entries);
        }
        (out, exif_pos, gps_pos)
    };
    let (_, exif_at, gps_at) = build(0, 0);
    build(exif_at, gps_at).0
}
