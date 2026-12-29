// SPDX-License-Identifier: EPL-2.0
//! A foreground session and WorkManager can open independent engines on one
//! database. Serialize the ledger check, send and acknowledgement per file.
//! No connection or database mutex is held during a network call.
use super::*;
use std::{
    path::PathBuf,
    sync::{LazyLock, Weak},
};

type Senders = HashMap<PathBuf, Weak<Mutex<()>>>;
static SENDERS: LazyLock<Mutex<Senders>> = LazyLock::new(Mutex::default);

pub(crate) fn sender(path: &str) -> Result<Arc<Mutex<()>>> {
    let key = std::fs::canonicalize(path).map_err(|_| BridgeError::Storage)?;
    let mut senders = SENDERS.lock().map_err(|_| BridgeError::Resync)?;
    if let Some(permit) = senders.get(&key).and_then(Weak::upgrade) {
        return Ok(permit);
    }
    senders.retain(|_, weak| weak.strong_count() != 0);
    let permit = Arc::new(Mutex::new(()));
    senders.insert(key, Arc::downgrade(&permit));
    Ok(permit)
}

fn edits(mutation: &V) -> &[V] {
    if mutation["_class"] == "core:class:TxApplyIf" {
        mutation["txes"]
            .as_array()
            .map_or(&[], |txes| txes.as_slice())
    } else {
        std::slice::from_ref(mutation)
    }
}

pub(crate) fn kinds(mutation: &V) -> Vec<String> {
    edits(mutation)
        .iter()
        .filter_map(|edit| edit["objectClass"].as_str().map(str::to_owned))
        .collect()
}

impl Session {
    fn by_id(&self, class: &str, id: &str) -> Result<Option<V>> {
        let result = self.runtime.block_on(
            self.client
                .call("findAll", json!([class, {"_id": id}, {"limit": 1}])),
        )?;
        let rows = result
            .as_array()
            .or_else(|| result["value"].as_array())
            .ok_or(BridgeError::Protocol)?;
        match rows.as_slice() {
            [] => Ok(None),
            [row] if row["_id"] == id => Ok(Some(row.clone())),
            _ => Err(BridgeError::Protocol),
        }
    }

    fn committed(&self, mutation: &V) -> Result<bool> {
        // The upstream client checks the first child, not the wrapper ID.
        let check_id = edits(mutation)
            .first()
            .and_then(|edit| edit["_id"].as_str())
            .ok_or(BridgeError::Input)?;
        Ok(self.by_id("core:class:Tx", check_id)?.is_some())
    }

    pub(crate) fn check_delivery_account(&self, engine: &Engine) -> Result<()> {
        let user = self
            .runtime
            .block_on(self.client.call("getAccount", json!([])))?;
        if user["uuid"] != engine.account {
            return Err(BridgeError::Credential);
        }
        Ok(())
    }

    fn confirmed_rows(&self, mutation: &V) -> Result<Vec<V>> {
        edits(mutation)
            .iter()
            .map(|edit| {
                let class = edit["objectClass"].as_str().ok_or(BridgeError::Input)?;
                let id = edit["objectId"].as_str().ok_or(BridgeError::Input)?;
                match self.by_id(class, id)? {
                    Some(row) => Ok(row),
                    None if edit["_class"] == "core:class:TxRemoveDoc" => Ok(V::Null),
                    None => Err(BridgeError::Resync),
                }
            })
            .collect()
    }

    pub(crate) fn deliver_one(&self, engine: &Engine) -> Result<Option<(Vec<String>, bool)>> {
        let _guard = engine.sender.lock().map_err(|_| BridgeError::Resync)?;
        let Some(head) = engine.lock()?.db.delivery()? else {
            return Ok(None);
        };
        let mutation = head.mutation;
        let id = mutation["_id"].as_str().ok_or(BridgeError::Input)?;
        let committed = self.committed(&mutation)?;
        let accepted = if committed {
            true
        } else {
            // A page or remote edit can arrive while awaiting the ledger.
            if head.conflicted || engine.lock()?.db.pending()?.as_ref() != Some(&mutation) {
                return Err(BridgeError::Conflict);
            }
            match self
                .runtime
                .block_on(self.client.call("tx", json!([mutation])))
            {
                Ok(result) if mutation["_class"] == "core:class:TxApplyIf" => {
                    session::apply_outcome(&result)?
                }
                Ok(_) => true,
                Err(huly_rpc::Error::Rejected) => false,
                Err(e) => return Err(e.into()),
            }
        };
        let result = engine.lock()?.db.finish(id, accepted);
        if accepted && matches!(result, Err(huly_storage::Error::Conflict)) {
            // A refresh can have incorporated a committed edit before its reply
            // arrived. Only positive proof of delivery permits reconciliation.
            let rows = self.confirmed_rows(&mutation)?;
            engine.lock()?.db.reconcile(id, &rows)?;
        } else {
            result?;
        }
        Ok(Some((kinds(&mutation), accepted)))
    }
}

#[uniffi::export]
impl Session {
    /// Resolve only the blocked envelope that was shown to the user. An
    /// intervening receipt wins over a request to drop the local change.
    pub fn discard_conflict(&self, engine: Arc<Engine>, expected: String) -> Result<bool> {
        if self.workspace != engine.workspace || self.server != engine.server {
            return Err(BridgeError::Credential);
        }
        self.check_delivery_account(&engine)?;
        let guard = engine.sender.lock().map_err(|_| BridgeError::Resync)?;
        let head = engine.lock()?.db.delivery()?.ok_or(BridgeError::Conflict)?;
        if !head.conflicted || head.mutation["_id"] != expected {
            return Err(BridgeError::Conflict);
        }
        let delivered = self.committed(&head.mutation)?;
        if delivered {
            let rows = self.confirmed_rows(&head.mutation)?;
            engine.lock()?.db.reconcile(&expected, &rows)?;
        } else {
            engine.lock()?.db.finish(&expected, false)?;
        }
        drop(guard);
        engine.publish(kinds(&head.mutation))?;
        Ok(delivered)
    }
}
