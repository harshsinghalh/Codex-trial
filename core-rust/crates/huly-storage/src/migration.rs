// SPDX-License-Identifier: EPL-2.0
use super::{Connection, Error, Result};
use rusqlite::TransactionBehavior;

const CURRENT: i64 = 3;

fn version(db: &Connection) -> Result<i64> {
    Ok(db.pragma_query_value(None, "user_version", |r| r.get(0))?)
}

pub(super) fn initialize(db: &mut Connection) -> Result<()> {
    db.execute_batch(include_str!("connection.sql"))?;
    if version(db)? == CURRENT {
        return Ok(());
    }
    let tx = db.transaction_with_behavior(TransactionBehavior::Immediate)?;
    // A concurrent process may have upgraded after the first read.
    match version(&tx)? {
        0 => tx.execute_batch(include_str!("schema.sql"))?,
        1 => {
            // Give the external FTS row id a stable INTEGER PRIMARY KEY, including
            // for users whose old document table was previously compacted.
            tx.execute_batch(
                "ALTER TABLE documents RENAME TO legacy_documents;
                 ALTER TABLE search_idx RENAME TO legacy_index;",
            )?;
            tx.execute_batch(include_str!("schema.sql"))?;
            tx.execute_batch(
                "INSERT INTO documents(docno,id,class,space,modified,author,body)
                 SELECT rowid,id,class,space,modified,author,body FROM legacy_documents;
                 INSERT INTO search_idx(rowid,id,content)
                 SELECT d.docno,d.id,l.content FROM legacy_index l JOIN documents d ON l.id=d.id;
                 DROP TABLE legacy_index;
                 DROP TABLE legacy_documents;",
            )?;
            // Index names on the renamed table become available after the drop.
            tx.execute_batch(include_str!("schema.sql"))?;
        }
        2 => {
            // Rebuild only FTS. Stream the old entries in stable document order
            // without copying the whole corpus into a temporary in-memory table.
            tx.execute_batch("ALTER TABLE search_idx RENAME TO legacy_index;")?;
            tx.execute_batch(include_str!("schema.sql"))?;
            tx.execute_batch(
                "INSERT INTO search_idx(rowid,id,content)
                 SELECT rowid,id,content FROM legacy_index ORDER BY rowid;
                 DROP TABLE legacy_index;",
            )?;
        }
        CURRENT => return Ok(()),
        _ => return Err(Error::Invalid),
    }
    tx.pragma_update(None, "user_version", CURRENT)?;
    tx.commit()?;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::Store;
    use huly_crypto::DatabaseKey;

    #[test]
    fn compacted_legacy_cache_relinks_text_and_preserves_writes() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("upgrade");
        let key = DatabaseKey::new(&[3; 32], "legacy").unwrap();
        let store = Store::open(&path, &key).unwrap();
        store.save_draft("memo", Some("draft")).unwrap();
        store.db.execute_batch(
            r#"DROP TABLE documents;
               CREATE TABLE documents(id TEXT UNIQUE NOT NULL,class TEXT NOT NULL,space TEXT,modified INTEGER NOT NULL,author TEXT,body TEXT NOT NULL);
               INSERT INTO documents VALUES ('b','x','p',1,NULL,'{"_id":"b","_class":"x","title":"Blue"}');
               INSERT INTO documents VALUES ('a','x','p',1,NULL,'{"_id":"a","_class":"x","title":"Red"}');
               INSERT INTO search_idx(rowid,id,content) VALUES (1,'a','Red'),(2,'b','Blue');
               INSERT INTO outbox(txid,object_id,body,base) VALUES ('q','b','{"_id":"q"}','{}');
               PRAGMA user_version=1;"#
        ).unwrap();
        drop(store);
        let store = Store::open(&path, &key).unwrap();
        assert_eq!(version(&store.db).unwrap(), CURRENT);
        store.db.execute_batch("VACUUM").unwrap();
        assert_eq!(store.search("red", 1).unwrap()[0]["_id"], "a");
        assert_eq!(store.search("blue", 1).unwrap()[0]["_id"], "b");
        assert_eq!(store.draft("memo").unwrap().as_deref(), Some("draft"));
        assert_eq!(store.pending().unwrap().unwrap()["_id"], "q");
        drop(store);
        assert_eq!(
            Store::open(&path, &key)
                .unwrap()
                .search("red", 1)
                .unwrap()
                .len(),
            1
        );
    }

    #[test]
    fn prefix_upgrade_keeps_sparse_docnos_queued_changes_and_drafts() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("upgrade");
        let key = DatabaseKey::new(&[5; 32], "second").unwrap();
        let store = Store::open(&path, &key).unwrap();
        store.save_draft("memo", Some("unsent")).unwrap();
        store.db.execute_batch(
            r#"DROP TABLE search_idx;
               CREATE VIRTUAL TABLE search_idx USING fts5(id UNINDEXED,content,tokenize='unicode61 remove_diacritics 2');
               INSERT INTO documents(docno,id,class,modified,body)
               VALUES (91,'a','x',1,'{"_id":"a","_class":"x","title":"Résumé"}'),
                      (9500,'b','x',1,'{"_id":"b","_class":"x","title":"Résumé"}');
               INSERT INTO search_idx(rowid,id,content) VALUES (91,'a','Résumé'),(9500,'b','Résumé');
               INSERT INTO outbox(txid,object_id,body,base) VALUES ('q','b','{"_id":"q"}','{}');
               PRAGMA user_version=2;"#,
        ).unwrap();
        drop(store);
        let mut db = Store::open(&path, &key).unwrap();
        assert_eq!(version(&db.db).unwrap(), CURRENT);
        let ddl: String = db
            .db
            .query_row(
                "SELECT sql FROM sqlite_master WHERE name='search_idx'",
                [],
                |r| r.get(0),
            )
            .unwrap();
        assert!(ddl.contains("prefix='1 2 3'"));
        assert_eq!(db.search("re", 2).unwrap()[0]["_id"], "b");
        assert_eq!(db.search("res", 2).unwrap()[1]["_id"], "a");
        assert_eq!(db.pending().unwrap().unwrap()["_id"], "q");
        assert_eq!(db.draft("memo").unwrap().as_deref(), Some("unsent"));
        db.merge_page(&[
            serde_json::json!({"_id":"a","_class":"x","modifiedOn":2,"title":"Revised"}),
        ])
        .unwrap();
        drop(db);
        let db = Store::open(&path, &key).unwrap();
        assert_eq!(db.search("res", 2).unwrap().len(), 1);
        assert_eq!(db.search("rev", 2).unwrap()[0]["_id"], "a");
    }

    #[test]
    fn failed_upgrade_rolls_back_the_index_rename() {
        let mut db = Connection::open_in_memory().unwrap();
        db.execute_batch(
            "CREATE TABLE search_idx(id TEXT);
             INSERT INTO search_idx VALUES('original');
             PRAGMA user_version=2;",
        )
        .unwrap();
        assert!(initialize(&mut db).is_err());
        assert_eq!(version(&db).unwrap(), 2);
        let id: String = db
            .query_row("SELECT id FROM search_idx", [], |r| r.get(0))
            .unwrap();
        assert_eq!(id, "original");
    }

    #[test]
    fn newer_cache_is_never_downgraded() {
        let mut db = Connection::open_in_memory().unwrap();
        db.pragma_update(None, "user_version", CURRENT + 1).unwrap();
        assert!(initialize(&mut db).is_err());
        assert_eq!(version(&db).unwrap(), CURRENT + 1);
    }
}
