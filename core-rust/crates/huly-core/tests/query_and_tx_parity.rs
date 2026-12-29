// SPDX-License-Identifier: EPL-2.0
use huly_core::{Error, Hierarchy, ModelDb, matches};
use serde_json::{Value as V, json};
fn reference() -> V {
    serde_json::from_str(include_str!(
        "../../../../protocol-fixtures/golden/transactions.json"
    ))
    .unwrap()
}
#[test]
fn rows_queries_conditions() {
    let r = reference();
    let mut db = ModelDb::default();
    for t in r["txs"].as_array().unwrap() {
        db.apply(t).unwrap();
        assert!(db.apply(t).unwrap().is_empty())
    }
    assert_eq!(db.rows().count(), 150);
    for doc in r["docs"].as_array().unwrap() {
        assert_eq!(db.get(doc["_id"].as_str().unwrap()), Some(doc))
    }
    for t in r["cases"].as_array().unwrap() {
        let rows = db
            .query(
                "tracker:class:Issue",
                &t["query"],
                &json!({"sort":{"number":1}}),
            )
            .unwrap();
        let ids: Vec<_> = rows.iter().map(|v| v["_id"].clone()).collect();
        assert_eq!(json!(ids), t["ids"])
    }
    for t in r["conditions"].as_array().unwrap() {
        assert_eq!(db.apply(&t["tx"]).is_ok(), t["expected"].as_bool().unwrap())
    }
    db.apply(&r["attachment"]).unwrap();
    assert_eq!(db.get("message").unwrap(), &r["attached"]);
}
#[test]
fn hierarchy_lookup_and_atomicity() {
    let mut h = Hierarchy::default();
    h.install("A", "Doc", false).unwrap();
    h.install("M", "A", true).unwrap();
    assert!(h.install("Doc", "A", false).is_err());
    let mut db = ModelDb::default();
    db.hierarchy = h;
    db.merge(json!({"_id":"b","_class":"A","name":"owner","M":{}}))
        .unwrap();
    db.merge(json!({"_id":"a","_class":"A","ref":"b"})).unwrap();
    let res = db
        .query(
            "Doc",
            &json!({"$lookup.ref.name":"owner"}),
            &json!({"lookup":{"ref":"M"}}),
        )
        .unwrap();
    assert_eq!(res.len(), 1);
    let mut t = reference()["txs"][0].clone();
    t["operations"] = json!({"x":"bad"});
    let txn = json!({"_class":"core:class:TxApplyIf","_id":"combined","txes":[t,{}]});
    assert_eq!(db.apply(&txn), Err(Error::Invalid));
    assert!(db.get("issue0").is_none());
}
#[test]
fn selectors() {
    let d = json!({"a":["one","two"],"score":7,"note":"Rust","open":true});
    for q in [
        json!({"a":{"$all":["one","two"]}}),
        json!({"$or":[{"score":{"$lt":1}},{"open":true}]}),
        json!({"note":{"$regex":"^Ru","$like":"rus%"}}),
        json!({"score":{"$in":[6,7],"$nin":[0],"$gte":7,"$lte":7,"$ne":2}}),
        json!({"missing":{"$exists":false}}),
    ] {
        assert!(matches(&d, &q).unwrap())
    }
    assert!(matches(&d, &json!({"a":{"$bad":"unknown"}})).is_err());
}

#[path = "support/documents.rs"]
mod documents;

#[test]
fn upstream_document_queries_and_projections() {
    let data = documents::fixture();
    let mut db = ModelDb::default();
    documents::install(&data, &mut db.hierarchy);
    for d in documents::documents(&data) {
        db.merge(d).unwrap();
    }
    documents::check(&data, |kind, q, o| db.query(kind, q, o).unwrap());
    assert!(db.rows().all(|v| v.get("$lookup").is_none()));
}

