// SPDX-License-Identifier: EPL-2.0
//! Ephemeral protocol for shared meeting rooms. Keys and payloads must agree.
use super::*;
use huly_pulse::{command, put};
use std::{collections::VecDeque, time::Instant};

pub(super) const REQUEST: u32 = 5;
const RESPONSE: u32 = 2;
const MAX_PENDING: usize = 32;

pub(super) fn segment(id: &str) -> bool {
    !id.is_empty()
        && id.len() <= 256
        && id
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b"-_:.".contains(&b))
        && !matches!(id, "." | "..")
}

pub(super) fn message_body(value: &V) -> Option<V> {
    let text = value.as_str().filter(|s| s.len() <= 2048)?;
    serde_json::from_str(text).ok()
}

#[derive(Clone, Debug, PartialEq)]
pub(super) struct Exchange {
    pub room: String,
    pub from: String,
    pub to: Option<String>,
    pub request: String,
    pub response: String,
}

impl Exchange {
    pub fn new(workspace: &str, room: &str, from: &str, to: Option<&str>) -> Result<Self> {
        if ![workspace, room, from].into_iter().all(segment)
            || to.is_some_and(|id| !segment(id) || from == id)
        {
            return Err(BridgeError::Input);
        }
        let root = format!("{workspace}/love");
        let (request, response) = match to {
            Some(person) => (
                format!("{root}/invite/request/{person}/{from}/{room}"),
                format!("{root}/invite/response/{from}/{person}/{room}"),
            ),
            None => (
                format!("{root}/join/request/{room}/{from}"),
                format!("{root}/join/response/{from}/{room}"),
            ),
        };
        Ok(Self {
            room: room.into(),
            from: from.into(),
            to: to.map(str::to_owned),
            request,
            response,
        })
    }
    pub fn payload(&self) -> V {
        json!({"from":self.from,"meetingId":self.room})
    }
    pub fn send(&self) -> Result<V> {
        Ok(put(&self.request, &self.payload(), REQUEST)?)
    }
    pub fn cancel(&self) -> Result<V> {
        Ok(command("delete", &self.request)?)
    }
    fn reply(&self, accept: bool) -> V {
        let mut value = json!({"meetingId":self.room,"accept":accept});
        if let Some(person) = &self.to {
            value["from"] = json!(person);
        }
        value
    }
    pub fn answer(&self, accept: bool) -> Result<V> {
        Ok(put(&self.response, &self.reply(accept), RESPONSE)?)
    }
    pub fn outcome(&self, event: &V) -> Option<bool> {
        if event["message"] != "Set" || event["key"] != self.response {
            return None;
        }
        let body = message_body(&event["value"])?;
        let accept = body["accept"].as_bool()?;
        (body == self.reply(accept)).then_some(accept)
    }
}

pub(super) struct Pending {
    pub id: String,
    pub item: Exchange,
    expires: Instant,
    pub processed: bool,
}

