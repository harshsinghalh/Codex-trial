// SPDX-License-Identifier: EPL-2.0
use super::*;
use yrs::sync::awareness::{AwarenessUpdate, AwarenessUpdateEntry};
impl Document {
    pub fn awareness(
        &self,
        field: &str,
        path: &[u32],
        range: (u32, u32),
        user: V,
        clock: u32,
    ) -> Result<Vec<u8>> {
        let from = self.anchor(field, path, range.0)?;
        let to = self.anchor(field, path, range.1)?;
        let state = json!({"user":user,"cursor":{"anchor":from,"head":to}}).to_string();
        if state.len() > 4096 {
            return Err(Error::Size);
        }
        let entry = AwarenessUpdateEntry {
            clock,
            json: state.into(),
        };
        Ok(AwarenessUpdate {
            clients: std::collections::HashMap::from([(self.doc.client_id(), entry)]),
        }
        .encode_v1())
    }
    pub fn peers(&self, data: &[u8]) -> Result<V> {
        if data.len() > 65536 || data.first().is_none_or(|n| *n >= 128) {
            return Err(Error::Size);
        }
        let update = AwarenessUpdate::decode_v1(data).map_err(|_| Error::Protocol)?;
        let mut peers = vec![];
        let tx = self.doc.transact();
        let locate = |v: &V| -> Option<V> {
            let anchor = serde_json::from_value::<StickyIndex>(v.clone()).ok()?;
            let offset = anchor.get_offset(&tx)?;
            Some(
                json!({"key":serde_json::to_string(&offset.branch.id()).ok()?,"index":offset.index}),
            )
        };
        for (client, entry) in update.clients {
            if client == self.doc.client_id() || entry.json.len() > 4096 {
                continue;
            }
            let Ok(state) = serde_json::from_str::<V>(&entry.json) else {
                continue;
            };
            let label = state["user"]["name"]
                .as_str()
                .unwrap_or_default()
                .chars()
                .take(48)
                .collect::<String>();
            peers.push(json!({"client":client,"clock":entry.clock,"name":label,"anchor":locate(&state["cursor"]["anchor"]),"head":locate(&state["cursor"]["head"])}))
        }
        Ok(V::Array(peers))
    }
}