#[test]
fn fully_validates_filters_and_options_before_scanning() {
    let db = ModelDb::default();
    for q in [
        json!({"$or":[{},{"name":{"$regex":"["}}]}),
        json!({"$and":[{"z":2},{"name":{"$regex":true}}]}),
        json!({"name":{"$options":"i"}}),
        json!({"name":{"$regex":"abc","$options":"ii"}}),
        json!({"name":{"$regex":{"$regex":"a","$options":"i"},"$options":"m"}}),
        json!({"items":{"$size":-1}}),
        json!({"items":{"$size":{"$lt":3,"$gt":1}}}),
        json!({"n":{"$in":false}}),
        json!({"n":{"$exists":null}}),
        json!({"$unknown":1}),
        json!({"n":{"$bad":5}}),
        json!({"a..b":1}),
        json!({"title":{"$regex":"a".repeat(4097)}}),
    ] {
        assert!(db.query("task", &q, &json!({"limit":0})).is_err(), "{q}");
    }
    for o in [
        json!({"sort":{"field":2}}),
        json!({"sort":1}),
        json!({"limit":-1}),
        json!({"offset":1.1}),
        json!({"projection":{"field":true}}),
        json!({"projection":{"a.":0}}),
        json!({"lookup":{"owner":[]}}),
        json!({"lookup":{"owner":["person",1]}}),
        json!({"lookup":{"_id":{"notes":["note",""]}}}),
        json!({"lookup":{"owner":"person","_id":{"owner":"note"}}}),
    ] {
        assert!(db.query("task", &json!({}), &o).is_err(), "{o}");
    }
    let mut recursive = json!({});
    for _ in 0..40 {
        recursive = json!({"$or":[recursive]});
    }
    assert!(matches(&json!({}), &recursive).is_err());
    assert!(matches(&json!({}), &json!({"$or":[{},{"name":{"$regex":"("}}]})).is_err());
}

#[test]
fn array_references_nested_joins_and_paging_keep_only_requested_fields() {
    let mut db = ModelDb::default();
    db.hierarchy.install("staff", "person", false).unwrap();
    for row in [
        json!({"_id":"a","_class":"task","rank":3,"members":["u2","u1","missing","p","u2"],"$lookup":"old"}),
        json!({"_id":"b","_class":"task","rank":4,"members":["u1"]}),
        json!({"_id":"c","_class":"task","rank":1,"members":["u1"]}),
        json!({"_id":"u1","_class":"staff","name":"Zoë","team":"p","secret":"hidden"}),
        json!({"_id":"u2","_class":"person","name":"Jay","team":"missing"}),
        json!({"_id":"p","_class":"project","title":"Shipping"}),
        json!({"_id":"m","_class":"comment","links":["a","a","c"],"secret":"hidden"}),
    ] {
        db.merge(row).unwrap();
    }
    let options = json!({"lookup":{"members":["person",{"team":"project"}],"_id":{"refs":["comment","links"]}},
        "sort":{"rank":-1},"limit":1,"offset":1,
        "projection":{"$lookup.members.name":1,"$lookup.members.$lookup.team.title":1,"$lookup.refs._id":1}});
    let rows = db
        .query(
            "task",
            &json!({"$lookup.members.name":{"$in":["Zoë"]}}),
            &options,
        )
        .unwrap();
    assert_eq!(
        rows,
        vec![json!({"_id":"a","_class":"task","$lookup":{"members":[
        {"name":"Jay","$lookup":{}},{"name":"Zoë","$lookup":{"team":{"title":"Shipping"}}},{"name":"Jay","$lookup":{}}
    ],"refs":[{"_id":"m"}]}})]
    );
    assert_eq!(db.get("a").unwrap()["$lookup"], "old");
    let filtered = db
        .query(
            "task",
            &json!({"$lookup.members.$lookup.team.title":"Shipping"}),
            &options,
        )
        .unwrap();
    assert_eq!(filtered, rows);
    assert!(
        matches(
            &json!({"title":"Rüst-1"}),
            &json!({"title":{"$regex":"^rüst","$options":"i","$like":"RÜST__"}})
        )
        .unwrap()
    );
}

#[test]
fn nested_lookup_expansion_has_a_per_root_bound() {
    let mut db = ModelDb::default();
    db.merge(json!({"_id":"r","_class":"root","refs":["r","r","r","r"]}))
        .unwrap();
    let mut joins = json!({});
    for _ in 0..9 {
        joins = json!({"refs":["root",joins]});
    }
    assert_eq!(
        db.query("root", &json!({}), &json!({"lookup":joins})),
        Err(Error::Input)
    );
}
