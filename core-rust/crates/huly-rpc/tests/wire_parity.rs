// SPDX-License-Identifier: EPL-2.0
use huly_rpc::{Chunks, Codec, Error};
use serde_json::{Value, json};
fn mode(compress: bool) -> Codec {
    Codec::negotiate(&json!({"id":-1,"result":"hello","binary":true,"useCompression":compress}))
        .unwrap()
}
#[test]
fn msgpackr_and_raw_snappy() {
    let data: Vec<Value> = serde_json::from_str(include_str!(
        "../../../../protocol-fixtures/golden/rpc.json"
    ))
    .unwrap();
    let dir = std::path::Path::new(env!("CARGO_MANIFEST_DIR"))
        .join("../../../protocol-fixtures/golden/rpc");
    for (i, expected) in data.iter().enumerate() {
        for (ext, compressed) in [("snappy", true), ("msgpack", false)] {
            let buf = std::fs::read(dir.join(format!("{i}.{ext}"))).unwrap();
            let encoded = mode(false).encode(expected).unwrap();
            if !compressed {
                assert_eq!(encoded, buf, "record bytes {i}")
            } else {
                assert_eq!(
                    Codec::compress(&encoded).unwrap(),
                    buf,
                    "compressed bytes {i}"
                )
            }
            assert_eq!(
                &mode(compressed).decode(&buf).unwrap(),
                expected,
                "frame {i}"
            );
            for n in 0..buf.len() {
                assert!(
                    mode(compressed).decode(&buf[..n]).is_err(),
                    "{i}.{ext} at {n}"
                )
            }
        }
        let raw = mode(true).encode(expected).unwrap();
        assert_eq!(
            mode(true)
                .decode(&Codec::compress_block(&raw).unwrap())
                .unwrap(),
            *expected
        );
        assert_eq!(mode(false).decode(&raw).unwrap(), *expected);
        assert_eq!(
            mode(true).decode(&Codec::compress(&raw).unwrap()).unwrap(),
            *expected
        )
    }
}
#[test]
fn hello_and_limits() {
    let h: Value = serde_json::from_str(include_str!(
        "../../../../protocol-fixtures/golden/hello.json"
    ))
    .unwrap();
    assert_eq!(Codec::hello(), h);
    assert_eq!(
        Codec::default()
            .decode(&Codec::default().encode(&h).unwrap())
            .unwrap(),
        h
    );
    assert!(Codec::negotiate(&h).is_err());
    assert_eq!(mode(false).decode(&[0x91; 1000]), Err(Error::Size));
    for data in [
        &[0xdb, 0xff, 0xff, 0xff, 0xff][..],
        &[0xd6, 0x62, 0xff, 0xff, 0xff, 0xff],
        &[0x90, 0],
    ] {
        assert!(mode(false).decode(data).is_err())
    }
}
#[test]
fn sorted_chunks() {
    let mut c = Chunks::default();
    assert_eq!(
        c.push(json!({"chunk":{"index":1,"final":false},"result":[2]}))
            .unwrap(),
        None
    );
    let result = c
        .push(json!({"chunk":{"index":0,"final":true},"result":{"value":[1],"total":2}}))
        .unwrap()
        .unwrap();
    assert_eq!(result["value"], json!([1, 2]));
    assert_eq!(result["total"], 2)
}
