// SPDX-License-Identifier: EPL-2.0
use huly_crypto::DatabaseKey;
use huly_storage::{Error, Store, Subscriptions};
use serde_json::{Value as V, json};
use tempfile::tempdir;
fn key() -> DatabaseKey {
    DatabaseKey::new(&[4; 32], "workspace").unwrap()
}
fn fixture() -> V {
    serde_json::from_str(include_str!(
        "../../../../protocol-fixtures/golden/transactions.json"
    ))
    .unwrap()
}
#[test]
fn encrypted_reopen_and_queries() {
    let dir = tempdir().unwrap();
    let path = dir.path().join("cache");
    let mut db = Store::open(&path, &key()).unwrap();
    let reference = fixture();
    for t in reference["txs"].as_array().unwrap() {
        db.apply(t, false).unwrap();
    }
    for t in reference["cases"].as_array().unwrap() {
        let rows = db
            .query(
                "tracker:class:Issue",
                &t["query"],
                &json!({"sort":{"number":1}}),
            )
            .unwrap();
        assert_eq!(
            json!(rows.iter().map(|v| v["_id"].clone()).collect::<Vec<_>>()),
            t["ids"]
        )
    }
    assert_eq!(db.search("Task", 200).unwrap().len(), 150);
    db.save_draft("channel", Some("private test string"))
        .unwrap();
    drop(db);
    assert!(
        !std::fs::read(&path)
            .unwrap()
            .windows(8)
            .any(|b| b == b"private ")
    );
    assert!(Store::open(&path, &DatabaseKey::new(&[8; 32], "workspace").unwrap()).is_err());
    let mut db = Store::open(&path, &key()).unwrap();
    assert_eq!(
        db.draft("channel").unwrap().as_deref(),
        Some("private test string")
    );
    for doc in reference["docs"].as_array().unwrap() {
        assert_eq!(db.get(doc["_id"].as_str().unwrap()).unwrap().unwrap(), *doc)
    }
    for condition in reference["conditions"].as_array().unwrap() {
        assert_eq!(
            db.apply(&condition["tx"], false).is_ok(),
            condition["expected"].as_bool().unwrap()
        );
    }
}
#[test]
fn rejection_rebase_reopen_and_watches() {
    let dir = tempdir().unwrap();
    let path = dir.path().join("queue");
    let mut db = Store::open(&path, &key()).unwrap();
    let t = fixture();
    let mut subs = Subscriptions::default();
    let issue = "tracker:class:Issue".to_string();
    subs.listen(&db, 1, issue.clone(), json!({}), json!({}))
        .unwrap();
    let create = &t["txs"][0];
    db.apply(create, false).unwrap();
    assert!(subs.update(&db, &["other".into()]).unwrap().is_empty());
    assert_eq!(
        subs.update(&db, std::slice::from_ref(&issue)).unwrap()[0].1[0]["kind"],
        "Added"
    );
    let edit = &t["txs"][200];
    db.apply(edit, true).unwrap();
    drop(db);
    let mut db = Store::open(&path, &key()).unwrap();
    assert_eq!(db.pending().unwrap().unwrap(), *edit);
    assert_eq!(db.get("issue0").unwrap().unwrap()["number"], 1);
    let mut remote = edit.clone();
    remote["_id"] = json!("remote");
    remote["operations"] = json!({"title":"Changed elsewhere"});
    db.apply(&remote, false).unwrap();
    assert_eq!(db.pending().unwrap().unwrap(), *edit);
    db.finish("tx200", false).unwrap();
    let current = db.get("issue0").unwrap().unwrap();
    assert_eq!(current["number"], 0);
    assert_eq!(current["title"], "Changed elsewhere");
    let mut second = edit.clone();
    second["_id"] = json!("second");
    db.apply(&second, true).unwrap();
    remote["_id"] = json!("third");
    remote["operations"] = json!({"number":3});
    db.apply(&remote, false).unwrap();
    assert!(matches!(db.pending(), Err(Error::Conflict)));
    db.finish("second", false).unwrap();
    assert_eq!(db.get("issue0").unwrap().unwrap()["number"], 3)
}
#[test]
fn crdt_guard_and_compaction() {
    let dir = tempdir().unwrap();
    let path = dir.path().join("edits");
    let mut db = Store::open(&path, &key()).unwrap();
    let d = db.journal("doc").unwrap().doc;
    for n in 0..205 {
        let update = d.splice("content", &[], 0, 0, "भारत").unwrap();
        assert_eq!(db.append("doc", n, &update).unwrap(), n + 1);
        assert!(db.append("doc", n, &update).is_err())
    }
    db.confirm("doc", 204).unwrap();
    drop(db);
    let mut db = Store::open(&path, &key()).unwrap();
    let state = db.journal("doc").unwrap();
    assert_eq!((state.head, state.acknowledged), (205, 204));
    db.confirm("doc", 205).unwrap();
    let compact = db.journal("doc").unwrap();
    assert_eq!(
        compact.doc.markup("content", false).unwrap(),
        d.markup("content", false).unwrap()
    );
    assert!(db.confirm("doc", 204).is_err());
}

