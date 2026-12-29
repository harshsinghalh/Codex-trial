// SPDX-License-Identifier: EPL-2.0
//! Native Yjs v1 state, lossless projection, and UTF-16 edits.
mod awareness;
pub mod client;
mod structure;
pub mod wire;
use huly_rpc::{Error, MAX, Result};
use serde_json::{Map, Value as V, json};
pub use yrs::updates::encoder::Encode as EncodeV1;
use yrs::{
    Any, Assoc, Doc, IndexedSequence, OffsetKind, Options, Out, ReadTxn, StateVector, StickyIndex,
    Text, Transact, Update, Xml, XmlElementPrelim, XmlFragment, XmlOut, XmlTextPrelim, XmlTextRef,
    types::{Attrs, ToJson},
    updates::decoder::Decode,
};
pub struct Document {
    doc: Doc,
}
fn as_json(a: Any) -> Result<V> {
    let mut text = String::new();
    a.to_json(&mut text);
    serde_json::from_str(&text).map_err(|_| Error::Protocol)
}
fn mark_name(key: &str) -> &str {
    if let Some((name, tail)) = key.rsplit_once("--")
        && tail.len() == 8
        && tail
            .bytes()
            .all(|c| c.is_ascii_alphanumeric() || b"+/=".contains(&c))
    {
        name
    } else {
        key
    }
}
fn children(
    root: &impl XmlFragment,
    tx: &impl ReadTxn,
    depth: usize,
    display: bool,
) -> Result<Vec<V>> {
    if depth > 72 {
        return Err(Error::Size);
    }
    let mut array = vec![];
    for part in root.children(tx) {
        let key = serde_json::to_string(&part.id()).map_err(|_| Error::Protocol)?;
        match part {
            XmlOut::Element(el) => {
                let mut row = json!({"type":el.tag().as_ref()});
                if display {
                    row["key"] = json!(key)
                }
                let mut attrs = Map::new();
                for (k, v) in el.attributes(tx) {
                    attrs.insert(k.into(), as_json(v.to_json(tx))?);
                }
                if !attrs.is_empty() {
                    row["attrs"] = V::Object(attrs)
                }
                let nested = children(&el, tx, depth + 1, display)?;
                // Huly tests XML child count even when an empty text node emits no runs.
                if el.len(tx) > 0 {
                    row["content"] = V::Array(nested)
                }
                array.push(row)
            }
            XmlOut::Text(txt) => {
                let mut offset = 0usize;
                let runs = txt.diff(tx, |_| ());
                if runs.is_empty() && display {
                    array.push(json!({"type":"text","text":"","key":key,"offset":0}))
                }
                for run in runs {
                    let Out::Any(Any::String(raw)) = run.insert else {
                        if display {
                            array.push(json!({"type":"unsupportedText","key":key,"offset":offset}));
                            continue;
                        }
                        return Err(Error::Protocol);
                    };
                    let mut row = json!({"type":"text","text":raw.as_ref()});
                    if display {
                        row["key"] = json!(key);
                        row["offset"] = json!(offset)
                    }
                    offset += raw.encode_utf16().count();
                    let mut marks = vec![];
                    for (name, value) in run.attributes.into_iter().flat_map(|m| *m) {
                        marks.push(json!({"type":mark_name(&name),"attrs":as_json(value)?}))
                    }
                    marks.sort_by(|a, b| a["type"].as_str().cmp(&b["type"].as_str()));
                    if !marks.is_empty() {
                        row["marks"] = V::Array(marks)
                    }
                    array.push(row)
                }
            }
            XmlOut::Fragment(f) => array.extend(children(&f, tx, depth + 1, display)?),
        }
    }
    Ok(array)
}
fn node_at(root: &impl XmlFragment, tx: &impl ReadTxn, path: &[u32]) -> Result<XmlOut> {
    if path.is_empty() || path.len() > 72 {
        return Err(Error::Protocol);
    }
    let mut node = root.get(tx, path[0]).ok_or(Error::Protocol)?;
    for &i in &path[1..] {
        let XmlOut::Element(el) = node else {
            return Err(Error::Protocol);
        };
        node = el.get(tx, i).ok_or(Error::Protocol)?
    }
    Ok(node)
}
fn span(txt: &XmlTextRef, tx: &impl ReadTxn, start: u32, end: u32) -> Result<()> {
    if start > end {
        return Err(Error::Protocol);
    }
    let mut pos = 0u32;
    let mut left = start == 0;
    let mut right = end == 0;
    for run in txt.diff(tx, |_| ()) {
        let Out::Any(Any::String(s)) = run.insert else {
            return Err(Error::Protocol);
        };
        for c in s.chars() {
            pos += c.len_utf16() as u32;
            left |= pos == start;
            right |= pos == end;
        }
    }
    if left && right {
        Ok(())
    } else {
        Err(Error::Protocol)
    }
}
impl Document {
    pub fn new() -> Self {
        Self {
            doc: Doc::with_options(Options {
                offset_kind: OffsetKind::Utf16,
                ..Default::default()
            }),
        }
    }
    pub fn from_update(update: &[u8]) -> Result<Self> {
        let d = Self::new();
        d.apply(update)?;
        Ok(d)
    }
    pub fn apply(&self, bytes: &[u8]) -> Result<()> {
        if bytes.is_empty() || bytes.len() > MAX {
            return Err(Error::Size);
        }
        let update = Update::decode_v1(bytes).map_err(|_| Error::Protocol)?;
        self.doc
            .transact_mut()
            .apply_update(update)
            .map_err(|_| Error::Protocol)
    }
    pub fn vector(&self) -> Vec<u8> {
        self.doc.transact().state_vector().encode_v1()
    }
    pub fn snapshot(&self) -> Vec<u8> {
        self.doc
            .transact()
            .encode_state_as_update_v1(&StateVector::default())
    }
    pub fn delta(&self, peer: &[u8]) -> Result<Vec<u8>> {
        if peer.len() > MAX {
            return Err(Error::Size);
        }
        let vector = StateVector::decode_v1(peer).map_err(|_| Error::Protocol)?;
        Ok(self.doc.transact().encode_state_as_update_v1(&vector))
    }
    pub fn markup(&self, field: &str, display: bool) -> Result<V> {
        let root = self.doc.get_or_insert_xml_fragment(field);
        Ok(json!({"type":"doc","content":children(&root,&self.doc.transact(),0,display)?}))
    }
    pub fn splice(
        &self,
        field: &str,
        path: &[u32],
        start: u32,
        end: u32,
        text: &str,
    ) -> Result<Vec<u8>> {
        if field.is_empty() || text.len() > 1 << 20 {
            return Err(Error::Size);
        }
        let root = self.doc.get_or_insert_xml_fragment(field);
        let mut tx = self.doc.transact_mut();
        if path.is_empty() {
            let p = root.push_back(&mut tx, XmlElementPrelim::empty("paragraph"));
            p.push_back(&mut tx, XmlTextPrelim::new(text));
        } else {
            let node = node_at(&root, &tx, path)?;
            match node {
                XmlOut::Text(txt) => {
                    span(&txt, &tx, start, end)?;
                    if start < end {
                        txt.remove_range(&mut tx, start, end - start)
                    }
                    if !text.is_empty() {
                        txt.insert(&mut tx, start, text)
                    }
                }
                XmlOut::Element(el)
                    if el.len(&tx) == 0
                        && matches!(el.tag().as_ref(), "heading" | "paragraph" | "codeBlock")
                        && start == 0
                        && end == 0 =>
                {
                    el.push_back(&mut tx, XmlTextPrelim::new(text));
                }
                _ => return Err(Error::Protocol),
            }
        }
        Ok(tx.encode_update_v1())
    }
    pub fn format(
        &self,
        field: &str,
        path: &[u32],
        start: u32,
        end: u32,
        mark: &str,
        enabled: bool,
    ) -> Result<Vec<u8>> {
        if !matches!(mark, "bold" | "italic" | "underline" | "strike" | "code") || start >= end {
            return Err(Error::Protocol);
        }
        let root = self.doc.get_or_insert_xml_fragment(field);
        let mut tx = self.doc.transact_mut();
        let XmlOut::Text(txt) = node_at(&root, &tx, path)? else {
            return Err(Error::Protocol);
        };
        span(&txt, &tx, start, end)?;
        let attr = if enabled {
            Any::Map(Default::default())
        } else {
            Any::Null
        };
        txt.format(
            &mut tx,
            start,
            end - start,
            Attrs::from([(mark.into(), attr)]),
        );
        Ok(tx.encode_update_v1())
    }
    pub fn anchor(&self, field: &str, path: &[u32], offset: u32) -> Result<StickyIndex> {
        let root = self.doc.get_or_insert_xml_fragment(field);
        let mut tx = self.doc.transact_mut();
        let XmlOut::Text(txt) = node_at(&root, &tx, path)? else {
            return Err(Error::Protocol);
        };
        span(&txt, &tx, offset, offset)?;
        txt.sticky_index(&mut tx, offset, Assoc::After)
            .ok_or(Error::Protocol)
    }
    pub fn offset(&self, index: &StickyIndex) -> Option<u32> {
        index.get_offset(&self.doc.transact()).map(|o| o.index)
    }
}
impl Default for Document {
    fn default() -> Self {
        Self::new()
    }
}
