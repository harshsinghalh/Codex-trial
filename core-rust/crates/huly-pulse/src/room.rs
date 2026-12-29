// SPDX-License-Identifier: EPL-2.0
//! Workspace scoped presence. Only identities, object references and lease durations leave the device.
use super::{Pulse, command, put};
use huly_rpc::{Error, Result};
use serde_json::{Value as V, json};
use std::{
    collections::BTreeMap,
    time::{Duration, Instant},
};

const VIEW: u32 = 5;
const TYPE: u32 = 2;

struct Lease {
    prefix: String,
    kind: &'static str,
    actor: Option<String>,
    object: String,
    ttl: u32,
    active: BTreeMap<String, Instant>,
}

impl Lease {
    fn new(workspace: &str, category: &str, object: &str, actor: Option<String>) -> Result<Self> {
        let valid = |s: &str| {
            !s.is_empty()
                && s.len() <= 512
                && !s.contains(['/', '\\', '\0'])
                && !matches!(s, "." | "..")
        };
        if !valid(workspace) || !valid(object) || actor.as_deref().is_some_and(|s| !valid(s)) {
            return Err(Error::Protocol);
        }
        let (kind, ttl) = match category {
            "typing" => ("socialId", TYPE),
            "presence" => ("personId", VIEW),
            _ => return Err(Error::Protocol),
        };
        Ok(Self {
            prefix: format!("{workspace}/{category}/{object}/"),
            kind,
            actor,
            object: object.into(),
            ttl,
            active: BTreeMap::new(),
        })
    }
    fn update(&mut self, key: &str, raw: Option<&str>, seconds: u64, now: Instant) {
        let Some(id) = key.strip_prefix(&self.prefix) else {
            return;
        };
        if id.is_empty() || id.contains('/') || self.actor.as_deref() == Some(id) {
            return;
        }
        let Some(payload) = raw else {
            self.active.remove(id);
            return;
        };
        let Ok(value) = serde_json::from_str::<V>(payload) else {
            return;
        };
        if value[self.kind] != id
            || value["objectId"] != self.object
            || self.active.len() >= 2048 && !self.active.contains_key(id)
        {
            return;
        }
        self.active.insert(
            id.to_owned(),
            now + Duration::from_secs(seconds.min(self.ttl.into())),
        );
    }
    fn count(&mut self, now: Instant) -> usize {
        self.active.retain(|_, deadline| *deadline > now);
        self.active.len()
    }
    async fn subscribe(&mut self, pulse: &mut Pulse) -> Result<()> {
        pulse.request(command("sub", &self.prefix)?).await?;
        let list = pulse.request(command("list", &self.prefix)?).await?;
        for item in list.as_array().ok_or(Error::Protocol)? {
            let ttl = item["ttl"]
                .as_u64()
                .or_else(|| item["expires_at"].as_u64())
                .unwrap_or(0);
            if ttl > 1
                && let Some(key) = item["key"].as_str()
            {
                self.update(key, item["data"].as_str(), ttl, Instant::now());
            }
        }
        Ok(())
    }
    async fn send(&self, pulse: &mut Pulse, active: bool, class: Option<&str>) -> Result<()> {
        let Some(actor) = &self.actor else {
            return Ok(());
        };
        let key = format!("{}{actor}", self.prefix);
        let request = if active {
            let mut payload = json!({"objectId":self.object,(self.kind):actor});
            if let Some(name) = class {
                payload["objectClass"] = json!(name)
            }
            put(&key, &payload, self.ttl)?
        } else {
            command("delete", &key)?
        };
        pulse.request(request).await?;
        Ok(())
    }
}

pub struct Room {
    pulse: Pulse,
    view: Lease,
    typing: Lease,
    class: String,
    refresh: Instant,
    typing_sent: Option<Instant>,
}

impl Room {
    pub async fn join(
        mut pulse: Pulse,
        workspace: &str,
        object: &str,
        class: &str,
        social: String,
        person: Option<String>,
    ) -> Result<Self> {
        let mut view = Lease::new(workspace, "presence", object, person)?;
        let mut typing = Lease::new(workspace, "typing", object, Some(social))?;
        view.subscribe(&mut pulse).await?;
        typing.subscribe(&mut pulse).await?;
        Ok(Self {
            pulse,
            view,
            typing,
            class: class.to_owned(),
            refresh: Instant::now(),
            typing_sent: None,
        })
    }
    pub async fn step(&mut self, typing: bool) -> Result<(u32, u32)> {
        let now = Instant::now();
        if now >= self.refresh {
            self.view
                .send(&mut self.pulse, true, Some(&self.class))
                .await?;
            self.refresh = now + Duration::from_secs(2);
        }
        if typing
            && self
                .typing_sent
                .is_none_or(|t| t.elapsed() >= Duration::from_secs(1))
        {
            self.typing.send(&mut self.pulse, true, None).await?;
            self.typing_sent = Some(now);
        } else if !typing && self.typing_sent.take().is_some() {
            self.typing.send(&mut self.pulse, false, None).await?;
        }
        if let Ok(event) =
            tokio::time::timeout(Duration::from_millis(250), self.pulse.event()).await
        {
            let event = event?;
            if let Some(key) = event["key"].as_str() {
                let value = match event["message"].as_str() {
                    Some("Set") => Some(event["value"].as_str().ok_or(Error::Protocol)?),
                    Some("Del" | "Expired" | "Unlink") => None,
                    _ => return Err(Error::Protocol),
                };
                for scope in [&mut self.typing, &mut self.view] {
                    scope.update(key, value, scope.ttl.into(), Instant::now());
                }
            }
        }
        let now = Instant::now();
        Ok((self.view.count(now) as u32, self.typing.count(now) as u32))
    }
    pub async fn leave(&mut self) -> Result<()> {
        if self.typing_sent.take().is_some() {
            self.typing.send(&mut self.pulse, false, None).await?
        }
        self.view.send(&mut self.pulse, false, None).await
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn leases_validate_scope_identity_and_expire() {
        let mut lease = Lease::new("w", "typing", "channel", Some("me".into())).unwrap();
        let now = Instant::now();
        let raw = r#"{"socialId":"peer","objectId":"channel"}"#;
        for key in [
            "other/typing/channel/peer",
            "w/typing/different/peer",
            "w/typing/channel/me",
            "w/typing/channel/different",
        ] {
            lease.update(key, Some(raw), 50, now);
        }
        assert_eq!(lease.count(now), 0);
        let key = "w/typing/channel/peer";
        lease.update(key, Some(raw), 50, now);
        assert_eq!(lease.count(now), 1);
        assert_eq!(lease.count(now + Duration::from_secs(2)), 0);
        lease.update(key, Some(raw), 2, now);
        lease.update(key, None, 0, now);
        assert_eq!(lease.count(now), 0);
        assert!(Lease::new("w", "presence", "../room", None).is_err());
    }
}
