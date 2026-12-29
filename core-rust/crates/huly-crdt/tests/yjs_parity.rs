// SPDX-License-Identifier: EPL-2.0
use huly_crdt::{Document, wire::*};
use serde_json::Value as V;
fn fixture(name: &str) -> Vec<u8> {
    std::fs::read(
        std::path::Path::new(env!("CARGO_MANIFEST_DIR"))
            .join("../../../protocol-fixtures/golden/crdt")
            .join(name),
    )
    .unwrap()
}
fn initial() -> Document {
    Document::from_update(&fixture("tiptap_complex_doc.bin")).unwrap()
}
#[test]
fn projection_replay_and_delta() {
    let base = initial();
    let original: V = serde_json::from_slice(&fixture("tiptap_complex_doc.json")).unwrap();
    assert_eq!(base.markup("content", false).unwrap(), original);
    let expected: V = serde_json::from_slice(&fixture("merged.json")).unwrap();
    for order in [[0, 1, 0], [1, 0, 1]] {
        let doc = initial();
        for i in order {
            doc.apply(&fixture(&format!("peer{i}.bin"))).unwrap()
        }
        assert_eq!(doc.markup("content", false).unwrap(), expected);
        let copy = Document::from_update(&doc.snapshot()).unwrap();
        assert_eq!(copy.markup("content", false).unwrap(), expected);
        let replica = initial();
        replica
            .apply(&copy.delta(&replica.vector()).unwrap())
            .unwrap();
        assert_eq!(replica.markup("content", false).unwrap(), expected)
    }
}
#[test]
fn hocuspocus() {
    let name = "workspace|document:class:Document|doc|content";
    for f in [
        "Authentication",
        "SyncStepOne",
        "SyncStepTwo",
        "Update",
        "Awareness",
    ] {
        let raw = fixture(&format!("{f}.bin"));
        let msg = parse(name, &raw).unwrap();
        assert_eq!(encode(name, msg), raw);
        for n in 0..raw.len() {
            assert!(parse(name, &raw[..n]).is_err(), "{f} at {n}")
        }
    }
    assert_eq!(
        encode(name, Frame::Step1(&initial().vector())),
        fixture("SyncStepOne.bin")
    )
}
#[test]
fn caret_and_unknown_blocks() {
    let d = initial();
    let sibling = initial();
    let cursor = d.anchor("content", &[0, 0], 3).unwrap();
    d.apply(&sibling.splice("content", &[0, 0], 0, 0, "👋").unwrap())
        .unwrap();
    assert_eq!(d.offset(&cursor), Some(5));
    assert!(d.splice("content", &[0, 0], 1, 2, "bad").is_err());
    d.format("content", &[0, 0], 2, 4, "bold", true).unwrap();
    let ast = d.markup("content", false).unwrap();
    assert_eq!(ast["content"][4]["attrs"]["vendor"]["version"], 2);
    assert_eq!(ast["content"][0]["content"][1]["marks"][0]["type"], "bold")
}
