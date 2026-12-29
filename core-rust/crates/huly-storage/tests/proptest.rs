// SPDX-License-Identifier: EPL-2.0
use huly_core::ModelDb;
use huly_crypto::DatabaseKey;
use huly_storage::Store;
use proptest::{
    prelude::*,
    test_runner::{Config, TestRunner},
};
use serde_json::json;
use std::cell::RefCell;
#[test]
fn ten_thousand_reductions() {
    let dir = tempfile::tempdir().unwrap();
    let db = RefCell::new(
        Store::open(
            &dir.path().join("stress"),
            &DatabaseKey::new(&[9; 32], "test").unwrap(),
        )
        .unwrap(),
    );
    let round = std::cell::Cell::new(0usize);
    let mut runner = TestRunner::new(Config {
        cases: 10000,
        ..Config::default()
    });
    runner.run(&prop::collection::vec((0u8..6,-100i32..100),1..8),|edits|{
  let n=round.get();round.set(n+1);
  let mut memory=ModelDb::default();
  let mut disk=db.borrow_mut();
  let mut counter=0;
  let mut labels:Vec<i32>=vec![];
  let mut note=None;
  let mut t=json!({"_class":"core:class:TxCreateDoc","objectId":"id","objectSpace":"team","objectClass":"test:class:Doc","_id":format!("{n}-create"),"modifiedBy":"user","modifiedOn":1,"attributes":{"number":0,"labels":[]}});
  disk.apply(&t,false).unwrap();memory.apply(&t).unwrap();
  t["_class"]=json!("core:class:TxUpdateDoc");
  for (j,(op,x)) in edits.into_iter().enumerate(){
   t["_id"]=json!(format!("{n}-{j}"));
   t["operations"]=match op{
    0=>{counter+=x;json!({"$inc":{"number":x}})},
    1=>{labels.push(x);json!({"$push":{"labels":x}})},
    2=>{labels.retain(|v|*v!=x);json!({"$pull":{"labels":x}})},
    3=>{note=Some(x);json!({"note":x})},
    4=>{note=None;json!({"$unset":{"note":true}})},
    _=>{counter=x;json!({"number":x})}
   };
   disk.apply(&t,false).unwrap();memory.apply(&t).unwrap();
   let row=disk.get("id").unwrap().unwrap();prop_assert_eq!(memory.get("id"),Some(&row));
   prop_assert_eq!(&row["number"],&json!(counter));prop_assert_eq!(&row["labels"],&json!(labels));prop_assert_eq!(&row["note"],&json!(note));
  }
  t["_id"]=json!(format!("{n}-remove"));t["_class"]=json!("core:class:TxRemoveDoc");
  memory.apply(&t).unwrap();disk.apply(&t,false).unwrap();
  prop_assert!(memory.get("id").is_none()&&disk.get("id").unwrap().is_none());Ok(())
 }).unwrap();
}
