// SPDX-License-Identifier: EPL-2.0
use huly_crypto::DatabaseKey;
use huly_storage::Store;
use serde_json::{Value, json};

fn pair(name: &str) -> Value {
    let mut tx =
        json!({"_class":"core:class:TxApplyIf","_id":name,"match":[],"notMatch":[],"notify":true});
    tx["txes"]=Value::Array(["a","b"].iter().map(|id|json!({
 "_id":format!("{name}-{id}"),"_class":"core:class:TxCreateDoc","objectId":id,
 "objectSpace":"channel","objectClass":"chunter:class:ChatMessage","modifiedOn":100,"modifiedBy":"p","attributes":{"message":name}
 })).collect());
    tx
}
#[test]
fn reopen_retry_reject_and_accept() {
    let dir = tempfile::tempdir().unwrap();
    let open = || {
        Store::open(
            &dir.path().join("group"),
            &DatabaseKey::new(&[4; 32], "unit").unwrap(),
        )
        .unwrap()
    };
    let mut db = open();
    let tx = pair("g");
    assert_eq!(db.apply(&tx, true).unwrap(), ["a", "b"]);
    assert!(db.apply(&tx, true).unwrap().is_empty());
    drop(db);
    let mut db = open();
    assert_eq!(db.pending().unwrap(), Some(tx.clone()));
    assert!(db.finish("g-a", true).is_err());
    db.finish("g", false).unwrap();
    assert!(db.pending().unwrap().is_none());
    for id in ["a", "b"] {
        assert!(db.get(id).unwrap().is_none())
    }
    let second = pair("second");
    db.apply(&second, true).unwrap();
    assert!(db.apply(&second["txes"][0], false).unwrap().is_empty());
    db.finish("second", true).unwrap();
    assert!(db.pending().unwrap().is_none());
    for id in ["a", "b"] {
        assert_eq!(db.get(id).unwrap().unwrap()["message"], "second")
    }
}
#[test]
fn failed_inner_mutation_rolls_back_group() {
    let dir = tempfile::tempdir().unwrap();
    let mut db = Store::open(
        &dir.path().join("db"),
        &DatabaseKey::new(&[4; 32], "unit").unwrap(),
    )
    .unwrap();
    let mut tx = pair("g");
    tx["txes"][1]["_class"] = json!("core:class:TxUpdateDoc");
    assert!(db.apply(&tx, true).is_err());
    assert!(db.pending().unwrap().is_none());
    assert!(db.get("a").unwrap().is_none());
    db.apply(&pair("g"), true).unwrap();
}

#[test]
fn time_report_retry_across_reopen_and_ack_stays_single() {
    let dir = tempfile::tempdir().unwrap();
    let open = || {
        Store::open(
            &dir.path().join("focus"),
            &DatabaseKey::new(&[6; 32], "unit").unwrap(),
        )
        .unwrap()
    };
    let tx = json!({
      "_id":"clock-log","_class":"core:class:TxCreateDoc","space":"core:space:Tx",
      "objectId":"report","objectClass":"tracker:class:TimeSpendReport","objectSpace":"project",
      "modifiedBy":"social","createdBy":"social","modifiedOn":900050,
      "attachedTo":"ticket","attachedToClass":"tracker:class:Issue","collection":"reports",
      "attributes":{"employee":"employee","description":"meeting","value":0.25,"date":1250}
    });
    let mut db = open();
    assert_eq!(db.apply(&tx, true).unwrap(), ["report"]);
    drop(db);
    let mut db = open();
    assert!(db.apply(&tx, true).unwrap().is_empty());
    assert_eq!(db.pending().unwrap(), Some(tx.clone()));
    let stored = db.get("report").unwrap().unwrap();
    assert_eq!(stored["attachedTo"], "ticket");
    assert_eq!(stored["collection"], "reports");
    assert_eq!(stored["value"], 0.25);
    db.finish("clock-log", true).unwrap();
    assert!(db.pending().unwrap().is_none());
    drop(db);
    let mut db = open();
    assert!(db.apply(&tx, true).unwrap().is_empty());
    assert!(db.pending().unwrap().is_none());
    assert_eq!(db.get("report").unwrap().unwrap(), stored);
}

#[test]
fn a_repeated_page_cannot_clear_a_conflict_or_restore_an_older_base() {
    let dir = tempfile::tempdir().unwrap();
    let open = || {
        Store::open(
            &dir.path().join("conflict"),
            &DatabaseKey::new(&[1; 32], "unit").unwrap(),
        )
        .unwrap()
    };
    let mut store = open();
    let issue = |number, time| json!({"_id":"i","_class":"tracker:class:Issue","number":number,"modifiedOn":time});
    let increment = json!({"_id":"delta","objectId":"i","_class":"core:class:TxUpdateDoc",
        "objectClass":"tracker:class:Issue","operations":{"$inc":{"number":1}},
        "modifiedOn":20,"modifiedBy":"a"});
    store.merge_page(&[issue(1, 10)]).unwrap();
    store.apply(&increment, true).unwrap();
    store.merge_page(&[issue(5, 30)]).unwrap();
    drop(store);
    let mut store = open();
    for page in [issue(5, 30), issue(5, 40), issue(1, 10)] {
        store.merge_page(&[page]).unwrap();
        assert!(matches!(
            store.pending(),
            Err(huly_storage::Error::Conflict)
        ));
        assert!(store.finish("delta", true).is_err());
    }
    assert_eq!(store.get("i").unwrap().unwrap(), issue(5, 40));
    assert!(store.reconcile("delta", &[issue(2, 20)]).is_err());
    assert!(store.reconcile("delta", &[Value::Null]).is_err());
    assert_eq!(store.delivery().unwrap().unwrap().mutation, increment);
    store.reconcile("delta", &[issue(5, 40)]).unwrap();
    assert!(store.pending().unwrap().is_none());
    assert_eq!(store.get("i").unwrap().unwrap(), issue(5, 40));
}

#[test]
fn receipt_repairs_whole_group_or_nothing_and_preserves_later_edits() {
    let dir = tempfile::tempdir().unwrap();
    let mut db = Store::open(
        &dir.path().join("group"),
        &DatabaseKey::new(&[2; 32], "unit").unwrap(),
    )
    .unwrap();
    let group = pair("sent");
    db.apply(&group, true).unwrap();
    let a = db.get("a").unwrap().unwrap();
    let b = db.get("b").unwrap().unwrap();
    let second = json!({"_id":"after","objectId":"b","objectClass":"chunter:class:ChatMessage",
        "_class":"core:class:TxUpdateDoc","operations":{"message":"corrected"},"modifiedBy":"p","modifiedOn":120});
    db.apply(&second, true).unwrap();
    db.merge_page(std::slice::from_ref(&b)).unwrap();
    assert!(db.delivery().unwrap().unwrap().conflicted);
    assert!(db.reconcile("sent", std::slice::from_ref(&a)).is_err());
    assert!(db.reconcile("sent", &[a.clone(), a.clone()]).is_err());
    assert_eq!(db.delivery().unwrap().unwrap().mutation, group);
    db.reconcile("sent", &[a, b]).unwrap();
    assert_eq!(db.pending().unwrap().unwrap(), second);
    assert_eq!(db.get("b").unwrap().unwrap()["message"], "corrected");
    db.finish("after", true).unwrap();
    assert!(db.pending().unwrap().is_none());
}
