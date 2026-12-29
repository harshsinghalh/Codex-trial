// SPDX-License-Identifier: EPL-2.0
//! Cold SQLite connection samples. OS page cache and key setup are outside these timings.
use huly_crypto::DatabaseKey;
use huly_storage::Store;
use serde_json::json;
use std::time::Instant;

mod support;
use support::{CHAT, ISSUES, record, report};

fn main() {
    let dir = tempfile::tempdir().unwrap();
    let key = DatabaseKey::new(&[7; 32], "synthetic").unwrap();
    let open = || Store::open(&dir.path().join("scale.sqlite"), &key).unwrap();
    let mut db = open();
    let seed = Instant::now();
    for batch in 0..100 {
        db.merge_page(
            &(batch * 1000..(batch + 1) * 1000)
                .map(record)
                .collect::<Vec<_>>(),
        )
        .unwrap();
    }
    drop(db);
    println!(
        "{}",
        json!({"rows":100000,"seed_ms":seed.elapsed().as_millis(),"cold":"fresh SQLCipher connection per timed query"})
    );
    let (mut issues, mut chats, mut search) = (vec![], vec![], vec![]);
    let mut views = vec![];
    let mut projections = vec![];
    for n in 0..100 {
        let q = json!({"space":format!("p{}",n%20),"status":format!("s{}",n/20%4)});
        let opts = json!({"sort":{"rank":1},"limit":100});
        let db = open();
        let now = Instant::now();
        let rows = db.query(ISSUES, &q, &opts).unwrap();
        issues.push(now.elapsed().as_micros());
        assert_eq!(rows.len(), 100);
        assert!(
            rows.iter()
                .all(|r| r["space"] == q["space"] && r["status"] == q["status"])
        );
        assert!(
            rows.windows(2)
                .all(|p| p[0]["rank"].as_str() < p[1]["rank"].as_str())
        );
        drop(db);

        // The projected window must still use rank and status, but neither
        // the sort key nor hidden details should cross the bridge.
        let db = open();
        let projected = json!({"sort":{"rank":1}, "offset":25, "limit":50,
            "projection":{"title":1,"identifier":1}});
        let now = Instant::now();
        let page = db.query(ISSUES, &q, &projected).unwrap();
        projections.push(now.elapsed().as_micros());
        let expected = rows[25..75].iter().map(|r|json!({
            "_id":r["_id"], "_class":ISSUES, "space":r["space"], "modifiedOn":r["modifiedOn"],
            "title":r["title"], "identifier":r["identifier"]
        })).collect::<Vec<_>>();
        assert_eq!(page, expected);
        drop(db);

        let db = open();
        let filters = json!({"space":q["space"], "status":q["status"],
            "component":format!("c{}",n%2),"milestone":format!("m{}",n/2%2),"priority":n/4%2});
        let view_options = json!({"sort":{"rank":1},"limit":50});
        let now = Instant::now();
        let matches = db.query(ISSUES, &filters, &view_options).unwrap();
        views.push(now.elapsed().as_micros());
        let expected = (0..500)
            .map(|k| k * 80 + n % 80)
            .filter(|i| i / 80 % 2 == n % 2 && i / 160 % 2 == n / 2 % 2 && i / 320 % 2 == n / 4 % 2)
            .take(50)
            .map(|i| format!("{i:024x}"))
            .collect::<Vec<_>>();
        assert_eq!(matches.len(), 50);
        assert_eq!(
            matches
                .iter()
                .map(|row| row["_id"].as_str().unwrap())
                .collect::<Vec<_>>(),
            expected
        );
        drop(db);
        let db = open();
        let q = json!({"attachedTo":format!("room{}",n%60)});
        let opts = json!({"sort":{"createdOn":-1},"limit":100});
        let now = Instant::now();
        let rows = db.query(CHAT, &q, &opts).unwrap();
        chats.push(now.elapsed().as_micros());
        assert_eq!(rows.len(), 100);
        assert!(rows.iter().all(|r| r["attachedTo"] == q["attachedTo"]));
        assert!(
            rows.windows(2)
                .all(|p| p[0]["createdOn"].as_i64() > p[1]["createdOn"].as_i64())
        );
        drop(db);
        let db = open();
        let token = format!("slice{n:03}");
        let now = Instant::now();
        let hits = db.search(&token, 50).unwrap();
        search.push(now.elapsed().as_micros());
        assert_eq!(hits.len(), 50);
        assert!(hits.iter().all(|r| r.to_string().contains(&token)));
    }
    let board = report("issue board", issues);
    let view = report("filtered issues", views);
    let projection = report("projected issues", projections);
    let chat = report("conversation", chats);
    let fts = report("fts5 prefix", search);
    assert!(board < 15000 && chat < 15000, "cold query P99");
    assert!(view < 15000, "filtered issue P99");
    assert!(projection < 15000, "projected issue P99");
    assert!(fts < 25000, "FTS5 P99");
}
