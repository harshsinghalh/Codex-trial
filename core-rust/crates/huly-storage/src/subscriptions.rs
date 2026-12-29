// SPDX-License-Identifier: EPL-2.0
use super::*;
use serde_json::json;
use std::collections::{HashMap, HashSet};
#[derive(Default)]
pub struct Subscriptions {
    items: HashMap<u64, Live>,
}
struct Live {
    kind: String,
    filter: V,
    options: V,
    last: Vec<V>,
    classes: Vec<String>,
}
impl Subscriptions {
    pub fn listen(
        &mut self,
        db: &Store,
        id: u64,
        kind: String,
        filter: V,
        options: V,
    ) -> Result<Vec<V>> {
        let plan = DocumentQuery::compile(&kind, &filter, &options)?;
        let rows = db.execute(&plan, &kind, &filter, &options)?;
        let classes = plan.dependencies().map(str::to_owned).collect();
        drop(plan);
        self.items.insert(
            id,
            Live {
                kind,
                filter,
                options,
                last: rows.clone(),
                classes,
            },
        );
        Ok(rows)
    }
    pub fn watched_classes(&self) -> Vec<String> {
        self.items
            .values()
            .map(|watch| watch.kind.clone())
            .collect()
    }
    pub fn remove(&mut self, id: u64) {
        self.items.remove(&id);
    }
    pub fn update(&mut self, db: &Store, changed: &[String]) -> Result<Vec<(u64, Vec<V>)>> {
        let mut output = vec![];
        for (&id, watch) in &mut self.items {
            if !watch.classes.iter().any(|kind| {
                db.hierarchy.mixin(kind)
                    || kind.contains(":mixin:")
                    || changed.iter().any(|c| db.hierarchy.derived(c, kind))
            }) {
                continue;
            }
            let new = db.query(&watch.kind, &watch.filter, &watch.options)?;
            let deltas = diff(&mut watch.last, new);
            if !deltas.is_empty() {
                output.push((id, deltas))
            }
        }
        Ok(output)
    }
}
fn diff(old: &mut Vec<V>, new: Vec<V>) -> Vec<V> {
    let mut patches = vec![];
    let ids: HashSet<_> = new.iter().filter_map(|v| v["_id"].as_str()).collect();
    for index in (0..old.len()).rev() {
        if !ids.contains(old[index]["_id"].as_str().unwrap_or_default()) {
            let row = old.remove(index);
            patches.push(json!({"kind":"Removed","index":index,"id":row["_id"]}))
        }
    }
    for (i, row) in new.into_iter().enumerate() {
        if let Some(offset) = old[i..].iter().position(|v| v["_id"] == row["_id"]) {
            if offset > 0 {
                let v = old.remove(i + offset);
                old.insert(i, v);
                patches.push(json!({"kind":"Moved","from":i+offset,"to":i}))
            }
            if old[i] != row {
                patches.push(json!({"kind":"Updated","index":i,"row":row}));
                old[i] = row
            }
        } else {
            patches.push(json!({"kind":"Added","index":i,"row":row}));
            old.insert(i, row)
        }
    }
    patches
}