#[path = "../../huly-core/tests/support/documents.rs"]
mod documents;

#[test]
fn encrypted_document_queries_after_reopen() {
    let dir = tempdir().unwrap();
    let path = dir.path().join("joined");
    let data = documents::fixture();
    Store::open(&path, &key())
        .unwrap()
        .merge_page(&documents::documents(&data))
        .unwrap();
    let mut db = Store::open(&path, &key()).unwrap();
    documents::install(&data, &mut db.hierarchy);
    documents::check(&data, |kind, q, o| db.query(kind, q, o).unwrap());
}

#[test]
fn projected_live_query_tracks_nested_and_reverse_targets() {
    let dir = tempdir().unwrap();
    let mut db = Store::open(&dir.path().join("live"), &key()).unwrap();
    db.hierarchy.install("reply", "comment", false).unwrap();
    db.merge_page(&[
        json!({"_id":"a","_class":"task","owner":"u","space":"s","modifiedOn":1,"hidden":"secret"}),
        json!({"_id":"u","_class":"person","team":"p","space":"s","modifiedOn":1}),
        json!({"_id":"p","_class":"project","name":"East","space":"s","modifiedOn":1}),
    ])
    .unwrap();
    let mut live = Subscriptions::default();
    let opts = json!({"lookup":{"owner":["person",{"team":"project"}],"_id":{"comments":"comment"}},
        "projection":{"$lookup.owner.$lookup.team.name":1,"$lookup.comments.text":1}});
    let initial = live
        .listen(
            &db,
            7,
            "task".into(),
            json!({"$lookup.comments":{"$size":{"$gt":0}}}),
            opts,
        )
        .unwrap();
    assert!(initial.is_empty());
    let mut comment = json!({"_id":"c","_class":"reply","space":"s","modifiedOn":1,"attachedTo":"a","text":"ready","private":0});
    db.merge_page(&[comment.clone()]).unwrap();
    let added = live.update(&db, &["reply".into()]).unwrap();
    assert_eq!(
        added,
        vec![(
            7,
            vec![json!({"kind":"Added","index":0,"row":{
                "_id":"a","_class":"task","space":"s","modifiedOn":1,"$lookup":{"owner":{"$lookup":{"team":{"name":"East"}}},"comments":[{"text":"ready"}]}
            }})]
        )]
    );
    comment["private"] = json!(1);
    comment["modifiedOn"] = json!(2);
    db.merge_page(&[comment.clone()]).unwrap();
    assert!(live.update(&db, &["reply".into()]).unwrap().is_empty());
    db.merge_page(&[
        json!({"_id":"p","_class":"project","name":"West","space":"s","modifiedOn":2}),
    ])
    .unwrap();
    assert!(live.update(&db, &["unrelated".into()]).unwrap().is_empty());
    let updated = live.update(&db, &["project".into()]).unwrap();
    assert_eq!(updated[0].1[0]["kind"], "Updated");
    assert_eq!(
        updated[0].1[0]["row"]["$lookup"]["owner"]["$lookup"]["team"]["name"],
        "West"
    );
    comment["attachedTo"] = json!("other");
    comment["modifiedOn"] = json!(3);
    db.merge_page(&[comment]).unwrap();
    assert_eq!(
        live.update(&db, &["reply".into()]).unwrap(),
        vec![(7, vec![json!({"kind":"Removed","id":"a","index":0})])]
    );
}

#[test]
fn projection_and_validation_also_apply_to_indexed_pages() {
    let dir = tempdir().unwrap();
    let mut db = Store::open(&dir.path().join("index"), &key()).unwrap();
    for opts in [
        json!({"limit":-1}),
        json!({"sort":{"modifiedOn":0}}),
        json!({"projection":{"title":7}}),
    ] {
        assert!(db.query("issue", &json!({}), &opts).is_err());
    }
    db.merge_page(&[
        json!({"_id":"i","_class":"issue","space":"s","modifiedOn":3,"title":"a","secret":2}),
    ])
    .unwrap();
    let page = db
        .query(
            "issue",
            &json!({"_id":"i"}),
            &json!({"projection":{"_id":0,"_class":0,"title":1}}),
        )
        .unwrap();
    assert_eq!(
        page,
        vec![json!({"_id":"i","_class":"issue","space":"s","modifiedOn":3,"title":"a"})]
    );
    assert_eq!(db.get("i").unwrap().unwrap()["secret"], 2);
}
