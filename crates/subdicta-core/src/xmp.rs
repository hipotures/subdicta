//! The XMP packet: just enough XML to set and read `dc:description`.
//!
//! Not a general XML parser. An existing packet (from another app) is kept and
//! only its `dc:description` is replaced or added; without one a minimal
//! packet is written.

pub const NS_DC: &str = "http://purl.org/dc/elements/1.1/";

/// `text` as it will be stored: characters XML 1.0 cannot hold are dropped.
pub fn clean(text: &str) -> String {
    text.chars()
        .filter(|&c| c >= ' ' || matches!(c, '\t' | '\n' | '\r'))
        .collect()
}

pub fn escape(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    for c in clean(text).chars() {
        match c {
            '&' => out.push_str("&amp;"),
            '<' => out.push_str("&lt;"),
            '>' => out.push_str("&gt;"),
            '"' => out.push_str("&quot;"),
            '\'' => out.push_str("&apos;"),
            // A raw CR would be normalised to LF by XML parsers.
            '\r' => out.push_str("&#13;"),
            c => out.push(c),
        }
    }
    out
}

pub fn unescape(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    let mut rest = text;
    while let Some(amp) = rest.find('&') {
        out.push_str(&rest[..amp]);
        rest = &rest[amp..];
        let Some(semi) = rest.find(';') else { break };
        let entity = &rest[1..semi];
        let decoded = match entity {
            "amp" => Some('&'),
            "lt" => Some('<'),
            "gt" => Some('>'),
            "quot" => Some('"'),
            "apos" => Some('\''),
            _ => entity
                .strip_prefix("#x")
                .or_else(|| entity.strip_prefix("#X"))
                .and_then(|h| u32::from_str_radix(h, 16).ok())
                .or_else(|| entity.strip_prefix('#').and_then(|d| d.parse().ok()))
                .and_then(char::from_u32),
        };
        match decoded {
            Some(c) => {
                out.push(c);
                rest = &rest[semi + 1..];
            }
            None => {
                out.push('&');
                rest = &rest[1..];
            }
        }
    }
    out.push_str(rest);
    out
}

fn description_element(text: &str) -> String {
    format!(
        "<dc:description xmlns:dc=\"{NS_DC}\"><rdf:Alt><rdf:li xml:lang=\"x-default\">{}</rdf:li></rdf:Alt></dc:description>",
        escape(text)
    )
}

/// An XMP packet with one empty `rdf:Description` carrying `attrs`.
pub fn empty_packet(attrs: &str) -> String {
    format!(
        "<?xpacket begin=\"\u{FEFF}\" id=\"W5M0MpCehiHzreSzNTczkc9d\"?>\n\
         <x:xmpmeta xmlns:x=\"adobe:ns:meta/\">\n\
         <rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">\n\
         <rdf:Description {attrs}></rdf:Description>\n\
         </rdf:RDF>\n\
         </x:xmpmeta>\n\
         <?xpacket end=\"w\"?>"
    )
}

/// A minimal packet holding only `dc:description`.
pub fn new_packet(text: &str) -> String {
    set_description(Some(&empty_packet("rdf:about=\"\"")), text)
}

/// `existing` with its `dc:description` set to `text` (replaced or added),
/// or a new packet when there is none to edit.
pub fn set_description(existing: Option<&str>, text: &str) -> String {
    let element = description_element(text);
    if let Some(p) = existing {
        const CLOSE: &str = "</dc:description>";
        if let (Some(start), Some(end)) = (p.find("<dc:description"), p.find(CLOSE))
            && start < end
        {
            let end = end + CLOSE.len();
            return format!("{}{element}{}", &p[..start], &p[end..]);
        }
        if let Some(start) = p.find("<rdf:Description")
            && let Some(gt) = p[start..].find('>')
        {
            let gt = start + gt;
            if p[..gt].ends_with('/') {
                // `<rdf:Description .../>`: open it up.
                return format!("{}>{element}</rdf:Description>{}", &p[..gt - 1], &p[gt + 1..]);
            }
            return format!("{}{element}{}", &p[..=gt], &p[gt + 1..]);
        }
    }
    new_packet(text)
}

/// The `dc:description` of a packet (its `x-default` / first `rdf:li`).
pub fn description(packet: &str) -> Option<String> {
    let start = packet.find("<dc:description")?;
    let rest = &packet[start..];
    let inner = &rest[..rest.find("</dc:description>")?];
    let body = match inner.find("<rdf:li") {
        Some(li) => {
            let li = &inner[li..];
            let gt = li.find('>')?;
            if li[..gt].ends_with('/') {
                return Some(String::new());
            }
            let content = &li[gt + 1..];
            &content[..content.find("</rdf:li>")?]
        }
        None => inner[inner.find('>')? + 1..].trim(),
    };
    Some(unescape(body))
}
