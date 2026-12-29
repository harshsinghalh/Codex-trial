// SPDX-License-Identifier: EPL-2.0
//! A Pulse message is a coordination hint. A local admission is single-use, binds the
//! current account and session and requires an unchanged live participant at commit.
use super::{exchange::*, *};
use huly_pulse::{Pulse, command};
use std::time::Instant;
use tokio::time::timeout;

#[derive(uniffi::Enum)]
pub enum OfficeAction {
    Knock { room: String },
    Invite { person: String },
    Answer { id: String, accept: bool },
    Cancel { id: String },
}

#[derive(Clone, uniffi::Record)]
pub struct OfficePrompt {
    pub id: String,
    pub room: String,
    pub person: String,
    pub invitation: bool,
}
#[derive(uniffi::Record)]
pub struct OfficeBoard {
    pub employee: String,
    pub incoming: Option<OfficePrompt>,
    pub outgoing: Option<OfficePrompt>,
    pub notice: Option<String>,
    pub admission: Option<Arc<OfficeAdmission>>,
}

#[derive(Clone)]
struct Context {
    workspace: String,
    account: String,
    person: String,
    occupied: Option<String>,
}

impl Context {
    fn prefixes(&self) -> [String; 2] {
        let base = format!("{}/love", self.workspace);
        let me = &self.person;
        match &self.occupied {
            Some(room) => [
                format!("{base}/join/request/{room}/"),
                format!("{base}/invite/response/{me}/"),
            ],
            None => [
                format!("{base}/invite/request/{me}/"),
                format!("{base}/join/response/{me}/"),
            ],
        }
    }

    async fn verify(&self, client: &Client) -> Result<()> {
        account_actor(&client.call("getAccount", json!([])).await?, &self.account)?;
        let employee = unique(client, PERSON, json!({"_id":self.person})).await?;
        if employee_id(&employee, &self.account)? != self.person {
            return Err(BridgeError::Credential);
        }
        if let Some(room) = &self.occupied {
            unique(client,INFO,json!({"person":self.person,"account":self.account,"room":room,"sessionId":client.session_id()})).await?;
        }
        Ok(())
    }
}

#[derive(Clone)]
struct Checked {
    room: V,
    host: V,
    prompt: OfficePrompt,
}
fn same_room(a: &V, b: &V) -> bool {
    ["_id", "_class", "name", "access", "type"]
        .iter()
        .all(|k| a[*k] == b[*k])
}
fn witness(candidate: &V, room: &str, person: &str) -> Result<V> {
    if candidate["room"] != room || candidate["person"] != person || candidate["_class"] != INFO {
        return Err(BridgeError::Rejected);
    }
    Ok(
        json!({"_id":field(candidate,"_id")?,"room":room,"person":person,"sessionId":field(candidate,"sessionId")?}),
    )
}
async fn active_employee(client: &Client, id: &str) -> Result<String> {
    let p = unique(client, PERSON, json!({"_id":id})).await?;
    if employee_id(&p, field(&p, "personUuid")?)? != id {
        return Err(BridgeError::Credential);
    }
    Ok(field(&p, "name")?.to_owned())
}
impl Checked {
    async fn read(client: &Client, ctx: &Context, item: &Exchange, id: String) -> Result<Self> {
        ctx.verify(client).await?;
        let room = unique(client, ROOM, json!({"_id":item.room})).await?;
        validate_shared(&room, &item.room, room["type"] == 0)?;
        if item.to.is_none() && room["access"] != 1 {
            return Err(BridgeError::Rejected);
        }
        let host_id = if ctx.occupied.is_some() {
            Some(ctx.person.as_str())
        } else {
            item.to.as_ref().map(|_| item.from.as_str())
        };
        let host = if let Some(person) = host_id {
            let p = unique(client, INFO, json!({"room":item.room,"person":person})).await?;
            let info = witness(&p, &item.room, person)?;
            if ctx.occupied.is_some() && info["sessionId"] != client.session_id() {
                return Err(BridgeError::Conflict);
            }
            info
        } else {
            // Join replies carry no sender. Require continuity of a member already in this room.
            let participants = query(client, INFO, json!({"room":item.room}), 256).await?;
            let present = participants
                .iter()
                .find_map(|p| {
                    let person = field(p, "person").ok()?;
                    if person == ctx.person || !segment(person) {
                        return None;
                    }
                    witness(p, &item.room, person).ok()
                })
                .ok_or(BridgeError::Rejected)?;
            active_employee(client, field(&present, "person")?).await?;
            present
        };
        let other = if item.from == ctx.person {
            item.to.as_deref()
        } else {
            Some(item.from.as_str())
        };
        let name = match other {
            Some(person) => active_employee(client, person).await?,
            None => String::new(),
        };
        let prompt = OfficePrompt {
            id,
            room: field(&room, "name")?.to_owned(),
            person: name,
            invitation: item.to.is_some(),
        };
        Ok(Self { room, host, prompt })
    }
    async fn recheck(&self, client: &Client, ctx: &Context, item: &Exchange) -> Result<()> {
        ctx.verify(client).await?;
        let room = unique(client, ROOM, json!({"_id":item.room})).await?;
        validate_shared(&room, &item.room, self.room["type"] == 0)?;
        if !same_room(&room, &self.room) {
            return Err(BridgeError::Conflict);
        }
        unique(client, INFO, self.host.clone()).await?;
        let host = field(&self.host, "person")?;
        active_employee(client, host).await?;
        let peer = if item.from == ctx.person {
            item.to.as_deref()
        } else {
            Some(item.from.as_str())
        };
        if let Some(id) = peer
            && id != host
        {
            active_employee(client, id).await?;
        }
        Ok(())
    }
}