#[derive(Default)]
pub(super) struct Inbox(VecDeque<Pending>);
impl Inbox {
    pub fn first(&mut self, now: Instant) -> Option<&mut Pending> {
        self.0.retain(|p| p.expires > now);
        self.0.iter_mut().find(|p| !p.processed)
    }
    pub fn update(
        &mut self,
        workspace: &str,
        person: &str,
        occupied: Option<&str>,
        event: &V,
        now: Instant,
    ) {
        let Some(key) = event["key"].as_str() else {
            return;
        };
        self.0.retain(|p| p.expires > now);
        match event["message"].as_str() {
            Some("Del" | "Expired" | "Unlink") => {
                self.0.retain(|p| p.item.request != key);
                return;
            }
            Some("Set") => (),
            _ => return,
        }
        let Some(body) = message_body(&event["value"]) else {
            return;
        };
        let (Ok(room), Ok(from)) = (field(&body, "meetingId"), field(&body, "from")) else {
            return;
        };
        if from == person || occupied.is_some_and(|r| r != room) {
            return;
        }
        let Ok(item) = Exchange::new(workspace, room, from, occupied.is_none().then_some(person))
        else {
            return;
        };
        if key != item.request || body != item.payload() {
            return;
        }
        let ttl = event["ttl"]
            .as_u64()
            .unwrap_or(REQUEST.into())
            .min(REQUEST.into());
        let expires = now + Duration::from_secs(ttl);
        if let Some(current) = self.0.iter_mut().find(|p| p.item == item) {
            current.expires = expires;
        } else if self.0.len() < MAX_PENDING {
            self.0.push_back(Pending {
                id: next_id(),
                item,
                expires,
                processed: false,
            });
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    fn event(msg: &V) -> V {
        json!({"key":msg["key"],"value":msg["data"],"message":"Set"})
    }
    fn sample(invite: bool) -> Exchange {
        Exchange::new(
            "00000000-0000-4000-8000-000000000001",
            "room-7",
            "member",
            invite.then_some("other"),
        )
        .unwrap()
    }
    #[test]
    fn matches_both_web_clients() {
        let fixture: V = serde_json::from_str(include_str!(
            "../../../../../android/feature/love/src/test/resources/love.json"
        ))
        .unwrap();
        for (invite, name) in [(true, "invitation"), (false, "knock")] {
            let e = sample(invite);
            let trace = &fixture[name];
            for (index, msg) in [e.send().unwrap(), e.answer(!invite).unwrap()]
                .into_iter()
                .enumerate()
            {
                assert_eq!(msg["key"], trace[index]["key"]);
                assert_eq!(msg["TTL"], trace[index]["ttl"]);
                assert_eq!(message_body(&msg["data"]).unwrap(), trace[index]["data"]);
            }
            assert_eq!(e.cancel().unwrap()["key"], trace[2]["delete"]);
            for accept in [true, false] {
                assert_eq!(e.outcome(&event(&e.answer(accept).unwrap())), Some(accept));
            }
        }
    }
    #[test]
    fn answers_cannot_cross_person_room_or_tenant() {
        let e = sample(true);
        for invalid in ["", "a/b", "..", "a\\b", "a\n", "%2f", "member"] {
            assert!(Exchange::new("w", "r", "member", Some(invalid)).is_err());
        }
        let mut msg = event(&e.answer(true).unwrap());
        assert_eq!(sample(false).outcome(&msg), None);
        for body in [
            json!({"from":"other","meetingId":"room-7","accept":1}),
            json!({"from":"another","meetingId":"room-7","accept":true}),
            json!({"from":"other","meetingId":"room-8","accept":true}),
        ] {
            msg["value"] = json!(body.to_string());
            assert_eq!(e.outcome(&msg), None);
        }
        msg = event(&e.answer(true).unwrap());
        msg["key"] = json!(format!("wrong/{}", e.response));
        assert_eq!(e.outcome(&msg), None);
    }
    #[test]
    fn refresh_does_not_reopen_answered_prompts_and_expiry_invalidates_ids() {
        let now = Instant::now();
        let mut q = Inbox::default();
        let item = sample(false);
        let msg = event(&item.send().unwrap());
        let ws = "00000000-0000-4000-8000-000000000001";
        for (me, room) in [
            ("member", Some("room-7")),
            ("other", Some("room-8")),
            ("other", None),
        ] {
            q.update(ws, me, room, &msg, now);
            assert!(q.first(now).is_none());
        }
        let receive = |q: &mut Inbox, event: &V, s| {
            q.update(
                ws,
                "other",
                Some("room-7"),
                event,
                now + Duration::from_secs(s),
            )
        };
        receive(&mut q, &msg, 0);
        let id = q.first(now).unwrap().id.clone();
        receive(&mut q, &msg, 3);
        let first = q.first(now + Duration::from_secs(6)).unwrap();
        assert_eq!(first.id, id);
        first.processed = true;
        receive(&mut q, &msg, 6);
        assert!(q.first(now + Duration::from_secs(7)).is_none());
        receive(&mut q, &msg, 11);
        assert_ne!(q.first(now + Duration::from_secs(11)).unwrap().id, id);
        receive(&mut q, &json!({"key":item.request,"message":"Del"}), 12);
        assert!(q.first(now + Duration::from_secs(12)).is_none());
    }
}
