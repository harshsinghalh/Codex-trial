// SPDX-License-Identifier: EPL-2.0
use super::*;
use huly_crdt::{
    Document,
    client::{Address, Channel, Collaborator, Event},
};
use tokio::runtime::Runtime;
#[derive(uniffi::Record)]
pub struct EditorSnapshot {
    pub tree: String,
    pub head: i64,
    pub acknowledged: i64,
}
#[derive(uniffi::Record)]
pub struct TextEdit {
    pub path: Vec<u32>,
    pub start: u32,
    pub end: u32,
    pub text: String,
}
#[derive(uniffi::Record)]
pub struct EditReceipt {
    pub head: i64,
    pub delta: Vec<u8>,
}
#[uniffi::export]
impl Engine {
    pub fn editor_snapshot(&self, id: String, field: String) -> Result<EditorSnapshot> {
        let journal = self.lock()?.db.journal(&id)?;
        Ok(EditorSnapshot {
            tree: journal.doc.markup(&field, true)?.to_string(),
            head: journal.head,
            acknowledged: journal.acknowledged,
        })
    }
    pub fn edit_structure(
        &self,
        id: String,
        head: i64,
        field: String,
        action: String,
    ) -> Result<EditReceipt> {
        let mut state = self.lock()?;
        let current = state.db.journal(&id)?;
        if current.head != head {
            return Err(BridgeError::Conflict);
        }
        let delta = current.doc.structure(&field, &decode(&action)?)?;
        Ok(EditReceipt {
            head: state.db.append(&id, head, &delta)?,
            delta,
        })
    }
    pub fn edit_text(
        &self,
        id: String,
        head: i64,
        field: String,
        edit: TextEdit,
    ) -> Result<EditReceipt> {
        let mut state = self.lock()?;
        let current = state.db.journal(&id)?;
        if current.head != head {
            return Err(BridgeError::Conflict);
        }
        let delta = current
            .doc
            .splice(&field, &edit.path, edit.start, edit.end, &edit.text)?;
        Ok(EditReceipt {
            head: state.db.append(&id, head, &delta)?,
            delta,
        })
    }
    pub fn format_text(
        &self,
        id: String,
        head: i64,
        field: String,
        range: TextEdit,
        enabled: bool,
    ) -> Result<EditReceipt> {
        let mut state = self.lock()?;
        let current = state.db.journal(&id)?;
        if current.head != head {
            return Err(BridgeError::Conflict);
        }
        let delta = current.doc.format(
            &field,
            &range.path,
            range.start,
            range.end,
            &range.text,
            enabled,
        )?;
        Ok(EditReceipt {
            head: state.db.append(&id, head, &delta)?,
            delta,
        })
    }
}
/// Hocuspocus 2.15 replies to each SyncStep2 or Update with one FIFO SyncStatus.
/// A socket write alone cannot establish a confirmation watermark.
#[derive(Default)]
struct Receipts(std::collections::VecDeque<i64>);
impl Receipts {
    fn send(&mut self, through: i64) -> Result<()> {
        if self.0.len() >= 128 || self.0.back().is_some_and(|n| *n > through) {
            return Err(BridgeError::Resync);
        }
        self.0.push_back(through);
        Ok(())
    }
    fn complete(&mut self, ok: bool) -> Result<i64> {
        if !ok {
            self.0.clear();
            return Err(BridgeError::Rejected);
        }
        self.0.pop_front().ok_or(BridgeError::Protocol)
    }
}
struct Connection {
    covered: i64,
    receipts: Receipts,
    stream: Channel,
    doc: Document,
    clock: u32,
    latest: Option<Vec<u8>>,
}
#[derive(uniffi::Object)]
pub struct EditorChannel {
    engine: Arc<Engine>,
    address: Address,
    wire: Mutex<Connection>,
    runtime: Arc<Runtime>,
}
impl Session {
    fn collaborator(&self) -> Result<Collaborator> {
        Ok(Collaborator {
            network: self.backend.network.clone(),
            endpoint: self.backend.service("COLLABORATOR_URL")?,
            token: self.credential()?,
        })
    }
}
#[uniffi::export]
impl Session {
    pub fn get_markup(
        &self,
        class_ref: String,
        id: String,
        field: String,
        source: Option<String>,
    ) -> Result<String> {
        let address = Address::new(&self.workspace, &class_ref, &id, &field)?;
        let data = self.runtime.block_on(self.collaborator()?.markup(
            &address,
            "getContent",
            source.as_deref(),
        ))?;
        Ok(data.as_str().unwrap_or_default().into())
    }
    pub fn join_editor(
        &self,
        engine: Arc<Engine>,
        class_ref: String,
        id: String,
        field: String,
        source: Option<String>,
    ) -> Result<Arc<EditorChannel>> {
        if self.server != engine.server || self.workspace != engine.workspace {
            return Err(BridgeError::Credential);
        }
        let address = Address::new(&self.workspace, &class_ref, &id, &field)?;
        let journal = engine.lock()?.db.journal(&address.blob)?;
        let doc = journal.doc;
        let stream =
            self.runtime
                .block_on(self.collaborator()?.open(&address, &doc, source.as_deref()))?;
        let wire = Mutex::new(Connection {
            stream,
            doc,
            covered: journal.head,
            receipts: Receipts::default(),
            clock: 0,
            latest: None,
        });
        Ok(Arc::new(EditorChannel {
            engine,
            address,
            wire,
            runtime: self.runtime.clone(),
        }))
    }
}
impl EditorChannel {
    fn lock(&self) -> Result<MutexGuard<'_, Connection>> {
        self.wire.lock().map_err(|_| BridgeError::Resync)
    }
}
#[uniffi::export]
impl EditorChannel {
    pub fn writable(&self) -> Result<bool> {
        Ok(self.lock()?.stream.writable)
    }
    pub fn flush_pending(&self) -> Result<i64> {
        let mut wire = self.lock()?;
        if !wire.stream.writable {
            return Err(BridgeError::Rejected);
        }
        let current = self.engine.lock()?.db.journal(&self.address.blob)?;
        if current.head > wire.covered {
            let delta = current.doc.delta(&wire.doc.vector())?;
            wire.doc.apply(&delta)?;
            self.runtime.block_on(wire.stream.update(&delta))?;
            wire.covered = current.head;
            wire.receipts.send(current.head)?;
        }
        Ok(wire.covered)
    }
    pub fn publish_cursor(
        &self,
        path: Vec<u32>,
        anchor: u32,
        head: u32,
        user: String,
    ) -> Result<()> {
        let mut wire = self.lock()?;
        wire.clock = wire.clock.checked_add(1).ok_or(BridgeError::Resync)?;
        let state = wire.doc.awareness(
            &self.address.field,
            &path,
            (anchor, head),
            decode(&user)?,
            wire.clock,
        )?;
        self.runtime.block_on(wire.stream.awareness(&state))?;
        wire.latest = Some(state);
        Ok(())
    }
    pub fn receive(&self, wait_ms: u32) -> Result<Option<String>> {
        let mut wire = self.lock()?;
        let Connection {
            stream,
            doc,
            latest,
            receipts,
            covered,
            ..
        } = &mut *wire;
        let Some(event) = self.runtime.block_on(stream.next(doc, wait_ms))? else {
            return Ok(None);
        };
        let result = match event {
            Event::Delta(delta) => {
                let id = &self.address.blob;
                let mut state = self.engine.lock()?;
                let current = state.db.journal(id)?;
                let before = current.doc.snapshot();
                current.doc.apply(&delta)?;
                let head = if current.doc.snapshot() != before {
                    state.db.append(id, current.head, &delta)?
                } else {
                    current.head
                };
                if *covered == current.head {
                    *covered = head;
                    if current.acknowledged == current.head && head > current.head {
                        state.db.confirm(id, head)?;
                    }
                }
                json!({"event":"document","head":head})
            }
            Event::Replied => {
                if stream.writable {
                    receipts.send(*covered)?;
                }
                json!({"event":"replied"})
            }
            Event::Applied(ok) => {
                if !ok {
                    stream.writable = false;
                }
                let head = receipts.complete(ok)?;
                let id = &self.address.blob;
                let mut state = self.engine.lock()?;
                if head > state.db.journal(id)?.acknowledged {
                    state.db.confirm(id, head)?;
                }
                json!({"event":"applied","ok":ok,"head":head})
            }
            Event::Awareness(raw) => json!({"event":"cursors","peers":doc.peers(&raw)?}),
            Event::Query => {
                if let Some(data) = latest.as_ref() {
                    self.runtime.block_on(stream.awareness(data))?
                }
                return Ok(None);
            }
            Event::Stateless => return Ok(None),
        };
        Ok(Some(result.to_string()))
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn confirmations_do_not_cover_later_edits() {
        let mut receipts = Receipts::default();
        receipts.send(4).unwrap();
        receipts.send(9).unwrap();
        assert_eq!(receipts.complete(true).unwrap(), 4);
        assert!(receipts.send(5).is_err());
        assert!(matches!(
            receipts.complete(false),
            Err(BridgeError::Rejected)
        ));
        assert!(receipts.complete(true).is_err());
    }
}
