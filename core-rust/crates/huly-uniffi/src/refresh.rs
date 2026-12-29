// SPDX-License-Identifier: EPL-2.0
use super::*;
use std::collections::{BTreeMap, HashSet, VecDeque};

impl Engine {
    pub(super) fn merge_rows(&self, rows: &[V]) -> Result<()> {
        let classes = rows
            .iter()
            .filter_map(|r| r["_class"].as_str())
            .collect::<HashSet<_>>()
            .into_iter()
            .map(str::to_owned)
            .collect();
        self.lock()?.db.merge_page(rows)?;
        self.publish(classes)
    }
}

fn request(class: String, filter: V, mut options: V) -> Result<V> {
    huly_core::DocumentQuery::compile(&class, &filter, &options).map_err(|_| BridgeError::Input)?;
    // Never merge a partial response into whole-document storage. The local
    // observation still uses the original projection, ordering and window.
    options
        .as_object_mut()
        .ok_or(BridgeError::Input)?
        .remove("projection");
    Ok(V::Array(vec![V::String(class), filter, options]))
}

#[uniffi::export]
impl Session {
    pub fn refresh_cache(
        &self,
        engine: Arc<Engine>,
        class_ref: String,
        filter: String,
        options: String,
    ) -> Result<()> {
        if self.workspace != engine.workspace || self.server != engine.server {
            return Err(BridgeError::Credential);
        }
        let params = request(class_ref, decode(&filter)?, decode(&options)?)?;
        // A selected session is bound to one account and workspace. Verify
        // the account before the first read that writes to an engine.
        if self.cache_account.get().is_none() {
            self.check_delivery_account(&engine)?;
            let _ = self.cache_account.set(engine.account.clone());
        }
        if self.cache_account.get() != Some(&engine.account) {
            return Err(BridgeError::Credential);
        }
        let page = self.runtime.block_on(self.client.call("findAll", params))?;
        let rows = unpack(page)?;
        engine.merge_rows(&rows)
    }
}

/// Resolve only reachable map entries. Move each document once instead of
/// expanding a copy per parent. No writes occur until the full page validates.
fn unpack(page: V) -> Result<Vec<V>> {
    let (roots, mut table) = match page {
        V::Array(rows) => (rows, serde_json::Map::new()),
        V::Object(mut obj) => {
            let Some(V::Array(rows)) = obj.remove("value") else {
                return Err(BridgeError::Protocol);
            };
            let table = match obj.remove("lookupMap") {
                None | Some(V::Null) => serde_json::Map::new(),
                Some(V::Object(map)) => map,
                _ => return Err(BridgeError::Protocol),
            };
            (rows, table)
        }
        _ => return Err(BridgeError::Protocol),
    };
    let mut queue = VecDeque::from(roots);
    let mut visited = HashSet::new();
    let mut rows = BTreeMap::<String, V>::new();
    while let Some(mut doc) = queue.pop_front() {
        let fields = doc.as_object_mut().ok_or(BridgeError::Protocol)?;
        match fields.remove("$lookup") {
            None | Some(V::Null) => {}
            Some(V::Object(joins)) => {
                for (_, value) in joins {
                    let refs = match value {
                        V::Array(items) => items,
                        v => vec![v],
                    };
                    for item in refs {
                        let key = match item {
                            V::Null => continue,
                            V::Object(_) => {
                                queue.push_back(item);
                                continue;
                            }
                            V::Number(n) if n.is_u64() => n.to_string(),
                            V::String(s) if !s.is_empty() => s,
                            _ => return Err(BridgeError::Protocol),
                        };
                        if visited.insert(key.clone()) {
                            queue.push_back(table.swap_remove(&key).ok_or(BridgeError::Protocol)?);
                        }
                    }
                }
            }
            _ => return Err(BridgeError::Protocol),
        }
        let id = huly_core::field(&doc, "_id").map_err(|_| BridgeError::Protocol)?;
        let kind = huly_core::field(&doc, "_class").map_err(|_| BridgeError::Protocol)?;
        if let Some(current) = rows.get(id) {
            if current["_class"] != kind {
                return Err(BridgeError::Protocol);
            }
            if current["modifiedOn"].as_i64() >= doc["modifiedOn"].as_i64() {
                continue;
            }
        }
        rows.insert(id.to_owned(), doc);
    }
    Ok(rows.into_values().collect())
}

#[cfg(test)]
mod tests {
    use super::*;
    fn fixture() -> V {
        serde_json::from_str(include_str!(
            "../../../../protocol-fixtures/golden/document-queries.json"
        ))
        .unwrap()
    }
    #[test]
    fn upstream_compact_and_inline_pages_become_the_same_complete_rows() {
        let data = fixture();
        let page = &data["compact"];
        let expected = unpack(page["full"].clone()).unwrap();
        assert_eq!(expected.len(), data["documents"].as_array().unwrap().len());
        let mut response = page["response"].clone();
        // The RPC layer restores omitted fields before the cache sees them.
        for row in response["value"].as_array_mut().unwrap() {
            row["space"] = json!("sample");
            row["modifiedOn"] = json!(1);
        }
        response["lookupMap"]["unused"] = json!({"_id":"stray","_class":"extra"});
        assert_eq!(unpack(response).unwrap(), expected);
        for doc in data["documents"].as_array().unwrap() {
            assert!(expected.contains(doc));
        }
        let params = &page["request"];
        let mut options = params[2].clone();
        options["projection"] = json!({"title":1});
        assert_eq!(
            &request(
                params[0].as_str().unwrap().into(),
                params[1].clone(),
                options
            )
            .unwrap(),
            params
        );
    }
    #[test]
    fn broken_references_and_conflicting_identities_fail_the_entire_page() {
        for page in [
            json!([{"_id":"t","_class":"task","$lookup":{"user":7}}]),
            json!([{"_id":"t","_class":"task"},{"_id":"t","_class":"person"}]),
            json!({"value":[{"_id":"a","_class":"task","$lookup":{"user":[null,1]}}],"lookupMap":{"1":{"_id":"p"}}}),
            json!({"value":[{"_id":"a","_class":"task","$lookup":false}]}),
        ] {
            assert!(matches!(unpack(page), Err(BridgeError::Protocol)));
        }
    }
}
