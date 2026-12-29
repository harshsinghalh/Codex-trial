// SPDX-License-Identifier: EPL-2.0
use huly_core::{Hierarchy, ModelDb};
use huly_crypto::DatabaseKey;
use huly_storage::Store;
use serde_json::json;

#[test]
fn hierarchy_reindexes_out_of_order_children_and_rejects_cycles() {
    let mut h = Hierarchy::default();
    h.install("child", "middle", false).unwrap();
    h.install("middle", "first", false).unwrap();
    assert!(h.derived("child", "first"));
    assert!(h.install("first", "child", false).is_err());
    let snapshot = h.clone();
    h.install("middle", "second", false).unwrap();
    assert!(snapshot.derived("child", "first"));
    assert!(!snapshot.derived("child", "second"));
    assert!(!h.derived("child", "first"));
    assert!(h.derived("child", "second"));
    assert_eq!(h.classes("second").count(), 3);
    assert_eq!(h.classes("first").count(), 1);
}

#[test]
fn indexed_pages_match_the_reference_for_ties_subclasses_and_offsets() {
    let root = tempfile::tempdir().unwrap();
    let mut store = Store::open(
        &root.path().join("windows"),
        &DatabaseKey::new(&[7; 32], "test").unwrap(),
    )
    .unwrap();
    let mut model = ModelDb::default();
    for (class, filter, sort) in [
        (
            "tracker:class:Issue",
            json!({"space":"p","status":"new"}),
            json!({"rank":1}),
        ),
        (
            "tracker:class:Component",
            json!({"space":"p"}),
            json!({"_id":1}),
        ),
        (
            "tracker:class:Milestone",
            json!({"space":"p"}),
            json!({"_id":1}),
        ),
        (
            "chunter:class:ChatMessage",
            json!({"attachedTo":"room"}),
            json!({"createdOn":-1}),
        ),
        (
            "notification:class:InboxNotification",
            json!({"user":"a"}),
            json!({"modifiedOn":-1}),
        ),
    ] {
        let child = format!("{class}child");
        store.hierarchy.install(&child, class, false).unwrap();
        model.hierarchy = store.hierarchy.clone();
        let rows=(0..40).rev().map(|i|json!({
            "_id":format!("{class}-{i}"),"_class":if i%3==0{&child}else{class},
            "space":"p","status":"new","attachedTo":"room","user":"a","rank":format!("r{}",i%5),
            "modifiedOn":i%4,"createdOn":i%7
        })).collect::<Vec<_>>();
        store.merge_page(&rows).unwrap();
        for row in rows {
            model.merge(row).unwrap()
        }
        for (q, opt) in [
            (filter, json!({"limit":11,"offset":9,"sort":sort})),
            (json!({"space":"p"}), json!({"limit":15,"sort":{"rank":1}})),
            (json!({}), json!({"limit":15,"sort":{"modifiedOn":-1}})),
            (json!({}), json!({"limit":0})),
            (json!({"_id":format!("{class}-3")}), json!({})),
            (json!({"_id":"z' OR 1=1 --"}), json!({})),
            (
                json!({"$or":[{"user":"a"},{"status":"new"}]}),
                json!({"offset":2,"limit":4}),
            ),
        ] {
            let expected = model.query(class, &q, &opt).unwrap();
            assert_eq!(
                store.query(class, &q, &opt).unwrap(),
                expected,
                "{q} / {opt}"
            );
        }
    }
}

#[test]
fn broad_prefix_is_bounded_and_a_rare_older_hit_is_still_found() {
    let root = tempfile::tempdir().unwrap();
    let mut db = Store::open(
        &root.path().join("hits"),
        &DatabaseKey::new(&[2; 32], "test").unwrap(),
    )
    .unwrap();
    let docs = (0..500)
        .map(|n| {
            json!({"_id":format!("id{n}"),"_class":"tracker:class:Issue",
        "title":if n==0 { "Review original" } else { "Review current" },
        "modifiedOn":n, "identifier":format!("ABC-{n}")})
        })
        .collect::<Vec<_>>();
    db.merge_page(&docs).unwrap();
    assert!(db.search("review", 0).unwrap().is_empty());
    let hits = db.search("rev", 50).unwrap();
    assert_eq!(hits.len(), 50);
    assert_eq!(hits, db.search("rev", 50).unwrap());
    assert!(
        hits.iter()
            .all(|hit| hit["modifiedOn"].as_u64().unwrap() >= 400)
    );
    assert_eq!(db.search("rev orig", 1).unwrap()[0]["_id"], "id0");
    assert_eq!(db.search("ABC-123", 1).unwrap()[0]["_id"], "id123");
    assert!(db.search("\" OR ZZZZ", 10).unwrap().is_empty());
}

