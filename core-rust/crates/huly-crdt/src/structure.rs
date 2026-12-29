// SPDX-License-Identifier: EPL-2.0
//! Local semantic editing operations. Never replace a document to edit a sibling.
use super::*;
use yrs::{TransactionMut, XmlElementRef};

fn element<T: ReadTxn>(root: &impl XmlFragment, tx: &T, path: &[u32]) -> Result<XmlElementRef> {
    match node_at(root, tx, path)? {
        XmlOut::Element(node) => Ok(node),
        _ => Err(Error::Protocol),
    }
}
fn append(parent: &XmlElementRef, tx: &mut TransactionMut<'_>, tag: &str) -> XmlElementRef {
    parent.push_back(tx, XmlElementPrelim::empty(tag))
}
fn line(parent: &XmlElementRef, tx: &mut TransactionMut<'_>, value: &str) {
    parent.push_back(tx, XmlTextPrelim::new(value));
}
fn cell(parent: &XmlElementRef, tx: &mut TransactionMut<'_>, header: bool) {
    let cell = append(parent, tx, if header { "tableHeader" } else { "tableCell" });
    let p = append(&cell, tx, "paragraph");
    line(&p, tx, "")
}
fn row(table: &XmlElementRef, tx: &mut TransactionMut<'_>, columns: u32, header: bool) {
    let row = append(table, tx, "tableRow");
    for _ in 0..columns {
        cell(&row, tx, header)
    }
}
fn list_item(list: &XmlElementRef, tx: &mut TransactionMut<'_>, text: &str) -> Result<()> {
    let tag = match list.tag().as_ref() {
        "bulletList" | "orderedList" => "listItem",
        "taskList" => "taskItem",
        "todoList" => "todoItem",
        _ => return Err(Error::Protocol),
    };
    let item = append(list, tx, tag);
    if tag != "listItem" {
        item.insert_attribute(tx, "checked", false);
    }
    let p = append(&item, tx, "paragraph");
    line(&p, tx, text);
    Ok(())
}
fn resize(node: &XmlElementRef, tx: &mut TransactionMut<'_>, column: bool) -> Result<()> {
    let size = node.len(tx);
    if node.tag().as_ref() != "table" || !(1..=2048).contains(&size) {
        return Err(Error::Protocol);
    }
    let rows = (0..size)
        .map(|i| element(node, tx, &[i]))
        .collect::<Result<Vec<_>>>()?;
    let width = rows[0].len(tx);
    if !(1..=128).contains(&width)
        || rows
            .iter()
            .any(|r| r.tag().as_ref() != "tableRow" || r.len(tx) != width)
    {
        return Err(Error::Protocol);
    }
    if column {
        for row in rows {
            let header = element(&row, tx, &[0])?.tag().as_ref() == "tableHeader";
            cell(&row, tx, header)
        }
    } else {
        row(node, tx, width, false)
    }
    Ok(())
}
fn value<'a>(cmd: &'a V, name: &str) -> Result<&'a str> {
    cmd[name]
        .as_str()
        .filter(|s| !s.is_empty() && s.len() <= 4096)
        .ok_or(Error::Protocol)
}
/// The line can move while a picker is open. Kotlin resolves its stable
/// identity in the latest frame. Check the position and the complete text
/// before writing either half of the operation.
fn command_line(
    root: &impl XmlFragment,
    tx: &impl ReadTxn,
    cmd: &V,
) -> Result<Option<(XmlTextRef, u32)>> {
    if cmd.get("consume").is_none() {
        return Ok(None);
    }
    let expected = value(cmd, "consume")?;
    let path: Vec<u32> =
        serde_json::from_value(cmd["path"].clone()).map_err(|_| Error::Protocol)?;
    let index = u64::from(*path.first().ok_or(Error::Protocol)?) + 1;
    if !expected.starts_with('/')
        || expected.contains(['\n', '\r'])
        || cmd["index"].as_u64() != Some(index)
    {
        return Err(Error::Protocol);
    }
    let XmlOut::Text(text) = node_at(root, tx, &path)? else {
        return Err(Error::Protocol);
    };
    let mut tail = expected;
    for run in text.diff(tx, |_| ()) {
        let Out::Any(Any::String(chunk)) = run.insert else {
            return Err(Error::Protocol);
        };
        tail = tail.strip_prefix(chunk.as_ref()).ok_or(Error::Protocol)?;
    }
    if !tail.is_empty() {
        return Err(Error::Protocol);
    }
    Ok(Some((text, expected.encode_utf16().count() as u32)))
}

