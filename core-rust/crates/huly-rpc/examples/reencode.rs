// SPDX-License-Identifier: EPL-2.0
//! Demonstrate both directions of the msgpackr interoperability check.
use huly_rpc::Codec;
use serde_json::{Value, json};
use std::io::Write;
fn main() {
    let frames: Vec<Value> = serde_json::from_str(include_str!(
        "../../../../protocol-fixtures/golden/rpc.json"
    ))
    .unwrap();
    let codec =
        Codec::negotiate(&json!({"id":-1,"result":"hello","binary":true,"useCompression":true}))
            .unwrap();
    let mut out = std::io::stdout().lock();
    for frame in frames {
        let bytes = codec.encode(&frame).unwrap();
        out.write_all(&(bytes.len() as u32).to_be_bytes()).unwrap();
        out.write_all(&bytes).unwrap()
    }
}
