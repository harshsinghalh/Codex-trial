// SPDX-License-Identifier: EPL-2.0
//! Repeated keystrokes on one open database, independent of the cold query test.
mod support;

use huly_crypto::DatabaseKey;
use huly_storage::Store;
use serde_json::json;
use std::collections::HashSet;
use std::time::Instant;

fn main() {
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path().join("terms.sqlite");
    let key = DatabaseKey::new(&[7; 32], "synthetic").unwrap();
    let mut db = Store::open(&path, &key).unwrap();
    let seed = Instant::now();
    for batch in 0..100 {
        let first = batch * 1000;
        db.merge_page(
            &(first..first + 1000)
                .map(support::record)
                .collect::<Vec<_>>(),
        )
        .unwrap();
    }
    drop(db);
    println!(
        "{}",
        json!({"rows":100000, "seed_ms":seed.elapsed().as_millis(),
        "database_bytes":path.metadata().unwrap().len(), "connection":"reused"})
    );
    let db = Store::open(&path, &key).unwrap();
    let mut samples: [Vec<u128>; 4] = std::array::from_fn(|_| Vec::with_capacity(100));
    for n in 0..100 {
        let length = n % 3 + 1;
        // All records, all issues, and many distinct tokens sharing a numeric prefix.
        let numbers = format!("{}{:02}", 1 + n % 9, n);
        let narrow = format!("slice{n:03}");
        let queries = [
            &"slice"[..length],
            &"review"[..length],
            &numbers[..length],
            &narrow,
        ];
        for i in 0..queries.len() {
            let group = (n + i) % queries.len();
            let query = queries[group];
            let now = Instant::now();
            let hits = db.search(query, 50).unwrap();
            samples[group].push(now.elapsed().as_micros());
            assert_eq!(hits.len(), 50);
            let mut ids = HashSet::new();
            for hit in &hits {
                assert!(ids.insert(hit["_id"].as_str().unwrap()));
                assert!(
                    ["title", "name", "identifier", "message"]
                        .iter()
                        .filter_map(|column| hit[column].as_str())
                        .flat_map(|s| s.split(|c: char| !c.is_alphanumeric()))
                        .any(|s| s.to_lowercase().starts_with(query))
                );
            }
        }
    }
    let labels = [
        "workspace prefix",
        "issue prefix",
        "numeric prefix",
        "specific prefix",
    ];
    let mut worst = 0;
    for (label, times) in labels.into_iter().zip(samples) {
        worst = worst.max(support::report(label, times));
    }
    assert!(worst < 25000, "FTS5 P99");
}
