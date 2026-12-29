// SPDX-License-Identifier: EPL-2.0
use huly_rpc::Codec;
use serde_json::json;
use snap::raw::Encoder;

#[test]
fn snappy_json_rejects_truncation_and_invalid_payloads() {
    let codec =
        Codec::negotiate(&json!({"id":-1,"result":"hello","binary":false,"useCompression":true}))
            .unwrap();
    let value = json!([{"_id":"a","title":"हिन्दी 📝","date":1762707600000u64}]);
    let mut encoder = Encoder::new();
    let data = encoder.compress_vec(value.to_string().as_bytes()).unwrap();
    assert_eq!(codec.decode(&data).unwrap(), value);
    for size in 0..data.len() {
        assert!(codec.decode(&data[..size]).is_err());
    }
    assert!(
        codec
            .decode(&encoder.compress_vec(b"invalid-json").unwrap())
            .is_err()
    );
    assert!(codec.decode(&[255, 255, 255, 255, 15]).is_err());
}