fn insert(root: &impl XmlFragment, tx: &mut TransactionMut<'_>, cmd: &V) -> Result<()> {
    let index = match cmd.get("index") {
        None => root.len(tx),
        Some(v) => v
            .as_u64()
            .and_then(|v| u32::try_from(v).ok())
            .filter(|n| *n <= root.len(tx))
            .ok_or(Error::Protocol)?,
    };
    let kind = value(cmd, "type")?;
    let text = cmd["text"].as_str().unwrap_or_default();
    let make = |tx: &mut TransactionMut<'_>, tag: &str| {
        root.insert(tx, index, XmlElementPrelim::empty(tag))
    };
    match kind {
        "heading" => {
            let level = cmd["level"]
                .as_u64()
                .filter(|n| (1..=3).contains(n))
                .ok_or(Error::Protocol)?;
            let block = make(tx, kind);
            block.insert_attribute(tx, "level", level as i32);
            line(&block, tx, text)
        }
        "paragraph" | "codeBlock" => {
            let block = make(tx, kind);
            if kind == "codeBlock"
                && let Some(lang) = cmd["language"].as_str()
            {
                block.insert_attribute(tx, "language", lang);
            }
            line(&block, tx, text)
        }
        "blockquote" => {
            let block = make(tx, kind);
            let p = append(&block, tx, "paragraph");
            line(&p, tx, text)
        }
        "bulletList" | "orderedList" | "taskList" | "todoList" => {
            list_item(&make(tx, kind), tx, text)?
        }
        "table" => {
            let block = make(tx, kind);
            row(&block, tx, 2, true);
            row(&block, tx, 2, false);
        }
        "horizontalRule" => {
            make(tx, kind);
        }
        "reference" | "image" => {
            let attrs = if kind == "image" {
                vec![("file-id", value(cmd, "file-id")?), ("alt", text)]
            } else {
                vec![
                    ("id", value(cmd, "id")?),
                    ("objectclass", value(cmd, "objectclass")?),
                    ("label", value(cmd, "label")?),
                ]
            };
            let p = make(tx, "paragraph");
            let node = append(&p, tx, kind);
            for (key, val) in attrs {
                node.insert_attribute(tx, key, val);
            }
            line(&p, tx, "");
        }
        _ => return Err(Error::Protocol),
    }
    Ok(())
}
impl Document {
    pub fn structure(&self, field: &str, cmd: &V) -> Result<Vec<u8>> {
        if field.is_empty() || cmd.to_string().len() > 65536 {
            return Err(Error::Size);
        }
        let root = self.doc.get_or_insert_xml_fragment(field);
        let mut tx = self.doc.transact_mut();
        let op = value(cmd, "op")?;
        if op == "insert" {
            let source = command_line(&root, &tx, cmd)?;
            // Insertion validates the requested type and attributes before
            // creating its first node. No fallible work follows the insert.
            insert(&root, &mut tx, cmd)?;
            if let Some((text, len)) = source {
                text.remove_range(&mut tx, 0, len);
            }
        } else {
            let path: Vec<u32> =
                serde_json::from_value(cmd["path"].clone()).map_err(|_| Error::Protocol)?;
            let node = element(&root, &tx, &path)?;
            match op {
                "check" if matches!(node.tag().as_ref(), "taskItem" | "todoItem") => {
                    let checked = cmd["checked"].as_bool().ok_or(Error::Protocol)?;
                    node.insert_attribute(&mut tx, "checked", checked);
                }
                "language" if node.tag().as_ref() == "codeBlock" => {
                    node.insert_attribute(&mut tx, "language", value(cmd, "language")?);
                }
                "addRow" | "addColumn" => resize(&node, &mut tx, op == "addColumn")?,
                "addItem" => list_item(&node, &mut tx, "")?,
                _ => return Err(Error::Protocol),
            }
        }
        Ok(tx.encode_update_v1())
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn sibling_edits_preserve_typed_unknown_nodes() {
        let d = Document::from_update(include_bytes!(
            "../../../../protocol-fixtures/golden/crdt/tiptap_complex_doc.bin"
        ))
        .unwrap();
        let original = d.markup("content", false).unwrap();
        for cmd in [
            json!({"op":"insert","type":"heading","level":1,"text":"One"}),
            json!({"op":"insert","type":"taskList","text":"Verify"}),
            json!({"op":"check","path":[6,0],"checked":true}),
            json!({"op":"insert","type":"table"}),
            json!({"op":"addColumn","path":[7]}),
            json!({"op":"addRow","path":[7]}),
            json!({"op":"insert","type":"reference","id":"p","objectclass":"contact:class:Person","label":"Ada"}),
        ] {
            d.structure("content", &cmd).unwrap();
        }
        let copy = Document::from_update(&d.snapshot())
            .unwrap()
            .markup("content", false)
            .unwrap();
        let blocks = &copy["content"];
        assert_eq!(blocks[4], original["content"][4]);
        assert_eq!(blocks[5]["attrs"]["level"], 1);
        assert_eq!(blocks[6]["content"][0]["attrs"]["checked"], true);
        assert_eq!(
            blocks[7]["content"][2]["content"].as_array().unwrap().len(),
            3
        );
        assert_eq!(blocks[8]["content"][0]["attrs"]["label"], "Ada");
    }
    #[test]
    fn invalid_actions_do_not_create_nodes() {
        let d = Document::new();
        for cmd in [
            json!({"op":"insert","type":"heading","level":25}),
            json!({"op":"insert","type":"reference"}),
            json!({"op":"addColumn","path":[11]}),
        ] {
            assert!(d.structure("content", &cmd).is_err());
        }
        assert_eq!(d.markup("content", false).unwrap()["content"], json!([]));
    }

    #[test]
    fn slash_insert_and_clear_share_one_delta_and_preserve_concurrent_input() {
        let doc = Document::new();
        doc.splice("body", &[], 0, 0, "/🎨").unwrap();
        let peer = Document::from_update(&doc.snapshot()).unwrap();
        let remote = peer.splice("body", &[0, 0], 3, 3, "keep").unwrap();
        let command = json!({"op":"insert","type":"image","index":1,"path":[0,0],
            "consume":"/🎨","file-id":"img-1","text":"Diagram"});
        let delta = doc.structure("body", &command).unwrap();
        let local = doc.markup("body", true).unwrap();
        assert_eq!(local["content"][0]["content"][0]["text"], "");
        assert_eq!(
            local["content"][1]["content"][0]["attrs"]["file-id"],
            "img-1"
        );
        doc.apply(&remote).unwrap();
        peer.apply(&delta).unwrap();
        peer.apply(&delta).unwrap();
        let tree = peer.markup("body", false).unwrap();
        assert_eq!(tree, doc.markup("body", false).unwrap());
        assert_eq!(tree["content"][0]["content"][0]["text"], "keep");
        assert_eq!(tree["content"].as_array().unwrap().len(), 2);
    }

    #[test]
    fn invalid_slash_operations_neither_clear_text_nor_insert_a_block() {
        let doc = Document::new();
        doc.splice("body", &[], 0, 0, "/table").unwrap();
        let old = doc.snapshot();
        for cmd in [
            json!({"op":"insert","type":"table","consume":"/t","path":[0,0],"index":1}),
            json!({"op":"insert","type":"table","consume":"/table","path":[],"index":1}),
            json!({"op":"insert","type":"image","consume":"/table","path":[0,0],"index":1}),
            json!({"op":"insert","type":"heading","level":8,"consume":"/table","path":[0,0],"index":1}),
            json!({"op":"insert","type":"table","consume":"/table","path":[0,0],"index":0}),
            json!({"op":"insert","type":"table","consume":"/table","index":1}),
        ] {
            assert!(doc.structure("body", &cmd).is_err(), "{cmd}");
            assert_eq!(doc.snapshot(), old);
        }
    }
}
