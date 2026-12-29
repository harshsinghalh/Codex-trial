// SPDX-License-Identifier: EPL-2.0
use crate::{Error, Result, auth::Identity, events::Event, now};
use huly_crypto::{DatabaseKey, mobile};
use rusqlite::{Connection, OptionalExtension, params};
use std::{
    path::Path,
    sync::{Arc, Mutex},
    time::Duration,
};

#[derive(Clone)]
pub struct Registry(Arc<Mutex<Connection>>);
pub struct Message {
    pub row: i64,
    pub provider: String,
    pub endpoint: String,
    pub wire: String,
    pub attempts: i64,
    pub generation: String,
    expires: i64,
}
const DELIVERY_SECONDS: i64 = 86_400;

// A late broker record consumes its original window. A clock ahead of ours
// cannot extend it, and a missing broker timestamp falls back to receipt.
fn deadline(posted: Option<i64>, received: i64) -> Option<i64> {
    let expires = posted
        .unwrap_or(received)
        .min(received)
        .saturating_add(DELIVERY_SECONDS);
    (expires > received).then_some(expires)
}
impl Message {
    pub(crate) fn remaining_at(&self, time: i64) -> Option<i64> {
        let seconds = self.expires.saturating_sub(time).min(DELIVERY_SECONDS);
        (seconds > 0).then_some(seconds)
    }
}
#[derive(Clone, Copy)]
pub enum Outcome {
    Accepted,
    Retry,
    Elapsed,
    Expired,
}

const COUNT_DEVICES: &str =
    "SELECT count(*) FROM devices WHERE workspace=? AND account=? AND id<>?";
const UPSERT:&str="INSERT INTO devices(workspace,account,id,address,provider,endpoint,expires,generation)
 VALUES(?,?,?,?,?,?,?,?) ON CONFLICT(workspace,account,id) DO UPDATE SET
 endpoint=excluded.endpoint,provider=excluded.provider,expires=excluded.expires,generation=excluded.generation";
const RECIPIENTS: &str =
    "SELECT id,address FROM devices WHERE workspace=? AND account=? AND expires>? AND since<=?";
const INSERT: &str = "INSERT INTO deliveries(workspace,account,device,notice,wire,ready,expires)
 VALUES(?,?,?,?,?,?,?) ON CONFLICT(workspace,account,device,notice) DO NOTHING";
const NEXT: &str =
    "SELECT d.seq,r.provider,r.endpoint,d.wire,d.attempts,r.generation,min(d.expires,r.expires)
 FROM deliveries d JOIN devices r ON (r.workspace,r.account,r.id)=(d.workspace,d.account,d.device)
 WHERE d.wire IS NOT NULL AND d.ready<=?1 ORDER BY d.ready,d.seq LIMIT 1";
const CURRENT:&str="SELECT EXISTS(SELECT 1 FROM deliveries d JOIN devices r
 ON (r.workspace,r.account,r.id)=(d.workspace,d.account,d.device) WHERE d.seq=? AND r.generation=?)";