#[derive(uniffi::Object)]
pub struct OfficeAdmission {
    workspace: String,
    account: String,
    person: String,
    session: String,
    room: V,
    host: V,
    expires: Instant,
    used: std::sync::atomic::AtomicBool,
}
impl OfficeAdmission {
    fn issue(ctx: &Context, session: &str, check: &Checked) -> Arc<Self> {
        Arc::new(Self {
            workspace: ctx.workspace.clone(),
            account: ctx.account.clone(),
            person: ctx.person.clone(),
            session: session.to_owned(),
            room: check.room.clone(),
            host: check.host.clone(),
            expires: Instant::now() + Duration::from_secs(15),
            used: false.into(),
        })
    }
    pub(super) fn consume(
        &self,
        workspace: &str,
        entry: &Entry,
        room: &V,
        tx: &mut V,
    ) -> Result<()> {
        if self.expires <= Instant::now()
            || self.workspace != workspace
            || self.session != entry.session
            || self.account != entry.account
            || self.person != entry.person
            || room["_id"] != entry.room
            || !same_room(room, &self.room)
            || self.used.swap(true, std::sync::atomic::Ordering::AcqRel)
        {
            return Err(BridgeError::Rejected);
        }
        tx["match"][0]["query"]["access"] = room["access"].clone();
        tx["match"]
            .as_array_mut()
            .ok_or(BridgeError::Protocol)?
            .push(json!({"_class":INFO,"query":self.host}));
        Ok(())
    }
}

#[uniffi::export]
impl OfficeAdmission {
    pub fn room_json(&self) -> String {
        self.room.to_string()
    }
}

struct Outgoing {
    item: Exchange,
    checked: Checked,
    started: Instant,
    sent: Instant,
}
struct Desk {
    pulse: Pulse,
    ctx: Context,
    client: Client,
    incoming: Inbox,
    shown: Option<Checked>,
    outgoing: Option<Outgoing>,
}

