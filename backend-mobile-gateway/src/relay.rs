// SPDX-License-Identifier: EPL-2.0
use crate::{
    Error, Result, now,
    registry::{Message, Outcome, Registry},
};
use reqwest::{Client, StatusCode, redirect::Policy};
use serde_json::{Value, json};
use std::{path::PathBuf, time::Duration};
use url::Url;
use zeroize::Zeroizing;
pub struct Relays {
    client: Client,
    fcm: Option<(Url, PathBuf)>,
    unified: Option<Url>,
}
fn approved(url: &Url) -> bool {
    let local = matches!(url.host_str(), Some("127.0.0.1" | "[::1]")) && url.scheme() == "http";
    (url.scheme() == "https" || local)
        && url.host().is_some()
        && url.username().is_empty()
        && url.password().is_none()
        && url.fragment().is_none()
        && url.query().is_none()
}
impl Relays {
    pub fn new(fcm: Option<(Url, PathBuf)>, unified: Option<Url>) -> Result<Self> {
        if fcm.as_ref().is_some_and(|(v, _)| !approved(v))
            || unified
                .as_ref()
                .is_some_and(|v| !approved(v) || !v.path().ends_with('/'))
        {
            return Err(Error::Config);
        }
        let client = Client::builder()
            .no_proxy()
            .redirect(Policy::none())
            .connect_timeout(Duration::from_secs(3))
            .timeout(Duration::from_secs(10))
            .build()
            .map_err(|_| Error::Config)?;
        Ok(Self {
            client,
            fcm,
            unified,
        })
    }
    pub fn validate(&self, provider: &str, endpoint: &str) -> Result<()> {
        if endpoint.is_empty()
            || endpoint.len() > 2048
            || !endpoint.bytes().all(|b| b.is_ascii_graphic())
        {
            return Err(Error::Input);
        }
        match provider {
            "fcm"
                if self.fcm.is_some()
                    && endpoint
                        .bytes()
                        .all(|c| c.is_ascii_alphanumeric() || b"_.:-".contains(&c)) =>
            {
                Ok(())
            }
            "unifiedpush" => {
                let base = self.unified.as_ref().ok_or(Error::Forbidden)?;
                let url = Url::parse(endpoint).map_err(|_| Error::Forbidden)?;
                let suffix = url
                    .path()
                    .strip_prefix(base.path())
                    .ok_or(Error::Forbidden)?;
                let safe = suffix.split('/').all(|v| {
                    !v.is_empty()
                        && v.bytes()
                            .all(|b| b.is_ascii_alphanumeric() || b"-_.~:".contains(&b))
                });
                if safe
                    && approved(&url)
                    && url.origin() == base.origin()
                    && url.as_str() == endpoint
                {
                    Ok(())
                } else {
                    Err(Error::Forbidden)
                }
            }
            _ => Err(Error::Input),
        }
    }
    async fn post(&self, item: &Message) -> Result<Outcome> {
        self.validate(&item.provider, &item.endpoint)?;
        let fcm = item.provider == "fcm";
        let request = if fcm {
            let (url, file) = self.fcm.as_ref().ok_or(Error::Config)?;
            let token = Zeroizing::new(
                tokio::fs::read_to_string(file)
                    .await
                    .map_err(|_| Error::Config)?,
            );
            if token.trim().is_empty() {
                return Err(Error::Config);
            }
            let data: Value = serde_json::from_str(&item.wire).map_err(|_| Error::Storage)?;
            let Some(ttl) = item.remaining_at(now()) else {
                return Ok(Outcome::Elapsed);
            };
            self.client
                .post(url.clone())
                .bearer_auth(token.trim())
                .json(&json!({
                    "message": {
                        "token": item.endpoint,
                        "data": data,
                        "android": {"ttl": format!("{ttl}s")}
                    }
                }))
        } else {
            let Some(ttl) = item.remaining_at(now()) else {
                return Ok(Outcome::Elapsed);
            };
            self.client
                .post(&item.endpoint)
                .header("content-type", "application/octet-stream")
                .header("TTL", ttl.to_string())
                .body(item.wire.clone())
        };
        let mut res = request.send().await.map_err(|_| Error::Upstream)?;
        if res.status().is_success() {
            return Ok(Outcome::Accepted);
        }
        if !fcm && res.status() == StatusCode::GONE {
            return Ok(Outcome::Expired);
        }
        if fcm && res.status() == StatusCode::NOT_FOUND {
            let mut bytes = Vec::new();
            while let Some(chunk) = res.chunk().await.map_err(|_| Error::Upstream)? {
                if bytes.len() + chunk.len() > 16384 {
                    return Err(Error::Upstream);
                }
                bytes.extend_from_slice(&chunk);
            }
            if let Ok(data) = serde_json::from_slice::<Value>(&bytes)
                && data["error"]["details"]
                    .as_array()
                    .is_some_and(|d| d.iter().any(|v| v["errorCode"] == "UNREGISTERED"))
            {
                return Ok(Outcome::Expired);
            }
        }
        Ok(Outcome::Retry)
    }
    pub async fn dispatch(&self, db: &Registry) -> Result<bool> {
        let Some(item) = db.due().await? else {
            return Ok(false);
        };
        let outcome = self.post(&item).await.unwrap_or(Outcome::Retry);
        db.finish(item, outcome).await?;
        Ok(true)
    }
    pub async fn run(&self, db: &Registry) -> Result<()> {
        loop {
            if !self.dispatch(db).await? {
                tokio::time::sleep(Duration::from_millis(500)).await;
            }
        }
    }
}