impl Registry {
    pub fn open(path: &Path, seed: &[u8]) -> Result<Self> {
        let db = Connection::open(path)?;
        let key = DatabaseKey::new(seed, "huly.gateway.registry.v1").map_err(|_| Error::Config)?;
        // SAFETY: the connection and its key stay alive until sqlite3_key returns.
        let rc =
            unsafe { rusqlite::ffi::sqlite3_key(db.handle(), key.bytes().as_ptr().cast(), 32) };
        if rc != rusqlite::ffi::SQLITE_OK {
            return Err(Error::Storage);
        }
        let version: String = db.query_row("PRAGMA cipher_version", [], |row| row.get(0))?;
        if version.is_empty() {
            return Err(Error::Storage);
        }
        db.busy_timeout(Duration::from_secs(4))?;
        db.execute_batch(include_str!("registry.sql"))?;
        Ok(Self(Arc::new(Mutex::new(db))))
    }
    async fn run<T: Send + 'static>(
        &self,
        op: impl FnOnce(&mut Connection) -> Result<T> + Send + 'static,
    ) -> Result<T> {
        let lock = self.0.clone();
        tokio::task::spawn_blocking(move || {
            let mut db = lock.lock().map_err(|_| Error::Storage)?;
            op(&mut db)
        })
        .await
        .map_err(|_| Error::Storage)?
    }
    pub async fn register(
        &self,
        user: Identity,
        bytes: [u8; 32],
        provider: String,
        endpoint: String,
    ) -> Result<String> {
        self.run(move |db| {
            let id = mobile::device(&bytes);
            let tx = db.transaction()?;
            tx.execute("DELETE FROM devices WHERE expires<=?1", [now()])?;
            let count: u32 = tx.query_row(
                COUNT_DEVICES,
                params![user.workspace, user.account, id],
                |r| r.get(0),
            )?;
            if count >= 32 {
                return Err(Error::Busy);
            }
            let generation = uuid::Uuid::new_v4().to_string();
            tx.execute(
                UPSERT,
                params![
                    user.workspace,
                    user.account,
                    id,
                    bytes,
                    provider,
                    endpoint,
                    user.expires,
                    generation
                ],
            )?;
            tx.commit()?;
            Ok(id)
        })
        .await
    }
    pub async fn revoke(&self, user: Identity, device: String) -> Result<bool> {
        self.run(move |db| {
            Ok(db.execute(
                "DELETE FROM devices WHERE workspace=? AND account=? AND id=?",
                params![user.workspace, user.account, device],
            )? == 1)
        })
        .await
    }
    pub async fn enqueue_at(&self, event: Event, posted: Option<i64>) -> Result<usize> {
        self.run(move |db| {
            let time = now();
            let Some(expires) = deadline(posted, time) else {
                return Ok(0);
            };
            let tx = db.transaction()?;
            let mut inserted = 0;
            {
                let mut q = tx.prepare(RECIPIENTS)?;
                let recipients =
                    params![event.workspace, event.account, time, posted.unwrap_or(time)];
                let rows = q.query_map(recipients, |r| {
                    Ok((r.get::<_, String>(0)?, r.get::<_, [u8; 32]>(1)?))
                })?;
                for row in rows {
                    let (device, address) = row?;
                    let wire =
                        mobile::encrypt(address, &event.workspace, &event.account, &event.clear)
                            .map_err(|_| Error::Storage)?
                            .to_string();
                    inserted += tx.execute(
                        INSERT,
                        params![
                            event.workspace,
                            event.account,
                            device,
                            event.id,
                            wire,
                            time,
                            expires
                        ],
                    )?;
                }
            }
            tx.commit()?;
            Ok(inserted)
        })
        .await
    }
    pub async fn due(&self) -> Result<Option<Message>> {
        self.run(|db| {
            let time = now();
            db.execute("DELETE FROM devices WHERE expires<=?", [time])?;
            db.execute("DELETE FROM deliveries WHERE expires<=?", [time])?;
            Ok(db
                .query_row(NEXT, [time], |r| {
                    Ok(Message {
                        row: r.get(0)?,
                        provider: r.get(1)?,
                        endpoint: r.get(2)?,
                        wire: r.get(3)?,
                        attempts: r.get(4)?,
                        generation: r.get(5)?,
                        expires: r.get(6)?,
                    })
                })
                .optional()?)
        })
        .await
    }
    pub async fn finish(&self, item: Message, outcome: Outcome) -> Result<()> {
        self.run(move |db| {
            let tx = db.transaction()?;
            // Late responses cannot invalidate a newly rotated endpoint.
            let current: bool =
                tx.query_row(CURRENT, params![item.row, item.generation], |r| r.get(0))?;
            if current {
                match outcome {
                    // A message whose time ran out is not a revoked registration.
                    Outcome::Accepted | Outcome::Elapsed => {
                        tx.execute("UPDATE deliveries SET wire=NULL WHERE seq=?", [item.row])?;
                    }
                    Outcome::Expired => {
                        tx.execute("DELETE FROM devices WHERE generation=?", [item.generation])?;
                    }
                    Outcome::Retry => {
                        let delay = (1_i64 << item.attempts.min(10)).min(900);
                        tx.execute(
                            "UPDATE deliveries SET ready=?,attempts=attempts+1 WHERE seq=?",
                            params![now() + delay, item.row],
                        )?;
                    }
                }
            }
            tx.commit()?;
            Ok(())
        })
        .await
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use huly_crypto::InboxKey;
    use huly_rpc::SecretToken;

    #[test]
    fn broker_lag_and_clock_skew_cannot_extend_the_deadline() {
        let now = 200_000;
        assert_eq!(deadline(None, now), Some(now + DELIVERY_SECONDS));
        assert_eq!(deadline(Some(i64::MAX), now), deadline(None, now));
        assert_eq!(deadline(Some(i64::MIN), now), None);
        assert_eq!(deadline(Some(now - DELIVERY_SECONDS), now), None);
        assert_eq!(
            deadline(Some(now + 1 - DELIVERY_SECONDS), now),
            Some(now + 1)
        );
    }

    #[tokio::test]
    async fn delayed_notice_retains_its_deadline_across_retries_and_reopen() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("registry");
        let db = Registry::open(&path, &[1; 32]).unwrap();
        let time = now();
        let user = Identity {
            workspace: "workspace".into(),
            account: "recipient".into(),
            expires: time + 2 * DELIVERY_SECONDS,
            token: SecretToken::new("local-test".into()).unwrap(),
        };
        db.register(
            user.clone(),
            InboxKey::generate().address(),
            "fcm".into(),
            "local-device".into(),
        )
        .await
        .unwrap();
        // Give this device a two-day registration history without sleeping.
        db.0.lock()
            .unwrap()
            .execute("UPDATE devices SET since=?", [time - 2 * DELIVERY_SECONDS])
            .unwrap();
        let notice = |id: &str| Event {
            workspace: user.workspace.clone(),
            account: user.account.clone(),
            id: id.into(),
            clear: b"private notice".to_vec(),
        };
        let old = time - DELIVERY_SECONDS;
        assert_eq!(db.enqueue_at(notice("stale"), Some(old)).await.unwrap(), 0);
        assert!(db.due().await.unwrap().is_none());
        let posted = old + 300;
        assert_eq!(
            db.enqueue_at(notice("delayed"), Some(posted))
                .await
                .unwrap(),
            1
        );
        let first = db.due().await.unwrap().unwrap();
        assert_eq!(first.remaining_at(time), Some(300));
        db.finish(first, Outcome::Retry).await.unwrap();
        drop(db);

        let db = Registry::open(&path, &[1; 32]).unwrap();
        // Advance only the retry scheduler. The original delivery deadline must survive.
        db.0.lock()
            .unwrap()
            .execute("UPDATE deliveries SET ready=0", [])
            .unwrap();
        let retry = db.due().await.unwrap().unwrap();
        assert_eq!(retry.attempts, 1);
        assert_eq!(retry.remaining_at(time + 1), Some(299));
        assert_eq!(retry.remaining_at(time + 300), None);
        assert_eq!(retry.remaining_at(time + 301), None);
        db.finish(retry, Outcome::Elapsed).await.unwrap();
        assert!(db.due().await.unwrap().is_none());
        assert_eq!(
            db.enqueue_at(notice("delayed"), Some(posted))
                .await
                .unwrap(),
            0
        );
        assert_eq!(db.enqueue_at(notice("new"), None).await.unwrap(), 1);
    }
}
