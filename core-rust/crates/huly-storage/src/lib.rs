// SPDX-License-Identifier: EPL-2.0
//! One encrypted file per server, account and workspace. Only the writer owns mutable state.
mod journal;
mod migration;
mod mobile;
mod rank;
mod subscriptions;
mod windows;
use huly_core::{DocumentQuery, Hierarchy, ModelDb, field};
use huly_crypto::DatabaseKey;
pub use journal::Journal;
use rusqlite::{Connection, OptionalExtension, params};
use serde_json::Value as V;
use std::{path::Path, time::Duration};
pub use subscriptions::Subscriptions;
#[derive(Debug, thiserror::Error)]
pub enum Error {
    #[error("database unavailable")]
    Sql(#[from] rusqlite::Error),
    #[error("document validation failed")]
    Data(#[from] huly_core::Error),
    #[error("invalid serialized document")]
    Json(#[from] serde_json::Error),
    #[error("encryption unavailable")]
    Key,
    #[error("write conflict")]
    Conflict,
    #[error("invalid document update")]
    Invalid,
}
pub type Result<T> = std::result::Result<T, Error>;
/// Delivery can inspect a blocked transaction to check for an earlier commit.
/// A conflict is never permission to transmit the transaction.
pub struct Delivery {
    pub mutation: V,
    pub conflicted: bool,
}

enum Decision<'a> {
    Accept,
    Reject,
    Reconcile(&'a [V]),
}

pub struct Store {
    db: Connection,
    pub hierarchy: Hierarchy,
}
impl Store {
    pub fn open(path: &Path, key: &DatabaseKey) -> Result<Self> {
        let mut db = Connection::open(path)?;
        // SAFETY: the connection and the 32-byte key outlive the synchronous
        // SQLCipher call. No statement or competing connection borrows this handle.
        let status =
            unsafe { rusqlite::ffi::sqlite3_key(db.handle(), key.bytes().as_ptr().cast(), 32) };
        if status != rusqlite::ffi::SQLITE_OK {
            return Err(Error::Key);
        }
        let version: String = db.query_row("PRAGMA cipher_version", [], |r| r.get(0))?;
        if version.is_empty() {
            return Err(Error::Key);
        }
        db.busy_timeout(Duration::from_secs(5))?;
        migration::initialize(&mut db)?;
        rank::register(&mut db)?;
        Ok(Self {
            db,
            hierarchy: Hierarchy::default(),
        })
    }
    pub fn merge_page(&mut self, rows: &[V]) -> Result<()> {
        let tx = self
            .db
            .transaction_with_behavior(rusqlite::TransactionBehavior::Immediate)?;
        for row in rows {
            let id = field(row, "_id")?;
            if let Some(base) = pending_base(&tx, id)? {
                // A delayed page must not roll back a newer confirmed base.
                // The optimistic document can have a later local timestamp.
                if base != *row
                    && base["modifiedOn"].as_i64().unwrap_or(-1)
                        <= row["modifiedOn"].as_i64().unwrap_or(0)
                {
                    rebase(&tx, id, row)?;
                }
            } else {
                let current: Option<i64> = tx
                    .query_row("SELECT modified FROM documents WHERE id=?1", [id], |r| {
                        r.get(0)
                    })
                    .optional()?;
                if current.unwrap_or(-1) <= row["modifiedOn"].as_i64().unwrap_or(0) {
                    save(&tx, id, Some(row))?;
                }
            }
        }
        tx.commit()?;
        Ok(())
    }
    pub fn get(&self, id: &str) -> Result<Option<V>> {
        get(&self.db, id)
    }
    pub fn query(&self, kind: &str, predicate: &V, options: &V) -> Result<Vec<V>> {
        let plan = DocumentQuery::compile(kind, predicate, options)?;
        self.execute(&plan, kind, predicate, options)
    }
    fn execute(
        &self,
        plan: &DocumentQuery<'_>,
        kind: &str,
        predicate: &V,
        options: &V,
    ) -> Result<Vec<V>> {
        if let Some(window) = self.window(kind, predicate, options)? {
            return Ok(window.into_iter().map(|row| plan.project(row)).collect());
        }
        let mut model = ModelDb::default();
        model.hierarchy = self.hierarchy.clone();
        // One bound class set for roots, descendants and all lookup levels.
        // No statement or synchronous database access per match or per edge.
        let classes = plan.required_classes(&self.hierarchy);
        let (sql, args) = match classes {
            Some(classes) => (
                "SELECT body FROM documents WHERE class IN (SELECT value FROM json_each(?1))",
                Some(serde_json::to_string(&classes)?),
            ),
            None => ("SELECT body FROM documents", None),
        };
        let mut stmt = self.db.prepare_cached(sql)?;
        let mut rows = stmt.query(rusqlite::params_from_iter(args))?;
        while let Some(row) = rows.next()? {
            let body = row.get_ref(0)?.as_str().map_err(|_| Error::Invalid)?;
            model.merge(serde_json::from_str(body)?)?;
        }
        Ok(plan.run(&model)?)
    }
    pub fn search(&self, text: &str, limit: usize) -> Result<Vec<V>> {
        if limit == 0 || text.trim().is_empty() {
            return Ok(vec![]);
        }
        let phrases = text
            .split_whitespace()
            .take(16)
            .map(|s| format!("\"{}\"*", s.replace('"', "\"\"")))
            .collect::<Vec<_>>();
        // Only these two constant functions enter the SQL. Text stays bound.
        let ranking = if phrases.len() == 1 {
            "huly_phrase_rank"
        } else {
            "bm25"
        };
        let needle = phrases.join(" AND ");
        // Broad prefixes may match the entire workspace. Rank a bounded set of
        // recently indexed matches, then look up only the requested bodies.
        let limit = limit.min(512);
        let mut stmt = self.db.prepare_cached(&format!(
            "WITH hits AS MATERIALIZED (
                 SELECT rowid AS docno,{ranking}(search_idx) AS score
                 FROM search_idx WHERE search_idx MATCH ?1 ORDER BY rowid DESC LIMIT ?3
             ), best AS MATERIALIZED (
                 SELECT docno,score FROM hits ORDER BY score,docno DESC LIMIT ?2
             )
             SELECT d.body FROM best JOIN documents d ON d.docno=best.docno
             ORDER BY best.score,best.docno DESC",
        ))?;
        let rows = stmt.query_map(params![needle, limit, limit * 2], |r| r.get::<_, String>(0))?;
        rows.map(|v| Ok(serde_json::from_str(&v?)?)).collect()
    }
    pub fn draft(&self, id: &str) -> Result<Option<String>> {
        Ok(self
            .db
            .query_row("SELECT data FROM drafts WHERE id=?1", [id], |r| r.get(0))
            .optional()?)
    }
    pub fn save_draft(&self, id: &str, value: Option<&str>) -> Result<()> {
        if let Some(s) = value {
            self.db.execute(
                "INSERT OR REPLACE INTO drafts VALUES(?1,?2)",
                params![id, s],
            )?;
        } else {
            self.db.execute("DELETE FROM drafts WHERE id=?1", [id])?;
        }
        Ok(())
    }
    /// Remote and local transaction IDs share the same idempotency ledger.
    pub fn apply(&mut self, change: &V, local: bool) -> Result<Vec<String>> {
        let tx = self
            .db
            .transaction_with_behavior(rusqlite::TransactionBehavior::Immediate)?;
        let tid = field(change, "_id")?;
        if tx.execute("INSERT OR IGNORE INTO processed VALUES(?1)", [tid])? == 0 {
            return Ok(vec![]);
        }
        if local && change["_class"] == "core:class:TxApplyIf" {
            let ids = enqueue_group(&tx, change)?;
            tx.commit()?;
            return Ok(ids);
        }
        let mut model = ModelDb::default();
        model.hierarchy = self.hierarchy.clone();
        let id = change["objectId"].as_str();
        let mut before = None;
        if let Some(id) = id {
            before = get(&tx, id)?;
            if let Some(row) = before.as_ref() {
                model.merge(row.clone())?
            }
        } else if local {
            return Err(Error::Invalid);
        } else if change["_class"] == "core:class:TxApplyIf" {
            let mut stmt = tx.prepare("SELECT body FROM documents")?;
            for data in stmt.query_map([], |r| r.get::<_, String>(0))? {
                model.merge(serde_json::from_str(&data?)?)?
            }
        }
        if !local
            && let Some(id) = id
            && let Some(base) = pending_base(&tx, id)?
        {
            let mut confirmed = ModelDb::default();
            if !base.is_null() {
                confirmed.merge(base)?
            }
            confirmed.apply(change)?;
            rebase(&tx, id, confirmed.get(id).unwrap_or(&V::Null))?;
            tx.commit()?;
            return Ok(vec![id.into()]);
        }
        let ids = model.apply(change)?;
        for key in &ids {
            save(&tx, key, model.get(key))?
        }
        if local {
            let oid = id.ok_or(Error::Invalid)?;
            tx.execute(
                "INSERT INTO outbox(txid,object_id,body,base) VALUES(?1,?2,?3,?4)",
                params![
                    tid,
                    oid,
                    change.to_string(),
                    before.unwrap_or_default().to_string()
                ],
            )?;
        }
        tx.commit()?;
        Ok(ids)
    }
    pub fn pending(&self) -> Result<Option<V>> {
        match self.delivery()? {
            Some(head) if head.conflicted => Err(Error::Conflict),
            head => Ok(head.map(|h| h.mutation)),
        }
    }
    pub fn delivery(&self) -> Result<Option<Delivery>> {
        let row = self
            .db
            .query_row(
                "SELECT coalesce(g.body,o.body),o.conflict OR EXISTS(
                  SELECT 1 FROM json_each(g.body,'$.txes') j JOIN outbox x
                  ON x.txid=json_extract(j.value,'$._id') WHERE x.conflict
                ) FROM outbox o LEFT JOIN outbox_groups g ON g.head=o.txid ORDER BY o.seq LIMIT 1",
                [],
                |r| Ok((r.get::<_, String>(0)?, r.get::<_, bool>(1)?)),
            )
            .optional()?;
        row.map(|(raw, conflicted)| {
            Ok(Delivery {
                mutation: serde_json::from_str(&raw)?,
                conflicted,
            })
        })
        .transpose()
    }
    pub fn finish(&mut self, tid: &str, accepted: bool) -> Result<()> {
        self.settle(
            tid,
            if accepted {
                Decision::Accept
            } else {
                Decision::Reject
            },
        )
    }
    /// The transactor has already recorded this ID. Install its current documents
    /// atomically instead of running increments and array edits a second time.
    pub fn reconcile(&mut self, tid: &str, rows: &[V]) -> Result<()> {
        self.settle(tid, Decision::Reconcile(rows))
    }
    fn settle(&mut self, tid: &str, decision: Decision<'_>) -> Result<()> {
        let tx = self
            .db
            .transaction_with_behavior(rusqlite::TransactionBehavior::Immediate)?;
        let group: Option<String>=tx.query_row(
            "SELECT g.body FROM outbox_groups g WHERE g.head=(SELECT txid FROM outbox ORDER BY seq LIMIT 1)",
            [],|r|r.get(0)).optional()?;
        if let Some(raw) = group {
            let envelope: V = serde_json::from_str(&raw)?;
            if field(&envelope, "_id")? != tid {
                return Err(Error::Conflict);
            }
            let children = envelope["txes"].as_array().ok_or(Error::Invalid)?;
            if matches!(decision, Decision::Reconcile(rows) if rows.len() != children.len()) {
                return Err(Error::Invalid);
            }
            for (index, child) in children.iter().enumerate() {
                finish_one(&tx, field(child, "_id")?, &decision, index)?;
            }
        } else {
            if matches!(decision, Decision::Reconcile(rows) if rows.len() != 1) {
                return Err(Error::Invalid);
            }
            finish_one(&tx, tid, &decision, 0)?;
        }
        tx.commit()?;
        Ok(())
    }
}
fn pending_base(db: &Connection, id: &str) -> Result<Option<V>> {
    let base: Option<String> = db
        .query_row(
            "SELECT base FROM outbox WHERE object_id=?1 ORDER BY seq LIMIT 1",
            [id],
            |r| r.get(0),
        )
        .optional()?;
    Ok(base.map(|v| serde_json::from_str(&v)).transpose()?)
}
fn rebase(db: &Connection, id: &str, latest: &V) -> Result<()> {
    let mut model = ModelDb::default();
    if !latest.is_null() {
        model.merge(latest.clone())?
    }
    let mut stmt =
        db.prepare("SELECT seq,body,base,conflict FROM outbox WHERE object_id=?1 ORDER BY seq")?;
    let changes = stmt
        .query_map([id], |r| {
            Ok((
                r.get::<_, i64>(0)?,
                r.get::<_, String>(1)?,
                r.get::<_, String>(2)?,
                r.get::<_, bool>(3)?,
            ))
        })?
        .collect::<rusqlite::Result<Vec<_>>>()?;
    for (seq, raw, prior, blocked) in changes {
        let change: V = serde_json::from_str(&raw)?;
        let prior: V = serde_json::from_str(&prior)?;
        let base = model.get(id).cloned().unwrap_or_default();
        // A refresh alone must never turn an unresolved edit into a write.
        let conflict = blocked || changed(&change, &prior, &base) || model.apply(&change).is_err();
        db.execute(
            "UPDATE outbox SET conflict=?1,base=?2 WHERE seq=?3",
            params![conflict, base.to_string(), seq],
        )?;
        if conflict {
            break;
        }
    }
    save(db, id, model.get(id))
}
fn changed(t: &V, old: &V, new: &V) -> bool {
    if old == new {
        return false;
    }
    if t["_class"] == "core:class:TxMixin" {
        return t["mixin"].as_str().is_none_or(|k| old[k] != new[k]);
    }
    let Some(ops) = t["operations"].as_object() else {
        return true;
    };
    let differs = |k: &str| huly_core::lookup(old, k) != huly_core::lookup(new, k);
    ops.iter().any(|(key, v)| {
        if key.starts_with('$') {
            v.as_object().is_none_or(|o| o.keys().any(|k| differs(k)))
        } else {
            differs(key)
        }
    })
}
fn get(db: &Connection, id: &str) -> Result<Option<V>> {
    let data: Option<String> = db
        .query_row("SELECT body FROM documents WHERE id=?1", [id], |r| r.get(0))
        .optional()?;
    Ok(data.map(|s| serde_json::from_str(&s)).transpose()?)
}
fn save(db: &Connection, id: &str, row: Option<&V>) -> Result<()> {
    db.execute(
        "DELETE FROM search_idx WHERE rowid=(SELECT rowid FROM documents WHERE id=?1)",
        [id],
    )?;
    if let Some(v) = row {
        let kind = field(v, "_class")?;
        let raw = v.to_string();
        db.execute("INSERT INTO documents(id,class,space,modified,author,body) VALUES(?1,?2,?3,?4,?5,?6) ON CONFLICT(id) DO UPDATE SET class=excluded.class,space=excluded.space,modified=excluded.modified,author=excluded.author,body=excluded.body",
    params![id,kind,v["space"].as_str(),v["modifiedOn"].as_i64().unwrap_or(0),v["modifiedBy"].as_str(),raw])?;
        let text = [
            "title",
            "name",
            "identifier",
            "message",
            "description",
            "summary",
        ]
        .iter()
        .filter_map(|k| v[k].as_str())
        .collect::<Vec<_>>()
        .join(" ");
        if !text.is_empty() {
            db.execute("INSERT INTO search_idx(rowid,id,content) SELECT rowid,id,?1 FROM documents WHERE id=?2",params![text,id])?;
        }
    } else {
        db.execute("DELETE FROM documents WHERE id=?1", [id])?;
    }
    Ok(())
}

// Keep independent per-document rebase information under one retryable Huly commit.
// Cross-object predicates require a server response and cannot be decided from a partial cache.
fn enqueue_group(tx: &Connection, change: &V) -> Result<Vec<String>> {
    let edits = change["txes"].as_array().ok_or(Error::Invalid)?;
    if edits.is_empty()
        || edits.len() > 512
        || ["match", "notMatch"]
            .into_iter()
            .any(|key| change[key].as_array().is_none_or(|v| !v.is_empty()))
    {
        return Err(Error::Invalid);
    }
    let mut ids = Vec::with_capacity(edits.len());
    for edit in edits {
        let id = field(edit, "objectId")?;
        let tid = field(edit, "_id")?;
        if !matches!(
            field(edit, "_class")?,
            "core:class:TxCreateDoc"
                | "core:class:TxUpdateDoc"
                | "core:class:TxRemoveDoc"
                | "core:class:TxMixin"
        ) || ids.iter().any(|other| other == id)
        {
            return Err(Error::Invalid);
        }
        let before = get(tx, id)?;
        let mut row = ModelDb::default();
        if let Some(value) = before.as_ref() {
            row.merge(value.clone())?
        }
        row.apply(edit)?;
        tx.execute("INSERT INTO processed VALUES(?1)", [tid])?;
        save(tx, id, row.get(id))?;
        tx.execute(
            "INSERT INTO outbox(txid,object_id,body,base) VALUES(?1,?2,?3,?4)",
            params![
                tid,
                id,
                edit.to_string(),
                before.unwrap_or_default().to_string()
            ],
        )?;
        ids.push(id.to_owned());
    }
    tx.execute(
        "INSERT INTO outbox_groups(head,body) VALUES(?1,?2)",
        params![field(&edits[0], "_id")?, change.to_string()],
    )?;
    Ok(ids)
}

fn finish_one(tx: &Connection, tid: &str, decision: &Decision<'_>, index: usize) -> Result<()> {
    let (next, id, base, body, conflict): (String, String, String, String, bool) = tx.query_row(
        "SELECT txid,object_id,base,body,conflict FROM outbox ORDER BY seq LIMIT 1",
        [],
        |r| Ok((r.get(0)?, r.get(1)?, r.get(2)?, r.get(3)?, r.get(4)?)),
    )?;
    if next != tid || matches!(decision, Decision::Accept) && conflict {
        return Err(Error::Conflict);
    }
    tx.execute("DELETE FROM outbox WHERE txid=?1", [tid])?;
    let mut row: V = serde_json::from_str(&base)?;
    if let Decision::Reconcile(rows) = decision {
        let edit: V = serde_json::from_str(&body)?;
        let latest = &rows[index];
        if latest.is_null() {
            if edit["_class"] != "core:class:TxRemoveDoc" {
                return Err(Error::Conflict);
            }
        } else if field(latest, "_id")? != id
            || latest["_class"] != edit["objectClass"]
            || latest["modifiedOn"].as_i64().unwrap_or(-1)
                < row["modifiedOn"].as_i64().unwrap_or(-1)
        {
            return Err(Error::Conflict);
        }
        row = latest.clone();
    } else if matches!(decision, Decision::Accept) {
        let mut model = ModelDb::default();
        if !row.is_null() {
            model.merge(row)?
        }
        model.apply(&serde_json::from_str(&body)?)?;
        row = model.get(&id).cloned().unwrap_or_default();
    }
    rebase(tx, &id, &row)?;
    Ok(())
}