async fn current(pulse: &mut Pulse, key: &str) -> Result<Option<V>> {
    let rows = pulse.request(command("list", key)?).await?;
    Ok(rows
        .as_array()
        .ok_or(BridgeError::Protocol)?
        .iter()
        .find(|r| r["key"] == key)
        .and_then(|r| message_body(&r["data"])))
}
impl Desk {
    async fn start(&mut self, item: Exchange) -> Result<()> {
        if self.outgoing.is_some() {
            return Err(BridgeError::Conflict);
        }
        let checked = Checked::read(&self.client, &self.ctx, &item, next_id()).await?;
        // The wire protocol has no nonce. Never replay a previous reply on a fresh attempt.
        if current(&mut self.pulse, &item.response).await?.is_some() {
            return Err(BridgeError::Conflict);
        }
        self.pulse.discard_key(&item.response);
        let started = Instant::now();
        self.pulse.request(item.send()?).await?;
        self.outgoing = Some(Outgoing {
            item,
            checked,
            started,
            sent: started,
        });
        Ok(())
    }
    async fn cancel(&mut self) -> Result<()> {
        if let Some(active) = self.outgoing.take() {
            self.pulse.request(active.item.cancel()?).await?;
        }
        Ok(())
    }
    async fn answer(&mut self, id: String, accept: bool) -> Result<Option<Arc<OfficeAdmission>>> {
        let checked = self
            .shown
            .as_ref()
            .filter(|c| c.prompt.id == id)
            .ok_or(BridgeError::Conflict)?;
        let pending = self
            .incoming
            .first(Instant::now())
            .filter(|p| p.id == id)
            .ok_or(BridgeError::Conflict)?;
        let item = pending.item.clone();
        checked.recheck(&self.client, &self.ctx, &item).await?;
        if current(&mut self.pulse, &item.request).await? != Some(item.payload()) {
            return Err(BridgeError::Conflict);
        }
        let pending = self
            .incoming
            .first(Instant::now())
            .filter(|p| p.id == id)
            .ok_or(BridgeError::Conflict)?;
        self.pulse.request(item.answer(accept)?).await?;
        pending.processed = true;
        if accept && item.to.is_some() {
            let admission = OfficeAdmission::issue(&self.ctx, self.client.session_id(), checked);
            self.cancel().await?;
            Ok(Some(admission))
        } else {
            Ok(None)
        }
    }
    async fn act(&mut self, action: OfficeAction) -> Result<Option<Arc<OfficeAdmission>>> {
        let ctx = &self.ctx;
        match action {
            OfficeAction::Knock { room } if ctx.occupied.is_none() => {
                self.start(Exchange::new(&ctx.workspace, &room, &ctx.person, None)?)
                    .await?
            }
            OfficeAction::Invite { person } => {
                self.start(Exchange::new(
                    &ctx.workspace,
                    ctx.occupied.as_deref().ok_or(BridgeError::Input)?,
                    &ctx.person,
                    Some(&person),
                )?)
                .await?
            }
            OfficeAction::Answer { id, accept } => return self.answer(id, accept).await,
            OfficeAction::Cancel { id }
                if self
                    .outgoing
                    .as_ref()
                    .is_some_and(|o| o.checked.prompt.id == id) =>
            {
                self.cancel().await?
            }
            _ => return Err(BridgeError::Conflict),
        }
        Ok(None)
    }
    async fn receive(&mut self, event: V, board: &mut OfficeBoard) -> Result<()> {
        let ctx = &self.ctx;
        self.incoming.update(
            &ctx.workspace,
            &ctx.person,
            ctx.occupied.as_deref(),
            &event,
            Instant::now(),
        );
        let Some(pending) = self.outgoing.as_ref() else {
            return Ok(());
        };
        let Some(accept) = pending.item.outcome(&event) else {
            return Ok(());
        };
        let key = &pending.item.response;
        if current(&mut self.pulse, key).await? != message_body(&event["value"])
            || pending.sent.elapsed() >= Duration::from_secs(REQUEST.into())
        {
            return Ok(());
        }
        let pending = self.outgoing.take().ok_or(BridgeError::Conflict)?;
        self.pulse.request(pending.item.cancel()?).await?;
        self.pulse
            .request(command("delete", &pending.item.response)?)
            .await?;
        if !accept {
            board.notice = Some("Request declined".into());
        } else if pending.item.to.is_some() {
            board.notice = Some("Invitation accepted".into());
        } else {
            pending
                .checked
                .recheck(&self.client, ctx, &pending.item)
                .await?;
            board.admission = Some(OfficeAdmission::issue(
                ctx,
                self.client.session_id(),
                &pending.checked,
            ));
        }
        Ok(())
    }
    async fn refresh(&mut self, board: &mut OfficeBoard) -> Result<()> {
        if let Some(o) = self.outgoing.as_mut() {
            if o.started.elapsed() >= Duration::from_secs(60)
                || o.sent.elapsed() >= Duration::from_secs(REQUEST.into())
            {
                self.cancel().await?;
                board.notice = Some("Request expired".into());
            } else if o.sent.elapsed() >= Duration::from_secs(3) {
                o.sent = Instant::now();
                self.pulse.request(o.item.send()?).await?;
            }
        }
        let first = self.incoming.first(Instant::now());
        if first.as_ref().map(|p| &p.id) != self.shown.as_ref().map(|p| &p.prompt.id) {
            self.shown = None;
            if let Some(p) = first {
                match Checked::read(&self.client, &self.ctx, &p.item, p.id.clone()).await {
                    Ok(check) => self.shown = Some(check),
                    Err(
                        BridgeError::Rejected
                        | BridgeError::Credential
                        | BridgeError::Conflict
                        | BridgeError::Protocol,
                    ) => p.processed = true,
                    Err(e) => return Err(e),
                }
            }
        }
        board.incoming = self.shown.as_ref().map(|c| c.prompt.clone());
        board.outgoing = self.outgoing.as_ref().map(|p| p.checked.prompt.clone());
        Ok(())
    }
    async fn step(&mut self, action: Option<OfficeAction>) -> Result<OfficeBoard> {
        let mut board = OfficeBoard {
            employee: self.ctx.person.clone(),
            incoming: None,
            outgoing: None,
            notice: None,
            admission: None,
        };
        let result = if let Some(action) = action {
            self.act(action).await.map(|grant| board.admission = grant)
        } else if let Ok(msg) = timeout(Duration::from_millis(250), self.pulse.event()).await {
            self.receive(msg?, &mut board).await
        } else {
            Ok(())
        };
        match result {
            Err(
                BridgeError::Conflict
                | BridgeError::Rejected
                | BridgeError::Input
                | BridgeError::Credential,
            ) => {
                board.notice = Some("Request unavailable. Check room access and try again.".into());
            }
            other => other?,
        }
        self.refresh(&mut board).await?;
        Ok(board)
    }
}

