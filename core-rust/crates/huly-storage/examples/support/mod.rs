// SPDX-License-Identifier: EPL-2.0
use serde_json::{Value, json};

pub const ISSUES: &str = "tracker:class:Issue";
pub const CHAT: &str = "chunter:class:ChatMessage";

pub fn record(i: usize) -> Value {
    let marker = format!("slice{:03}", i % 100);
    let mut row = match i {
        0..40000 => {
            json!({"_class":ISSUES,"space":format!("p{}",i%20),"title":format!("Review {marker} item {i}"),
            "component":format!("c{}",i/80%2),"milestone":format!("m{}",i/160%2),"priority":i/320%2,
            "identifier":format!("TEST-{i}"),"rank":format!("0|{i:06}:"),"status":format!("s{}",i/20%4),"assignee":format!("u{}",i%67)})
        }
        40000..80000 => json!({"_class":CHAT,"space":"room","attachedTo":format!("room{}",i%60),
            "createdOn":i,"message":format!("Discussion {marker} thread {i}")}),
        80000..90000 => {
            json!({"_class":"document:class:Document","space":"wiki","title":format!("Guide {marker} {i}"),"parent":"parent"})
        }
        90000..95000 => {
            json!({"_class":"contact:class:Person","space":"company","name":format!("Member {marker} {i}")})
        }
        _ => {
            json!({"_class":"drive:class:File","space":"drive","name":format!("file-{marker}-{i}.txt")})
        }
    };
    row["_id"] = json!(format!("{i:024x}"));
    row["modifiedOn"] = json!(i);
    row["modifiedBy"] = json!("owner");
    row
}
pub fn report(label: &str, mut us: Vec<u128>) -> u128 {
    assert_eq!(us.len(), 100);
    us.sort_unstable();
    println!(
        "{}",
        json!({"operation":label,"samples":us.len(),"p50_us":us[49],"p95_us":us[94],"p99_us":us[98],"max_us":us[99]})
    );
    us[98]
}
