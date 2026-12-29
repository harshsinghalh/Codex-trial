// SPDX-License-Identifier: EPL-2.0
//! Hulypulse ephemeral key subscriptions with correlated replies and bounded events.
mod room;
use futures_util::{SinkExt, StreamExt};
use huly_rpc::{Error, MAX, Network, Result, SecretToken, Socket};
pub use room::Room;
use serde_json::{Value as V, json};
use std::{
    collections::{BTreeSet, VecDeque},
    time::Duration,
};
use tokio::time::timeout;
use tokio_tungstenite::tungstenite::Message;
use url::Url;
pub struct Pulse {
    socket: Socket,
    counter: u64,
    subscriptions: BTreeSet<String>,
    events: VecDeque<V>,
}
pub fn put(key: &str, data: &V, ttl: u32) -> Result<V> {
    if key.is_empty() || ttl == 0 {
        return Err(Error::Protocol);
    }
    Ok(json!({"type":"put","key":key,"TTL":ttl,"data":data.to_string()}))
}
pub fn command(op: &str, key: &str) -> Result<V> {
    if !matches!(op, "sub" | "unsub" | "get" | "list" | "delete") || key.is_empty() {
        return Err(Error::Protocol);
    }
    Ok(json!({"type":op,"key":key}))
}
impl Pulse {
    pub async fn open(network: &Network, mut endpoint: Url, token: &SecretToken) -> Result<Self> {
        if endpoint.query().is_some() {
            return Err(Error::Endpoint);
        }
        endpoint
            .query_pairs_mut()
            .append_pair("token", token.expose());
        let socket = network.socket(endpoint).await?;
        Ok(Self {
            socket,
            counter: 1,
            subscriptions: BTreeSet::new(),
            events: VecDeque::new(),
        })
    }
    pub async fn resume(&mut self, network: &Network, url: Url, token: &SecretToken) -> Result<()> {
        let mut next = Self::open(network, url, token).await?;
        for key in &self.subscriptions {
            next.request(command("sub", key)?).await?;
        }
        *self = next;
        Ok(())
    }
    async fn read(&mut self) -> Result<V> {
        loop {
            match self.socket.next().await {
                Some(Ok(Message::Text(s))) if s.as_str() == "ping" => {
                    self.socket
                        .send(Message::text("pong"))
                        .await
                        .map_err(|_| Error::Network)?;
                }
                Some(Ok(Message::Text(s))) if s.as_str() == "pong" => {}
                Some(Ok(Message::Text(s))) => {
                    return serde_json::from_str(&s).map_err(|_| Error::Protocol);
                }
                Some(Ok(Message::Binary(b))) => {
                    return serde_json::from_slice(&b).map_err(|_| Error::Protocol);
                }
                Some(Ok(Message::Ping(_) | Message::Pong(_))) => {
                    self.socket.flush().await.map_err(|_| Error::Network)?
                }
                _ => return Err(Error::Network),
            }
        }
    }
    /// Forget replies queued before a new, nonce-less request starts.
    pub fn discard_key(&mut self, key: &str) {
        self.events.retain(|event| event["key"] != key);
    }
    pub async fn event(&mut self) -> Result<V> {
        if let Some(item) = self.events.pop_front() {
            return Ok(item);
        }
        self.read().await
    }
    pub async fn request(&mut self, mut message: V) -> Result<V> {
        if !message.is_object() {
            return Err(Error::Protocol);
        }
        let id = self.counter.to_string();
        self.counter = self.counter.checked_add(1).ok_or(Error::Resync)?;
        message["correlation"] = json!(id);
        let raw = message.to_string();
        if raw.len() > MAX {
            return Err(Error::Size);
        }
        timeout(Duration::from_secs(10), async {
            self.socket
                .send(Message::text(raw))
                .await
                .map_err(|_| Error::Network)?;
            loop {
                let response = self.read().await?;
                if response["correlation"] == id {
                    if !response["error"].is_null() {
                        return Err(Error::Rejected);
                    }
                    if let Some(key) = message["key"].as_str() {
                        match message["type"].as_str() {
                            Some("sub") => {
                                self.subscriptions.insert(key.into());
                            }
                            Some("unsub") => {
                                self.subscriptions.remove(key);
                            }
                            _ => {}
                        }
                    }
                    return Ok(response["result"].clone());
                }
                if self.events.len() >= 128 {
                    return Err(Error::Resync);
                }
                self.events.push_back(response);
            }
        })
        .await
        .map_err(|_| Error::Timeout)?
    }
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn serialized_payload() {
        let msg = put("room", &json!({"typing":true}), 10).unwrap();
        assert_eq!(msg["data"], r#"{"typing":true}"#);
        assert_eq!(msg["TTL"], 10);
        assert!(put("room", &V::Null, 0).is_err());
        assert_eq!(command("sub", "prefix").unwrap()["key"], "prefix")
    }
}
