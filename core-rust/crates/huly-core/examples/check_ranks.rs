// SPDX-License-Identifier: EPL-2.0
use std::io::{self, BufRead};
fn main() {
    let mut count = 0;
    for line in io::stdin().lock().lines() {
        let line = line.unwrap();
        let columns: Vec<_> = line.split('\t').collect();
        assert_eq!(columns.len(), 3);
        let result = huly_core::rank_between(Some(columns[0]), Some(columns[1])).ok();
        assert_eq!(result.as_deref(), Some(columns[2]), "line {count}: {line}");
        count += 1;
    }
    assert_eq!(count, 10000);
    println!("Matched {count} rank keys");
}
