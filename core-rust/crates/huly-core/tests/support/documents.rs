// SPDX-License-Identifier: EPL-2.0
use huly_core::Hierarchy;
use serde_json::{Value as V, json};

pub fn fixture() -> V {
    serde_json::from_str(include_str!(
        "../../../../../protocol-fixtures/golden/document-queries.json"
    ))
    .unwrap()
}
pub fn install(data: &V, hierarchy: &mut Hierarchy) {
    for c in data["classes"].as_array().unwrap() {
        hierarchy
            .install(c[0].as_str().unwrap(), c[1].as_str().unwrap_or(""), false)
            .unwrap();
    }
}
pub fn documents(data: &V) -> Vec<V> {
    let mut rows = data["documents"].as_array().unwrap().clone();
    let mut extra = data["projection"]["row"].clone();
    extra["_id"] = json!("projection");
    extra["_class"] = json!("sample:class:Data");
    extra["space"] = json!("sample");
    extra["modifiedOn"] = json!(1);
    rows.push(extra);
    rows
}

pub fn check(data: &V, query: impl Fn(&str, &V, &V) -> Vec<V>) {
    for (i, case) in data["cases"].as_array().unwrap().iter().enumerate() {
        let rows = query(
            data["issue"].as_str().unwrap(),
            &case["filter"],
            &case["options"],
        );
        let column = |key: &str| V::Array(rows.iter().map(|v| v[key].clone()).collect());
        assert_eq!(column("_id"), case["ids"], "case {i} {}", case["filter"]);
        if let Some(expected) = case.get("resolved") {
            assert_eq!(&column("$lookup"), expected, "lookup case {i}");
        }
    }
    for case in data["projection"]["cases"].as_array().unwrap() {
        let mut row = case["data"].clone();
        row["_id"] = json!("projection");
        row["_class"] = json!("sample:class:Data");
        row["space"] = json!("sample");
        row["modifiedOn"] = json!(1);
        assert_eq!(
            query(
                "sample:class:Data",
                &json!({}),
                &json!({"projection":case["projection"]})
            ),
            vec![row],
            "{}",
            case["projection"]
        );
    }
}
