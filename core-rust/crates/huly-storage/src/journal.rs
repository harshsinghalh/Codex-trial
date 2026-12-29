// SPDX-License-Identifier: EPL-2.0
use super::*;
use huly_crdt::Document;
pub struct Journal {
    pub doc: Document,
    pub head: i64,
    pub acknowledged: i64,
}
fn load(db: &Connection, id: &str) -> Result<Journal> {
    let mut state = Journal {
        doc: Document::new(),
        head: 0,
        acknowledged: 0,
    };
    let mut stmt =
        db.prepare_cached("SELECT seq,delta,synced FROM crdt_updates WHERE id=?1 ORDER BY seq")?;
    let mut rows = stmt.query([id])?;
    while let Some(row) = rows.next()? {
        let seq = row.get(0)?;
        let bytes: Vec<u8> = row.get(1)?;
        state.doc.apply(&bytes).map_err(|_| Error::Invalid)?;
        state.head = seq;
        if row.get::<_, bool>(2)? {
            state.acknowledged = seq
        }
    }
    Ok(state)
}
impl Store {
    pub fn journal(&self, id: &str) -> Result<Journal> {
        load(&self.db, id)
    }
    pub fn append(&mut self, id: &str, expected: i64, update: &[u8]) -> Result<i64> {
        let tx = self
            .db
            .transaction_with_behavior(rusqlite::TransactionBehavior::Immediate)?;
        let current: i64 = tx.query_row(
            "SELECT COALESCE(max(seq),0) FROM crdt_updates WHERE id=?1",
            [id],
            |r| r.get(0),
        )?;
        if current != expected {
            return Err(Error::Conflict);
        }
        Document::from_update(update).map_err(|_| Error::Invalid)?;
        let seq = current.checked_add(1).ok_or(Error::Conflict)?;
        tx.execute(
            "INSERT INTO crdt_updates VALUES(?1,?2,?3,0)",
            params![id, seq, update],
        )?;
        tx.commit()?;
        Ok(seq)
    }
    /// Only use a durable confirmation watermark, never a socket receipt.
    pub fn confirm(&mut self, id: &str, watermark: i64) -> Result<()> {
        let tx = self
            .db
            .transaction_with_behavior(rusqlite::TransactionBehavior::Immediate)?;
        let state = load(&tx, id)?;
        if watermark > state.head || watermark < state.acknowledged {
            return Err(Error::Conflict);
        }
        tx.execute(
            "UPDATE crdt_updates SET synced=1 WHERE id=?1 AND seq<=?2",
            params![id, watermark],
        )?;
        let count: i64 = tx.query_row(
            "SELECT count(*) FROM crdt_updates WHERE id=?1 AND synced=1",
            [id],
            |r| r.get(0),
        )?;
        if count > 200 && state.head == watermark {
            tx.execute("DELETE FROM crdt_updates WHERE id=?1", [id])?;
            tx.execute(
                "INSERT INTO crdt_updates VALUES(?1,?2,?3,1)",
                params![id, watermark, state.doc.snapshot()],
            )?;
        }
        tx.commit()?;
        Ok(())
    }
}
