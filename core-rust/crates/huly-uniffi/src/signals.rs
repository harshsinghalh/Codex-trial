// SPDX-License-Identifier: EPL-2.0
use super::*;
use huly_pulse::{Pulse, Room};
use std::time::Duration;
use tokio::runtime::Runtime;

#[derive(uniffi::Object)]
pub struct LivePresence {
    runtime: Arc<Runtime>,
    session: Mutex<Room>,
}
#[derive(uniffi::Record)]
pub struct RoomCounts {
    pub viewing: u32,
    pub typing: u32,
}
#[uniffi::export]
impl Session {
    pub fn presence(
        &self,
        object: String,
        class_ref: String,
        social: String,
        person: Option<String>,
    ) -> Result<Option<Arc<LivePresence>>> {
        if self.backend.config["PULSE_URL"]
            .as_str()
            .is_none_or(str::is_empty)
        {
            return Ok(None);
        }
        let endpoint = self.backend.service("PULSE_URL")?;
        let token = self.credential()?;
        let room = self.runtime.block_on(async {
            let pulse = Pulse::open(&self.backend.network, endpoint, &token).await?;
            Room::join(pulse, &self.workspace, &object, &class_ref, social, person).await
        })?;
        Ok(Some(Arc::new(LivePresence {
            runtime: self.runtime.clone(),
            session: Mutex::new(room),
        })))
    }
}
#[uniffi::export]
impl LivePresence {
    pub fn step(&self, typing: bool) -> Result<RoomCounts> {
        let mut room = self.session.lock().map_err(|_| BridgeError::Resync)?;
        let (viewing, typing) = self.runtime.block_on(room.step(typing))?;
        Ok(RoomCounts { viewing, typing })
    }
    pub fn leave(&self) {
        if let Ok(mut room) = self.session.lock() {
            let _ = self.runtime.block_on(async {
                tokio::time::timeout(Duration::from_millis(500), room.leave()).await
            });
        }
    }
}
