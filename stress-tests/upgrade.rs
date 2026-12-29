// SPDX-License-Identifier: EPL-2.0
//! Compile once with the pre-upgrade store and once with the current version.
pub mod support;

use huly_crypto::DatabaseKey;
use huly_storage::{Error, Store};
use serde_json::json;
use std::{env, fs, path::Path, time::Instant};

fn pending() -> serde_json::Value {
    json!({"_class":"core:class:TxUpdateDoc","_id":"title-change",
        "objectId":format!("{:024x}",0),"objectClass":support::ISSUES,
        "objectSpace":"p0","space":"core:space:Tx","modifiedBy":"me","modifiedOn":200000,
        "operations":{"title":"Temporary résumé"}})
}

fn seed(db: &mut Store) {
    for batch in 0..100 {
        let first = batch * 1000;
        db.merge_page(
            &(first..first + 1000)
                .map(support::record)
                .collect::<Vec<_>>(),
        )
        .unwrap();
    }
    db.apply(&pending(), true).unwrap();
    db.save_draft("reply", Some("保留 · draft")).unwrap();
    let doc = db.journal("wiki").unwrap().doc;
    let delta = doc.splice("content", &[], 0, 0, "भारत").unwrap();
    db.append("wiki", 0, &delta).unwrap();
}

fn check_pending(db: &Store) {
    assert_eq!(db.pending().unwrap().unwrap(), pending());
    assert_eq!(db.draft("reply").unwrap().as_deref(), Some("保留 · draft"));
    let journal = db.journal("wiki").unwrap();
    assert_eq!((journal.head, journal.acknowledged), (1, 0));
    assert!(
        journal
            .doc
            .snapshot()
            .windows("भारत".len())
            .any(|text| text == "भारत".as_bytes())
    );
    let markup = journal.doc.markup("content", false).unwrap();
    assert_eq!(markup["content"][0]["type"], "paragraph");
    assert_eq!(markup["content"][0]["content"][0]["text"], "भारत");
    let hits = db.search("res", 50).unwrap();
    assert_eq!(hits.len(), 1);
    assert_eq!(hits[0]["_id"], pending()["objectId"]);
}

fn main() {
    let args = env::args().collect::<Vec<_>>();
    let path = Path::new(&args[2]);
    let key = DatabaseKey::new(&[7; 32], "synthetic").unwrap();
    let open = || Store::open(path, &key);
    let now = Instant::now();
    match args[1].as_str() {
        "seed" => {
            assert!(!path.exists());
            let mut db = open().unwrap();
            seed(&mut db);
            check_pending(&db);
        }
        "upgrade" => {
            let db = open().unwrap();
            println!(
                "{}",
                json!({"open_with_upgrade_ms":now.elapsed().as_millis()})
            );
            check_pending(&db);
        }
        "downgrade" => assert!(matches!(open(), Err(Error::Invalid))),
        "verify" => {
            let mut db = open().unwrap();
            check_pending(&db);
            db.finish("title-change", false).unwrap();
            drop(db);
            let db = open().unwrap();
            assert!(db.pending().unwrap().is_none());
            assert!(db.search("res", 50).unwrap().is_empty());
            for n in 0..100000 {
                let expected = support::record(n);
                assert_eq!(
                    db.get(expected["_id"].as_str().unwrap()).unwrap(),
                    Some(expected)
                );
            }
            for n in 0..100 {
                let hits = db.search(&format!("review slice{n:03}"), 512).unwrap();
                assert_eq!(hits.len(), 400);
                let mut ids = hits
                    .into_iter()
                    .map(|doc| doc["modifiedOn"].as_u64().unwrap())
                    .collect::<Vec<_>>();
                ids.sort_unstable();
                assert!(ids.into_iter().eq((n..40000).step_by(100)));
            }
        }
        _ => panic!("Unknown upgrade test step"),
    }
    println!(
        "{}",
        json!({"step":args[1],"elapsed_ms":now.elapsed().as_millis(),
        "database_bytes":fs::metadata(path).unwrap().len()})
    );
}
