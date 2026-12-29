// SPDX-License-Identifier: EPL-2.0
//! A Love call never deposits credentials or transient room changes in the offline outbox.
mod door;
mod exchange;
use super::*;
pub use door::*;
use huly_rpc::{Client, SecretToken, State, endpoint, path};
use std::time::{Duration, SystemTime, UNIX_EPOCH};
use tokio::runtime::Runtime;
use url::Url;
use uuid::Uuid;

const ROOM: &str = "love:class:Room";
const OFFICE: &str = "love:class:Office";
const INFO: &str = "love:class:ParticipantInfo";
const PERSON: &str = "contact:class:Person";
const SPACE: &str = "core:space:Workspace";
const RECEPTION: &str = "love:ids:Reception";
const TOKEN_LIMIT: usize = 32768;

fn field<'a>(v: &'a V, key: &str) -> Result<&'a str> {
    v[key]
        .as_str()
        .filter(|s| !s.trim().is_empty())
        .ok_or(BridgeError::Protocol)
}
fn account_actor<'a>(user: &'a V, expected: &str) -> Result<&'a str> {
    if expected.is_empty()
        || user["uuid"] != expected
        || !matches!(
            user["role"].as_str(),
            Some("USER" | "MAINTAINER" | "OWNER" | "ADMIN")
        )
    {
        return Err(BridgeError::Credential);
    }
    field(user, "primarySocialId")
}
fn employee_id<'a>(person: &'a V, account: &str) -> Result<&'a str> {
    if person["_class"] != PERSON
        || person["personUuid"] != account
        || person["contact:mixin:Employee"]["active"] != true
    {
        return Err(BridgeError::Credential);
    }
    field(person, "_id")
}

fn validate_room(room: &V, id: &str, video: bool) -> Result<()> {
    if room["access"] != 0 {
        return Err(BridgeError::Rejected);
    }
    validate_shared(room, id, video)
}
fn validate_shared(room: &V, id: &str, video: bool) -> Result<()> {
    if id.is_empty()
        || id == RECEPTION
        || room["_id"] != id
        || room["_class"] != ROOM
        || room.get("person").is_some()
        || !matches!(room["access"].as_u64(), Some(0 | 1))
        || room["type"] != (if video { 0 } else { 1 })
        || room["archived"] == true
        || room["width"].as_u64().is_none_or(|w| w == 0)
    {
        return Err(BridgeError::Rejected);
    }
    field(room, "name")?;
    Ok(())
}
fn token_body(workspace: &str, room: &V, person: &V) -> Result<V> {
    if workspace.is_empty() || workspace.contains('_') {
        return Err(BridgeError::Input);
    }
    Ok(
        json!({"roomName":format!("{}_{}_{}", workspace,field(room,"name")?,field(room,"_id")?),
        "_id":field(person,"_id")?,"participantName":field(person,"name")?}),
    )
}
fn origins(service: Url, mut socket: Url) -> Result<(Url, String)> {
    endpoint(&socket)?;
    if service.scheme() != "https" || service.query().is_some() || socket.query().is_some() {
        return Err(BridgeError::Input);
    }
    socket.set_scheme("wss").map_err(|_| BridgeError::Input)?;
    Ok((
        path(service, &["getToken"])?,
        socket.as_str().trim_end_matches('/').to_string(),
    ))
}
fn parse_grant(value: &str) -> Result<SecretToken> {
    let parts: Vec<_> = value.split('.').collect();
    if value.len() > TOKEN_LIMIT || parts.len() != 3 || parts.iter().any(|p| p.is_empty()) {
        return Err(BridgeError::Protocol);
    }
    Ok(SecretToken::new(value.to_owned())?)
}
async fn grant(session: &Session, url: Url, body: &V) -> Result<SecretToken> {
    let token = session.credential()?;
    let mut response = session
        .backend
        .network
        .http
        .post(url)
        .bearer_auth(token.expose())
        .json(body)
        .timeout(Duration::from_secs(15))
        .send()
        .await
        .map_err(|_| BridgeError::Network)?;
    match response.status().as_u16() {
        200 => (),
        401 | 403 => return Err(BridgeError::Credential),
        500..=599 => return Err(BridgeError::Network),
        _ => return Err(BridgeError::Rejected),
    }
    let mut bytes = Zeroizing::new(Vec::new());
    while let Some(chunk) = response.chunk().await.map_err(|_| BridgeError::Network)? {
        if bytes.len() + chunk.len() > TOKEN_LIMIT {
            return Err(BridgeError::Protocol);
        }
        bytes.extend_from_slice(&chunk);
    }
    parse_grant(std::str::from_utf8(&bytes).map_err(|_| BridgeError::Protocol)?)
}
async fn query(client: &Client, class: &str, filter: V, limit: u32) -> Result<Vec<V>> {
    let mut result = client
        .call("findAll", json!([class,filter,{"limit":limit}]))
        .await?;
    let list = if result.is_array() {
        result
    } else {
        result["value"].take()
    };
    match list {
        V::Array(rows) if rows.len() <= limit as usize => Ok(rows),
        _ => Err(BridgeError::Protocol),
    }
}
async fn unique(client: &Client, class: &str, filter: V) -> Result<V> {
    let mut matches = query(client, class, filter, 2).await?;
    if matches.len() != 1 {
        return Err(BridgeError::Rejected);
    }
    matches.pop().ok_or(BridgeError::Rejected)
}
fn next_id() -> String {
    Uuid::new_v4().simple().to_string()[..24].to_owned()
}
fn now() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default()
        .as_millis() as u64
}
fn free_place(width: u64, people: &[V]) -> Result<(u64, u64)> {
    if width == 0 {
        return Err(BridgeError::Protocol);
    }
    let mut seats = std::collections::HashSet::new();
    for person in people {
        seats.insert((
            person["x"].as_u64().ok_or(BridgeError::Protocol)?,
            person["y"].as_u64().ok_or(BridgeError::Protocol)?,
        ));
    }
    let i = (0..=people.len() as u64)
        .find(|i| !seats.contains(&(i % width, i / width)))
        .ok_or(BridgeError::Protocol)?;
    Ok((i % width, i / width))
}