#[derive(uniffi::Object)]
pub struct OfficeLobby {
    runtime: Arc<Runtime>,
    desk: Mutex<Desk>,
}
#[uniffi::export]
impl OfficeLobby {
    pub fn step(&self, action: Option<OfficeAction>) -> Result<OfficeBoard> {
        let mut desk = self.desk.lock().map_err(|_| BridgeError::Resync)?;
        if desk.client.state() != State::Active {
            return Err(BridgeError::Network);
        }
        self.runtime.block_on(async {
            timeout(Duration::from_secs(12), desk.step(action))
                .await
                .map_err(|_| BridgeError::Network)?
        })
    }
    pub fn leave(&self) {
        if let Ok(mut desk) = self.desk.lock() {
            let _ = self
                .runtime
                .block_on(async { timeout(Duration::from_secs(1), desk.cancel()).await });
        }
    }
}
#[uniffi::export]
impl Session {
    pub fn office_lobby(
        &self,
        account: String,
        occupied: Option<String>,
    ) -> Result<Option<Arc<OfficeLobby>>> {
        if ["PULSE_URL", "LOVE_ENDPOINT", "LIVEKIT_WS"]
            .iter()
            .any(|k| self.backend.config[*k].as_str().is_none_or(str::is_empty))
        {
            return Ok(None);
        }
        if !segment(&self.workspace) || occupied.as_deref().is_some_and(|s| !segment(s)) {
            return Err(BridgeError::Input);
        }
        self.runtime.block_on(async {
            timeout(Duration::from_secs(15), async {
                let client = self.client.clone();
                let employee = unique(&client, PERSON, json!({"personUuid":account})).await?;
                let person = employee_id(&employee, &account)?.to_owned();
                if !segment(&person) {
                    return Err(BridgeError::Input);
                }
                let ctx = Context {
                    workspace: self.workspace.clone(),
                    account,
                    person,
                    occupied,
                };
                ctx.verify(&client).await?;
                let mut pulse = Pulse::open(
                    &self.backend.network,
                    self.backend.service("PULSE_URL")?,
                    &self.credential()?,
                )
                .await?;
                let [requests, replies] = ctx.prefixes();
                for prefix in [&requests, &replies] {
                    pulse.request(command("sub", prefix)?).await?;
                }
                let mut incoming = Inbox::default();
                let list = pulse.request(command("list", &requests)?).await?;
                for row in list
                    .as_array()
                    .ok_or(BridgeError::Protocol)?
                    .iter()
                    .take(128)
                {
                    let ttl = row["ttl"]
                        .as_u64()
                        .or_else(|| row["expires_at"].as_u64())
                        .unwrap_or(0);
                    if ttl <= 1 {
                        continue;
                    }
                    let event =
                        json!({"message":"Set","key":row["key"],"value":row["data"],"ttl":ttl});
                    incoming.update(
                        &ctx.workspace,
                        &ctx.person,
                        ctx.occupied.as_deref(),
                        &event,
                        Instant::now(),
                    );
                }
                Ok(Some(Arc::new(OfficeLobby {
                    runtime: self.runtime.clone(),
                    desk: Mutex::new(Desk {
                        client,
                        ctx,
                        pulse,
                        incoming,
                        shown: None,
                        outgoing: None,
                    }),
                })))
            })
            .await
            .map_err(|_| BridgeError::Network)?
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::love::tests::{entry, room};
    fn context() -> Context {
        Context {
            workspace: "tenant".into(),
            person: "member".into(),
            account: "uuid".into(),
            occupied: None,
        }
    }
    fn checked() -> Checked {
        let mut room = room();
        room["access"] = json!(1);
        let host = witness(
            &json!({"_id":"p","_class":INFO,"person":"owner","room":"room-7","sessionId":"online"}),
            "room-7",
            "owner",
        )
        .unwrap();
        Checked {
            room,
            host,
            prompt: OfficePrompt {
                id: "id".into(),
                person: "Ada".into(),
                room: "Blue".into(),
                invitation: true,
            },
        }
    }
    #[test]
    fn dispatch_is_bound_to_activity() {
        let mut ctx = context();
        assert_eq!(
            ctx.prefixes(),
            [
                "tenant/love/invite/request/member/",
                "tenant/love/join/response/member/"
            ]
        );
        ctx.occupied = Some("blue".into());
        assert_eq!(
            ctx.prefixes(),
            [
                "tenant/love/join/request/blue/",
                "tenant/love/invite/response/member/"
            ]
        );
        for bad in [V::Null, json!(""), json!(4)] {
            let info =
                json!({"_id":"p","_class":INFO,"person":"owner","room":"room-7","sessionId":bad});
            assert!(witness(&info, "room-7", "owner").is_err());
        }
    }
    #[test]
    fn admission_is_one_use_and_transaction_requires_unchanged_host() {
        let data = checked();
        let permit = OfficeAdmission::issue(&context(), "session", &data);
        let e = entry();
        let mut tx = e.arrive(None, "Ada", (1, 1)).unwrap();
        assert!(validate_room(&data.room, "room-7", true).is_err());
        validate_shared(&data.room, "room-7", true).unwrap();
        assert!(permit.consume("wrong", &e, &data.room, &mut tx).is_err());
        {
            let mut other = entry();
            other.account = "other".into();
            assert!(
                permit
                    .consume("tenant", &other, &data.room, &mut tx)
                    .is_err()
            );
            other.account = e.account.clone();
            other.person = "other".into();
            assert!(
                permit
                    .consume("tenant", &other, &data.room, &mut tx)
                    .is_err()
            );
            other.person = e.person.clone();
            other.session = "new".into();
            assert!(
                permit
                    .consume("tenant", &other, &data.room, &mut tx)
                    .is_err()
            );
        }
        for key in ["_id", "_class", "name", "access", "type"] {
            let mut changed = data.room.clone();
            changed[key] = V::Null;
            assert!(permit.consume("tenant", &e, &changed, &mut tx).is_err());
        }
        permit.consume("tenant", &e, &data.room, &mut tx).unwrap();
        assert_eq!(tx["match"][0]["query"]["access"], 1);
        assert_eq!(tx["match"][1]["query"], data.host);
        assert!(permit.consume("tenant", &e, &data.room, &mut tx).is_err());
    }
    #[test]
    fn expired_admission_and_non_meeting_rooms_fail_closed() {
        let data = checked();
        let mut permit = OfficeAdmission::issue(&context(), "session", &data);
        Arc::get_mut(&mut permit).unwrap().expires = Instant::now();
        assert!(
            permit
                .consume("tenant", &entry(), &data.room, &mut json!({}))
                .is_err()
        );
        for (key, bad) in [
            ("access", json!(2)),
            ("type", json!(2)),
            ("person", json!("owner")),
            ("_class", json!(OFFICE)),
            ("archived", json!(true)),
        ] {
            let mut r = data.room.clone();
            r[key] = bad;
            assert!(validate_shared(&r, "room-7", true).is_err());
        }
    }
}