#[test]
fn tracker_view_filters_before_pagination_and_agrees_with_model() {
    let root = tempfile::tempdir().unwrap();
    let mut store = Store::open(
        &root.path().join("filtered"),
        &DatabaseKey::new(&[8; 32], "test").unwrap(),
    )
    .unwrap();
    let class = "tracker:class:Issue";
    let mut model = ModelDb::default();
    let rows = (0..1200)
        .map(|i| {
            let mut row = json!({
                "_id":format!("i{i:04}"), "_class":class, "rank": format!("r{i:04}"),
                "space": if i%5==0 {"other"} else {"p"}, "modifiedOn":i%21,
                "status":if i%2==0 {"open"} else {"closed"}, "priority":i%4,
                "component":if i>1000 {"mobile"} else {"platform"}
            });
            if i % 2 == 0 {
                row["assignee"] = json!("person");
            }
            if i % 3 == 0 {
                row["milestone"] = json!("m");
                row["dueDate"] = json!(2000 - i);
            }
            if i % 3 == 1 {
                row["milestone"] = json!(null);
            }
            row
        })
        .collect::<Vec<_>>();
    store.merge_page(&rows).unwrap();
    for row in rows {
        model.merge(row).unwrap();
    }
    for sort in [
        json!({"rank":1}),
        json!({"modifiedOn":-1}),
        json!({"dueDate":1}),
        json!({"priority":1}),
    ] {
        let opts = json!({"limit":8,"offset":2,"sort":sort});
        for filter in [
            json!({"space":"p","component":"mobile","status":"open","milestone":"m","priority":2}),
            json!({"space":"p","milestone":null}),
            json!({"space":"p","assignee":"person","priority":0}),
            json!({"space":"p","assignee":null}),
            json!({"space":"p","priority":0}),
            json!({"space":"p","component":"mobile"}),
            json!({"space":"p","component":"x' OR 1=1 --"}),
            json!({"space":"p","status":{"$in":["closed"]}}),
            json!({"space":"p","unknown":1}),
        ] {
            let expected = model.query(class, &filter, &opts).unwrap();
            if filter["component"] == "mobile" {
                assert_eq!(expected.len(), 8);
            }
            assert_eq!(
                store.query(class, &filter, &opts).unwrap(),
                expected,
                "{filter} / {opts}"
            );
        }
    }
}

#[test]
fn issue_links_match_model_across_pages_and_projects() {
    let root = tempfile::tempdir().unwrap();
    let mut store = Store::open(
        &root.path().join("relations"),
        &DatabaseKey::new(&[4; 32], "test").unwrap(),
    )
    .unwrap();
    let class = "tracker:class:Issue";
    let mut model = ModelDb::default();
    let link = json!({"_class":class,"_id":"origin"});
    let rows = (0..320)
        .map(|i| {
            let blocked = match i % 8 {
                0 => json!([link, link]),
                1 => json!([{"_id":"origin","_class":class}]),
                2 => json!([{"_id":"origin","_class":"other"}]),
                3 => json!([{"_id":"origin","_class":class,"extra":true}]),
                4 => json!([null, "invalid", 5, true]),
                5 => link.clone(),
                6 => json!("unrelated"),
                _ => json!(null),
            };
            json!({"_id":format!("i{i:03}"), "_class":class, "space":format!("p{}",i%3),
            "attachedTo":if i%2==0 {"origin"} else {"elsewhere"}, "blockedBy":blocked,
            "rank":format!("r{:03}",i%40),"modifiedOn":i})
        })
        .collect::<Vec<_>>();
    store.merge_page(&rows).unwrap();
    for row in rows {
        model.merge(row).unwrap();
    }
    for (filter, sort, count) in [
        (json!({"attachedTo":"origin"}), json!({"rank":1}), 160),
        (json!({"blockedBy":link}), json!({"_id":1}), 120),
        (
            json!({"_id":{"$in":["i316","i002","i002","i011","x' OR 1=1 --"]}}),
            json!({"_id":1}),
            3,
        ),
    ] {
        let all = model.query(class, &filter, &json!({"sort":sort})).unwrap();
        assert_eq!(all.len(), count);
        for offset in [0, 2, 50, 101, 500] {
            let opts = json!({"limit":51,"offset":offset,"sort":sort});
            assert_eq!(
                store.query(class, &filter, &opts).unwrap(),
                model.query(class, &filter, &opts).unwrap(),
                "{filter} / {opts}"
            );
        }
    }
}