struct Entry {
    actor: String,
    account: String,
    person: String,
    room: String,
    name: String,
    video: bool,
    home: String,
    id: String,
    session: String,
}
impl Entry {
    fn selector(&self) -> V {
        json!({"_id":self.id,"person":self.person,"room":self.room,"account":self.account,"sessionId":self.session})
    }
    fn apply_if(&self, updates: V, create: bool, required: V, absent: V) -> V {
        let stamp = now();
        let mut tx = json!({"_id":next_id(),"_class":"core:class:TxUpdateDoc","space":"core:space:Tx",
            "objectSpace":SPACE,"objectClass":INFO,"objectId":self.id,"modifiedBy":self.actor,"modifiedOn":stamp});
        if create {
            tx["_class"] = json!("core:class:TxCreateDoc");
            tx["attributes"] = updates;
            tx["createdBy"] = json!(self.actor);
        } else {
            tx["operations"] = updates;
        }
        json!({"_id":next_id(),"_class":"core:class:TxApplyIf","space":"core:space:Tx","objectSpace":SPACE,
            "scope": self.account, "match":required,"notMatch":absent,"txes":[tx],"notify":true,
            "extraNotify":[],"modifiedBy":self.actor,"modifiedOn":stamp})
    }
    fn arrive(&self, existing: Option<&V>, name: &str, seat: (u64, u64)) -> Result<V> {
        let mut fields = json!({"x":seat.0,"y":seat.1,"room":self.room,"sessionId":self.session,"account":self.account});
        let mut required = vec![
            json!({"_class":ROOM,"query":{"_id":self.room,"name":self.name,"archived":{"$ne":true},"person":{"$exists":false},"access":0,"type":if self.video {0}else{1}}}),
        ];
        let mut absent = vec![];
        if let Some(prev) = existing {
            if prev["_class"] != INFO
                || prev["person"] != self.person
                || prev["_id"] != self.id
                || (!prev["account"].is_null() && prev["account"] != self.account)
                || (prev["room"] != RECEPTION && prev["room"] != self.home)
            {
                return Err(BridgeError::Conflict);
            }
            required.push(json!({"_class":INFO,"query":{"_id":self.id,"person":self.person,"room":prev["room"],"sessionId":prev["sessionId"]}}));
        } else {
            absent.push(json!({"_class":INFO,"query":{"person":self.person}}));
            fields["name"] = json!(name);
            fields["person"] = json!(self.person);
        }
        absent.push(json!({"_class":INFO,"query":{"room":self.room,"x":seat.0,"y":seat.1}}));
        Ok(self.apply_if(
            fields,
            existing.is_none(),
            V::Array(required),
            V::Array(absent),
        ))
    }
    fn depart(&self) -> V {
        self.apply_if(
            json!({"room":self.home,"sessionId":null,"x":0,"y":0}),
            false,
            json!([{"_class":INFO,"query":self.selector()}]),
            json!([]),
        )
    }
}

