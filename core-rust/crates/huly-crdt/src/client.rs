// SPDX-License-Identifier: EPL-2.0
use super::{
    Document,
    wire::{self, Frame},
};
use futures_util::{SinkExt, StreamExt};
use huly_rpc::{Error, Network, Result, SecretToken, Socket, web};
use serde_json::{Value as V, json};
use tokio::time::{Duration, timeout};
use tokio_tungstenite::tungstenite::Message;
use url::Url;
#[derive(Clone)]
pub struct Address {
    pub name: String,
    pub blob: String,
    pub field: String,
}
impl Address {
    pub fn new(workspace: &str, kind: &str, id: &str, field: &str) -> Result<Self> {
        let parts = [workspace, kind, id, field];
        if parts.iter().any(|s| {
            s.is_empty()
                || s.len() > 512
                || s.contains(['|', '/', '?', '#', '%'])
                || s.chars().any(char::is_control)
        }) {
            return Err(Error::Endpoint);
        }
        Ok(Self {
            name: parts.join("|"),
            blob: format!("{id}%{field}"),
            field: field.into(),
        })
    }
    pub fn rpc(&self, url: Url) -> Result<Url> {
        let mut target = web(url)?;
        let encoded = url::form_urlencoded::byte_serialize(self.name.as_bytes())
            .collect::<String>()
            .replace('+', "%20");
        target.set_path(&format!(
            "{}/rpc/{encoded}",
            target.path().trim_end_matches('/')
        ));
        Ok(target)
    }
    pub fn request(&self, operation: &str, value: Option<&str>) -> Result<V> {
        let payload = match operation {
            "getContent" => value.map_or_else(|| json!({}), |source| json!({"source":source})),
            "updateContent" | "createContent" => {
                json!({"content":{(self.field.clone()):value.ok_or(Error::Protocol)?}})
            }
            _ => return Err(Error::Protocol),
        };
        Ok(json!({"method":operation,"payload":payload}))
    }
}
pub struct Collaborator {
    pub network: Network,
    pub endpoint: Url,
    pub token: SecretToken,
}
impl Collaborator {
    pub async fn markup(&self, address: &Address, op: &str, value: Option<&str>) -> Result<V> {
        let req = self
            .network
            .http
            .post(address.rpc(self.endpoint.clone())?)
            .bearer_auth(self.token.expose())
            .json(&address.request(op, value)?);
        let result = self.network.json(req).await?;
        if !result["error"].is_null() {
            return Err(Error::Rejected);
        }
        Ok(result["content"][&address.field].clone())
    }
    pub async fn open(
        &self,
        address: &Address,
        doc: &Document,
        source: Option<&str>,
    ) -> Result<Channel> {
        let mut url = self.endpoint.clone();
        if let Some(id) = source {
            url.query_pairs_mut().append_pair("content", id);
        }
        let mut socket = self.network.socket(url).await?;
        let auth = wire::encode(&address.name, Frame::Auth(self.token.expose().as_bytes()));
        timeout(Duration::from_secs(5), socket.send(Message::binary(auth)))
            .await
            .map_err(|_| Error::Timeout)?
            .map_err(|_| Error::Network)?;
        let mut session = Channel {
            socket,
            name: address.name.clone(),
            writable: false,
        };
        let raw = timeout(Duration::from_secs(5), session.read())
            .await
            .map_err(|_| Error::Timeout)??;
        let Frame::Other(2, payload) = wire::parse(&session.name, &raw)? else {
            return Err(Error::Unauthorized);
        };
        session.writable = wire::auth_response(payload)?;
        session.send(Frame::Step1(&doc.vector())).await?;
        Ok(session)
    }
}
pub struct Channel {
    socket: Socket,
    name: String,
    pub writable: bool,
}
pub enum Event {
    Delta(Vec<u8>),
    Replied,
    Applied(bool),
    Awareness(Vec<u8>),
    Query,
    Stateless,
}
impl Channel {
    async fn send(&mut self, msg: Frame<'_>) -> Result<()> {
        let frame = wire::encode(&self.name, msg);
        timeout(
            Duration::from_secs(5),
            self.socket.send(Message::binary(frame)),
        )
        .await
        .map_err(|_| Error::Timeout)?
        .map_err(|_| Error::Network)
    }
    async fn read(&mut self) -> Result<Vec<u8>> {
        loop {
            match self.socket.next().await {
                Some(Ok(Message::Binary(data))) => return Ok(data.to_vec()),
                Some(Ok(Message::Ping(_) | Message::Pong(_))) => {
                    self.socket.flush().await.map_err(|_| Error::Network)?
                }
                _ => return Err(Error::Network),
            }
        }
    }
    pub async fn update(&mut self, update: &[u8]) -> Result<()> {
        if !self.writable {
            return Err(Error::Rejected);
        }
        self.send(Frame::Update(update)).await
    }
    pub async fn awareness(&mut self, state: &[u8]) -> Result<()> {
        self.send(Frame::Awareness(state)).await
    }
    pub async fn next(&mut self, doc: &Document, wait_ms: u32) -> Result<Option<Event>> {
        let Ok(data) = timeout(
            Duration::from_millis(u64::from(wait_ms.min(5000))),
            self.read(),
        )
        .await
        else {
            return Ok(None);
        };
        let bytes = data?;
        let event = match wire::parse(&self.name, &bytes)? {
            Frame::Step1(v) => {
                if self.writable {
                    self.send(Frame::Step2(&doc.delta(v)?)).await?
                }
                Event::Replied
            }
            Frame::Step2(d) | Frame::Update(d) => {
                doc.apply(d)?;
                Event::Delta(d.to_vec())
            }
            Frame::Awareness(raw) => Event::Awareness(raw.to_vec()),
            Frame::Other(8, value) => Event::Applied(value == [1]),
            Frame::Other(3, _) => Event::Query,
            Frame::Other(5, _) => Event::Stateless,
            Frame::Other(7, _) => return Err(Error::Network),
            _ => return Err(Error::Protocol),
        };
        Ok(Some(event))
    }
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn collateral() {
        let frames: Vec<V> = serde_json::from_str(include_str!(
            "../../../../protocol-fixtures/golden/http.json"
        ))
        .unwrap();
        let target =
            Address::new("workspace", "document:class:Document", "doc", "content").unwrap();
        for (i, (method, arg)) in [
            ("getContent", "source"),
            ("createContent", "value"),
            ("updateContent", "value"),
        ]
        .into_iter()
        .enumerate()
        {
            let expected = &frames[13 + i];
            assert_eq!(
                target
                    .rpc(Url::parse("https://test.invalid").unwrap())
                    .unwrap()
                    .path(),
                expected["path"]
            );
            assert_eq!(target.request(method, Some(arg)).unwrap(), expected["data"])
        }
        assert!(
            Address::new("workspace", "document:class:Document", "foo|bar", "content").is_err()
        );
    }
}
