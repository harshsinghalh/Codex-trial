// SPDX-License-Identifier: EPL-2.0
//! Transaction and query semantics for projected Huly documents.
mod query;
mod rank;
mod schema;
pub use query::*;
pub use rank::*;
pub use schema::Schema;
use serde_json::{Map, Value as V, json};
use std::collections::{BTreeMap, HashSet};
#[derive(Debug, thiserror::Error, PartialEq)]
pub enum Error {
    #[error("invalid transaction")]
    Invalid,
    #[error("unknown operator or transaction class")]
    Unsupported,
    #[error("condition failed")]
    Condition,
    #[error("missing object")]
    Absent,
    #[error("identifier conflict")]
    Conflict,
    #[error("invalid query or rank")]
    Input,
}
type Result<T> = std::result::Result<T, Error>;
type Obj = Map<String, V>;
pub fn field<'a>(v: &'a V, k: &str) -> Result<&'a str> {
    v[k].as_str()
        .filter(|s| !s.is_empty())
        .ok_or(Error::Invalid)
}
fn object(v: &V) -> Result<&Obj> {
    v.as_object().ok_or(Error::Invalid)
}
fn write(v: &mut V, path: &str, value: &V) -> Result<()> {
    let mut current = v;
    if path.is_empty() || path.split('.').count() > 64 {
        return Err(Error::Invalid);
    }
    for key in path.split('.') {
        if key.is_empty() {
            return Err(Error::Invalid);
        }
        if current.is_null() {
            *current = json!({})
        }
        current = match current {
            V::Object(m) => m.entry(key).or_insert(V::Null),
            V::Array(a) => a
                .get_mut(key.parse::<usize>().map_err(|_| Error::Invalid)?)
                .ok_or(Error::Invalid)?,
            _ => return Err(Error::Invalid),
        };
    }
    *current = value.clone();
    Ok(())
}
fn inc(current: &V, amount: &V) -> Result<V> {
    if current.is_null() && amount.is_number() {
        return Ok(amount.clone());
    }
    if let (Some(a), Some(b)) = (current.as_i64(), amount.as_i64()) {
        return Ok(json!(a.checked_add(b).ok_or(Error::Invalid)?));
    }
    serde_json::Number::from_f64(
        current.as_f64().ok_or(Error::Invalid)? + amount.as_f64().ok_or(Error::Invalid)?,
    )
    .map(V::Number)
    .ok_or(Error::Invalid)
}
fn array_op(op: &str, slot: &mut V, arg: &V) -> Result<()> {
    if slot.is_null() {
        *slot = json!([])
    }
    let array = slot.as_array_mut().ok_or(Error::Invalid)?;
    match op {
        "$push" => {
            if let Some(each) = arg.get("$each") {
                let raw = arg["$position"].as_i64().unwrap_or(0);
                let pos = if raw < 0 {
                    array.len().saturating_sub(raw.unsigned_abs() as usize)
                } else {
                    (raw as usize).min(array.len())
                };
                array.splice(
                    pos..pos,
                    each.as_array().ok_or(Error::Invalid)?.iter().cloned(),
                );
            } else {
                array.push(arg.clone())
            }
        }
        "$pull" => array.retain(|x| {
            !if let Some(a) = arg["$in"].as_array() {
                a.contains(x)
            } else if let Some(kv) = arg.as_object() {
                kv.iter().all(|(k, v)| x[k] == *v)
            } else {
                x == arg
            }
        }),
        "$update" => {
            let filter = query::Filter::compile(&arg["$query"], 0)?;
            let changes = object(&arg["$update"])?;
            for e in array {
                if filter.accepts(e) {
                    for (k, v) in changes {
                        write(e, k, v)?
                    }
                }
            }
        }
        _ => return Err(Error::Unsupported),
    };
    Ok(())
}
fn patch(row: &mut V, ops: &V) -> Result<()> {
    for (key, val) in object(ops)? {
        if !key.starts_with('$') {
            write(row, key, val)?;
            continue;
        }
        for (k, v) in object(val)? {
            let obj = row.as_object_mut().ok_or(Error::Invalid)?;
            match key.as_str() {
                "$inc" => {
                    obj.insert(k.into(), inc(obj.get(k).unwrap_or(&V::Null), v)?);
                }
                "$unset" => {
                    obj.remove(k);
                }
                "$rename" => {
                    if let Some(value) = obj.remove(k) {
                        obj.insert(v.as_str().ok_or(Error::Invalid)?.into(), value);
                    }
                }
                op => array_op(op, obj.entry(k).or_insert(V::Null), v)?,
            }
        }
    }
    Ok(())
}
#[derive(Clone, Default, Debug)]
pub struct ModelDb {
    rows: BTreeMap<String, V>,
    seen: HashSet<String>,
    pub hierarchy: Hierarchy,
}
impl ModelDb {
    pub fn get(&self, id: &str) -> Option<&V> {
        self.rows.get(id)
    }
    pub fn rows(&self) -> impl Iterator<Item = &V> {
        self.rows.values()
    }
    pub fn merge(&mut self, row: V) -> Result<()> {
        let id = field(&row, "_id")?.to_owned();
        field(&row, "_class")?;
        self.rows.insert(id, row);
        Ok(())
    }
    pub fn apply(&mut self, tx: &V) -> Result<Vec<String>> {
        let id = field(tx, "_id")?;
        if self.seen.contains(id) {
            return Ok(vec![]);
        }
        let mut changes = vec![];
        match field(tx, "_class")? {
            "core:class:TxApplyIf" => {
                let mut next = self.clone();
                for (key, wanted) in [("match", true), ("notMatch", false)] {
                    if let Some(list) = tx.get(key) {
                        for q in list.as_array().ok_or(Error::Invalid)? {
                            if next
                                .query(field(q, "_class")?, &q["query"], &json!({"limit":1}))?
                                .is_empty()
                                == wanted
                            {
                                return Err(Error::Condition);
                            }
                        }
                    }
                }
                for t in tx["txes"].as_array().ok_or(Error::Invalid)? {
                    changes.extend(next.apply(t)?)
                }
                *self = next;
            }
            "core:class:TxDomainEvent" | "core:class:TxWorkspaceEvent" => {
                field(tx, "domain").or_else(|_| field(tx, "event"))?;
            }
            kind => {
                let oid = field(tx, "objectId")?;
                let class = field(tx, "objectClass")?;
                let mut row = if kind == "core:class:TxCreateDoc" {
                    if self.rows.contains_key(oid) {
                        return Err(Error::Conflict);
                    }
                    let mut doc = V::Object(object(&tx["attributes"])?.clone());
                    for k in ["attachedTo", "attachedToClass", "collection"] {
                        if let Some(v) = tx.get(k) {
                            doc[k] = v.clone()
                        }
                    }
                    doc["_id"] = json!(oid);
                    doc["_class"] = json!(class);
                    doc["space"] = json!(field(tx, "objectSpace")?);
                    for (a, b) in [("createdBy", "modifiedBy"), ("createdOn", "modifiedOn")] {
                        doc[a] = tx.get(a).filter(|v| !v.is_null()).unwrap_or(&tx[b]).clone()
                    }
                    doc
                } else {
                    let mut doc = self.rows.get(oid).ok_or(Error::Absent)?.clone();
                    if doc["_class"] != class {
                        return Err(Error::Conflict);
                    }
                    match kind {
                        "core:class:TxUpdateDoc" => patch(&mut doc, &tx["operations"])?,
                        "core:class:TxMixin" => {
                            let key = field(tx, "mixin")?;
                            if doc[key].is_null() {
                                doc[key] = json!({})
                            }
                            patch(&mut doc[key], &tx["attributes"])?
                        }
                        "core:class:TxRemoveDoc" => {}
                        _ => return Err(Error::Unsupported),
                    }
                    doc
                };
                if row["_id"] != oid || row["_class"] != class {
                    return Err(Error::Invalid);
                }
                row["modifiedBy"] = json!(field(tx, "modifiedBy")?);
                row["modifiedOn"] = json!(tx["modifiedOn"].as_i64().ok_or(Error::Invalid)?);
                if kind == "core:class:TxRemoveDoc" {
                    self.rows.remove(oid);
                } else {
                    self.merge(row)?
                }
                changes.push(oid.to_owned());
            }
        }
        self.seen.insert(id.to_owned());
        Ok(changes)
    }
}