async fn commit(client: &Client, tx: V) -> Result<()> {
    let result = client.call("tx", json!([tx])).await?;
    if !session::apply_outcome(&result)? {
        return Err(BridgeError::Conflict);
    }
    Ok(())
}

#[derive(uniffi::Object)]
pub struct OfficeCall {
    client: Client,
    runtime: Arc<Runtime>,
    entry: Entry,
    url: String,
    token: Mutex<Option<SecretToken>>,
    ended: std::sync::atomic::AtomicBool,
}
impl OfficeCall {
    fn finish(&self) {
        if self.ended.swap(true, std::sync::atomic::Ordering::AcqRel) {
            return;
        }
        if let Ok(mut t) = self.token.lock() {
            t.take();
        }
        let client = self.client.clone();
        let tx = self.entry.depart();
        self.runtime.spawn(async move {
            let _ = tokio::time::timeout(Duration::from_secs(8), commit(&client, tx)).await;
        });
    }
}
impl Drop for OfficeCall {
    fn drop(&mut self) {
        self.finish();
    }
}

#[uniffi::export]
impl OfficeCall {
    pub fn signaling_url(&self) -> String {
        self.url.clone()
    }
    pub fn take_token(&self) -> Result<String> {
        let token = self
            .token
            .lock()
            .map_err(|_| BridgeError::Resync)?
            .take()
            .ok_or(BridgeError::Credential)?;
        Ok(token.expose().to_string())
    }
    pub fn check_access(&self) -> Result<()> {
        if self.ended.load(std::sync::atomic::Ordering::Acquire)
            || self.client.state() != State::Active
        {
            return Err(BridgeError::Network);
        }
        self.runtime.block_on(async {
            tokio::time::timeout(Duration::from_secs(10), self.revalidate())
                .await
                .map_err(|_| BridgeError::Network)?
        })
    }
    pub fn leave(&self) {
        self.finish();
    }
}

impl OfficeCall {
    async fn revalidate(&self) -> Result<()> {
        let user = self.client.call("getAccount", json!([])).await?;
        if account_actor(&user, &self.entry.account)? != self.entry.actor {
            return Err(BridgeError::Credential);
        }
        let room = unique(&self.client, ROOM, json!({"_id":self.entry.room})).await?;
        validate_shared(&room, &self.entry.room, self.entry.video)?;
        let person = unique(&self.client, PERSON, json!({"_id":self.entry.person})).await?;
        if employee_id(&person, &self.entry.account)? != self.entry.person
            || room["name"] != self.entry.name
        {
            return Err(BridgeError::Credential);
        }
        unique(&self.client, INFO, self.entry.selector()).await?;
        Ok(())
    }
}

