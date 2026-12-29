// SPDX-License-Identifier: EPL-2.0
use super::{Error, Result, Store};
use huly_crypto::{InboxKey, mobile};
use rusqlite::{OptionalExtension, TransactionBehavior};
use zeroize::Zeroizing;

impl Store {
    pub fn notification_key(&mut self, create: bool) -> Result<Option<InboxKey>> {
        let tx = self
            .db
            .transaction_with_behavior(TransactionBehavior::Immediate)?;
        tx.execute_batch("CREATE TABLE IF NOT EXISTS mobile_key(slot INTEGER PRIMARY KEY CHECK(slot=1),secret BLOB NOT NULL CHECK(length(secret)=32))")?;
        let stored = tx
            .query_row("SELECT secret FROM mobile_key WHERE slot=1", [], |r| {
                r.get::<_, [u8; 32]>(0).map(Zeroizing::new)
            })
            .optional()?;
        let key = match stored {
            Some(bytes) => Some(InboxKey::restore(*bytes)),
            None if create => {
                let key = InboxKey::generate();
                tx.execute(
                    "INSERT INTO mobile_key(slot,secret) VALUES(1,?1)",
                    [key.secret().as_slice()],
                )?;
                Some(key)
            }
            None => None,
        };
        tx.commit()?;
        Ok(key)
    }
    pub fn forget_notification_key(&mut self, device: &str) -> Result<()> {
        let Some(key) = self.notification_key(false)? else {
            return Ok(());
        };
        if mobile::device(&key.address()) != device {
            return Err(Error::Conflict);
        }
        self.db.execute(
            "DELETE FROM mobile_key WHERE slot=1 AND secret=?1",
            [key.secret().as_slice()],
        )?;
        Ok(())
    }
}