#[uniffi::export]
impl Session {
    pub fn office_call(
        &self,
        account: String,
        room_id: String,
        video: bool,
        admission: Option<Arc<OfficeAdmission>>,
    ) -> Result<Arc<OfficeCall>> {
        if self.client.state() != State::Active {
            return Err(BridgeError::Network);
        }
        self.runtime.block_on(async {
            tokio::time::timeout(
                Duration::from_secs(30),
                self.join_office(account, room_id, video, admission),
            )
            .await
            .map_err(|_| BridgeError::Network)?
        })
    }
}
impl Session {
    async fn join_office(
        &self,
        account: String,
        room_id: String,
        video: bool,
        admission: Option<Arc<OfficeAdmission>>,
    ) -> Result<Arc<OfficeCall>> {
        let (api, url) = origins(
            self.backend.service("LOVE_ENDPOINT")?,
            self.backend.service("LIVEKIT_WS")?,
        )?;
        let user = self.client.call("getAccount", json!([])).await?;
        let actor = account_actor(&user, &account)?.to_owned();
        let room = unique(&self.client, ROOM, json!({"_id":room_id})).await?;
        if admission.is_some() {
            validate_shared(&room, &room_id, video)?;
        } else {
            validate_room(&room, &room_id, video)?;
        }
        let person = unique(&self.client, PERSON, json!({"personUuid":account})).await?;
        let employee = employee_id(&person, &account)?;
        let offices = query(&self.client, OFFICE, json!({"person":employee}), 2).await?;
        let home = match offices.as_slice() {
            [] => RECEPTION,
            [own] if own["person"] == employee && own["_class"] == OFFICE => field(own, "_id")?,
            _ => return Err(BridgeError::Conflict),
        };
        let infos = query(&self.client, INFO, json!({"person":employee}), 2).await?;
        if infos.len() > 1 {
            return Err(BridgeError::Conflict);
        }
        let id = match infos.first() {
            Some(info) => field(info, "_id")?.to_owned(),
            None => next_id(),
        };
        let present = query(&self.client, INFO, json!({"room":room_id}), 4097).await?;
        if present.len() > 4096 {
            return Err(BridgeError::Rejected);
        }
        let seat = free_place(
            room["width"].as_u64().ok_or(BridgeError::Protocol)?,
            &present,
        )?;
        let entry = Entry {
            actor,
            account,
            person: employee.to_owned(),
            room: room_id,
            name: field(&room, "name")?.to_owned(),
            home: home.to_owned(),
            video,
            id,
            session: self.client.session_id().to_owned(),
        };
        let mut tx = entry.arrive(infos.first(), field(&person, "name")?, seat)?;
        if let Some(permit) = admission {
            permit.consume(&self.workspace, &entry, &room, &mut tx)?;
        }
        let token = grant(self, api, &token_body(&self.workspace, &room, &person)?).await?;
        let call = Arc::new(OfficeCall {
            client: self.client.clone(),
            runtime: self.runtime.clone(),
            entry,
            url,
            token: Mutex::new(Some(token)),
            ended: std::sync::atomic::AtomicBool::new(false),
        });
        commit(&self.client, tx).await?;
        Ok(call)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    fn fixture() -> V {
        serde_json::from_str(include_str!(
            "../../../../android/feature/love/src/test/resources/love.json"
        ))
        .unwrap()
    }
    pub(super) fn entry() -> Entry {
        Entry {
            actor: "social".into(),
            account: "uuid".into(),
            person: "member".into(),
            room: "room-7".into(),
            name: "Design_शोध".into(),
            video: true,
            home: "office".into(),
            id: "current".into(),
            session: "session".into(),
        }
    }
    pub(super) fn room() -> V {
        json!({"_id":"room-7","_class":ROOM,"type":0,"access":0,"name":"Design_शोध","width":3})
    }
    fn idle() -> V {
        json!({"_id":"current","_class":INFO,"person":"member","room":RECEPTION,"sessionId":null,"account":"uuid"})
    }

    #[test]
    fn matches_reference_wire_request_and_preserves_path_prefix() {
        let (url, ws) = origins(
            "https://tenant.invalid/prefix/love/".parse().unwrap(),
            "wss://calls.invalid/rtc/".parse().unwrap(),
        )
        .unwrap();
        assert_eq!(ws, "wss://calls.invalid/rtc");
        let expected = &fixture()["request"];
        assert_eq!(url.as_str(), expected["url"]);
        let body = token_body(
            "00000000-0000-4000-8000-000000000001",
            &room(),
            &json!({"_id":"member","name":"Lovelace,Ada"}),
        )
        .unwrap();
        assert_eq!(body, expected["body"]);
    }
    #[test]
    fn rejects_insecure_or_ambiguous_origins() {
        let service = "https://front.invalid/love".parse::<Url>().unwrap();
        for invalid in [
            "ws://example.invalid",
            "wss://x@y.invalid",
            "https://example.invalid/#part",
            "https://example.invalid/?access=1",
        ] {
            assert!(origins(service.clone(), invalid.parse().unwrap()).is_err());
            assert!(origins(invalid.parse().unwrap(), service.clone()).is_err());
        }
        assert!(origins("wss://front.invalid".parse().unwrap(), service).is_err());
    }
    #[test]
    fn room_access_fails_closed() {
        for key in ["access", "type", "name", "width", "_id", "_class"] {
            let mut r = room();
            r.as_object_mut().unwrap().remove(key);
            assert!(validate_room(&r, "room-7", true).is_err());
        }
        for (key, val) in [
            ("access", json!(1)),
            ("access", json!(2)),
            ("type", json!(2)),
            ("person", V::Null),
            ("archived", json!(true)),
            ("_class", json!(OFFICE)),
            ("width", json!(0)),
        ] {
            let mut r = room();
            r[key] = val;
            assert!(validate_room(&r, "room-7", true).is_err());
        }
        assert!(validate_room(&room(), "room-7", true).is_ok());
        assert!(validate_room(&room(), "room-7", false).is_err());
        let mut audio = room();
        audio["type"] = json!(1);
        assert!(validate_room(&audio, "room-7", false).is_ok());
    }
    #[test]
    fn verifies_conditional_responses_without_accepting_nested_success() {
        let success = json!({"success":true,"serverTime":1});
        assert!(session::apply_outcome(&success).unwrap());
        assert!(session::apply_outcome(&json!([success,{"object":{}}])).unwrap());
        assert!(!session::apply_outcome(&json!([{"success":false},success])).unwrap());
        for response in [
            json!([]),
            json!([{}, success]),
            json!({"success":"true"}),
            V::Null,
        ] {
            assert!(session::apply_outcome(&response).is_err());
        }
    }
    #[test]
    fn employment_requires_current_and_matching_identity() {
        let mut person = json!({"_id":"p","_class":PERSON,"personUuid":"a","contact:mixin:Employee":{"active":true}});
        assert_eq!(employee_id(&person, "a").unwrap(), "p");
        assert!(employee_id(&person, "b").is_err());
        for value in [V::Null, json!(false), json!("true")] {
            person["contact:mixin:Employee"]["active"] = value;
            assert!(employee_id(&person, "a").is_err());
        }
    }
    #[test]
    fn verifies_active_account_and_role() {
        let mut u = json!({"uuid":"uuid","primarySocialId":"me","role":"USER"});
        assert_eq!(account_actor(&u, "uuid").unwrap(), "me");
        assert!(account_actor(&u, "changed").is_err());
        for role in ["READONLYGUEST", "DocGuest", "GUEST", "UNKNOWN", ""] {
            u["role"] = json!(role);
            assert!(account_actor(&u, "uuid").is_err());
        }
    }
    #[test]
    fn malformed_grant_is_not_forwarded() {
        for invalid in [
            "",
            "non-token",
            "a.b",
            "x..y",
            "1.2.3.4",
            "X.Y.Z\n",
            "<html>",
            "a.%25.z",
        ] {
            assert!(parse_grant(invalid).is_err());
        }
        assert!(parse_grant(&format!("{}.y.z", "x".repeat(TOKEN_LIMIT))).is_err());
        let secret = parse_grant("a.b.c").unwrap();
        assert!(!format!("{secret:?}").contains("a.b.c"));
    }
    #[test]
    fn creates_only_when_absent_and_reuses_own_position() {
        let e = entry();
        let create = e.arrive(None, "Name", (1, 2)).unwrap();
        assert_eq!(create["notMatch"][0]["query"]["person"], "member");
        assert_eq!(create["match"][0]["query"]["access"], 0);
        assert_eq!(create["match"][0]["query"]["name"], "Design_शोध");
        assert_eq!(
            create["notMatch"][1]["query"],
            json!({"room":"room-7","x":1,"y":2})
        );
        assert_eq!(create["txes"][0]["attributes"]["person"], "member");
        let update = e.arrive(Some(&idle()), "Name", (1, 2)).unwrap();
        assert_eq!(update["txes"][0]["_class"], "core:class:TxUpdateDoc");
        assert_eq!(
            update["txes"][0]["operations"],
            json!({"x":1,"y":2,"room":"room-7","sessionId":"session","account":"uuid"})
        );
        assert_eq!(update["match"][1]["query"]["room"], RECEPTION);
        assert_eq!(update["scope"], "uuid");
    }
    #[test]
    fn cannot_steal_call_or_leave_on_behalf_of_a_newer_session() {
        let e = entry();
        for k in ["_id", "person", "account", "room", "_class"] {
            let mut existing = idle();
            existing[k] = json!("foreign");
            assert!(e.arrive(Some(&existing), "Name", (0, 0)).is_err());
        }
        let leave = e.depart();
        assert_eq!(
            leave["match"][0]["query"],
            json!({"_id":"current","room":"room-7","sessionId":"session","person":"member","account":"uuid"})
        );
        assert_eq!(leave["txes"][0]["operations"]["room"], "office");
        assert!(leave["txes"][0]["operations"]["sessionId"].is_null());
    }
    #[test]
    fn first_free_seat_matches_room_scan_and_bounds_malformed_data() {
        assert_eq!(
            free_place(2, &[json!({"x":1,"y":0}), json!({"x":0,"y":0})]).unwrap(),
            (0, 1)
        );
        assert_eq!(free_place(3, &[json!({"x":1,"y":0})]).unwrap(), (0, 0));
        assert!(free_place(0, &[]).is_err());
        assert!(free_place(2, &[json!({"x":1})]).is_err());
    }
}
