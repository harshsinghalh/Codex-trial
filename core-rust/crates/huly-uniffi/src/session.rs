// SPDX-License-Identifier: EPL-2.0
use super::*;

/// ApplyTxMiddleware returns a scalar for one result and puts the condition
/// first when nested updates also produce results. Never inspect a later success.
pub(super) fn apply_outcome(result: &V) -> Result<bool> {
    let response = match result {
        V::Array(values) => values.first().ok_or(BridgeError::Protocol)?,
        value => value,
    };
    response["success"].as_bool().ok_or(BridgeError::Protocol)
}

use huly_account::Server as Backend;
use huly_rpc::{Client, Network, Resolve, SecretToken};
use std::time::Duration;
use tokio::{
    runtime::{Builder, Runtime},
    sync::broadcast,
};
#[derive(uniffi::Object)]
pub struct Server {
    inner: Backend,
    runtime: Arc<Runtime>,
}
#[derive(uniffi::Object)]
pub struct Session {
    pub(super) cache_account: std::sync::OnceLock<String>,
    pub(super) server: String,
    pub(super) workspace: String,
    pub(super) runtime: Arc<Runtime>,
    pub(super) backend: Backend,
    pub(super) selected: Arc<Mutex<SecretToken>>,
    pub(super) client: Client,
    feed: Mutex<broadcast::Receiver<V>>,
}
fn runtime() -> Result<Arc<Runtime>> {
    Ok(Arc::new(
        Builder::new_multi_thread()
            .worker_threads(2)
            .enable_all()
            .build()
            .map_err(|_| BridgeError::Network)?,
    ))
}
/// Diagnostics only. No network operation or endpoint is returned to the UI.
#[uniffi::export]
pub fn service_retry_seconds(endpoint: String) -> u32 {
    url::Url::parse(&endpoint)
        .ok()
        .map_or(0, |url| huly_rpc::retry_seconds(&url))
}

#[uniffi::export]
impl Server {
    #[uniffi::constructor]
    pub fn discover(
        front: String,
        overrides: String,
        pem: Option<String>,
        pin: Option<String>,
    ) -> Result<Arc<Self>> {
        let runtime = runtime()?;
        let network = Network::new(pem.as_deref(), pin.as_deref())?;
        let inner = runtime.block_on(Backend::discover(&front, &decode(&overrides)?, network))?;
        Ok(Arc::new(Self { inner, runtime }))
    }
    pub fn front_certificate(&self) -> Vec<u8> {
        self.inner.certificate.clone()
    }
    pub fn accounts_url(&self) -> Result<String> {
        Ok(huly_rpc::web(self.inner.service("ACCOUNTS_URL")?)?.to_string())
    }
    pub fn manifest(&self) -> String {
        self.inner.config.to_string()
    }
    pub fn origin(&self) -> String {
        self.inner.front.to_string()
    }
    pub fn call(&self, method: String, params: String, token: Option<String>) -> Result<String> {
        let token = token.map(SecretToken::new).transpose()?;
        let params = Zeroizing::new(params);
        let data = self.runtime.block_on(self.inner.account(
            &method,
            decode(&params)?,
            token.as_ref(),
        ))?;
        Ok(data.to_string())
    }
    pub fn select(&self, account_token: String, slug: String) -> Result<Arc<Session>> {
        let token = SecretToken::new(account_token)?;
        let first = self.runtime.block_on(self.inner.select(&token, &slug))?;
        let workspace = first.id.clone();
        let selected = Arc::new(Mutex::new(first.token.clone()));
        let resolver: Resolve = {
            let first = Arc::new(Mutex::new(Some(first)));
            let source = self.inner.clone();
            let current = selected.clone();
            let id = workspace.clone();
            Arc::new(move || {
                let source = source.clone();
                let first = first.clone();
                let current = current.clone();
                let token = token.clone();
                let slug = slug.clone();
                let id = id.clone();
                Box::pin(async move {
                    let initial = first.lock().map_err(|_| huly_rpc::Error::Resync)?.take();
                    let next = match initial {
                        Some(t) => t,
                        None => source.select(&token, &slug).await?,
                    };
                    if next.id != id {
                        return Err(huly_rpc::Error::Unauthorized);
                    }
                    *current.lock().map_err(|_| huly_rpc::Error::Resync)? = next.token.clone();
                    Ok((next.endpoint, next.token))
                })
            })
        };
        let _guard = self.runtime.enter();
        let client = Client::run(self.inner.network.clone(), resolver);
        let feed = Mutex::new(client.subscribe());
        Ok(Arc::new(Session {
            cache_account: Default::default(),
            server: self.origin(),
            workspace,
            runtime: self.runtime.clone(),
            client,
            feed,
            selected,
            backend: self.inner.clone(),
        }))
    }
}
impl Session {
    pub(super) fn credential(&self) -> Result<SecretToken> {
        self.selected
            .lock()
            .map_err(|_| BridgeError::Resync)
            .map(|g| g.clone())
    }
}
#[uniffi::export]
impl Session {
    pub fn invite(&self, email: String) -> Result<()> {
        let token = self.credential()?;
        self.runtime.block_on(self.backend.account(
            "sendInvite",
            json!({"email":email,"role":"USER"}),
            Some(&token),
        ))?;
        Ok(())
    }
    pub fn workspace_id(&self) -> String {
        self.workspace.clone()
    }
    pub fn state(&self) -> String {
        format!("{:?}", self.client.state())
    }
    pub fn network_changed(&self, interface_id: u64) {
        self.client.changed(interface_id)
    }
    pub fn background(&self, enabled: bool) {
        self.client.background(enabled)
    }
    pub fn read(&self, method: String, params: String) -> Result<String> {
        if !matches!(
            method.as_str(),
            "loadModel"
                | "findAll"
                | "searchFulltext"
                | "getDomainHash"
                | "loadChunk"
                | "closeChunk"
                | "loadDocs"
                | "getAccount"
        ) {
            return Err(BridgeError::Input);
        }
        let data = self
            .runtime
            .block_on(self.client.call(&method, decode(&params)?))?;
        Ok(data.to_string())
    }
    pub fn drain(&self, engine: Arc<Engine>, limit: u32) -> Result<u32> {
        if self.workspace != engine.workspace || self.server != engine.server {
            return Err(BridgeError::Credential);
        }
        if limit == 0 || !engine.has_pending()? {
            return Ok(0);
        }
        self.check_delivery_account(&engine)?;
        let mut finished = 0;
        for _ in 0..limit.min(100) {
            // Release the sender permit before invoking callbacks. Observers can
            // synchronously enter the engine again.
            let Some((kinds, accepted)) = self.deliver_one(&engine)? else {
                break;
            };
            engine.publish(kinds)?;
            if !accepted {
                return Err(BridgeError::Rejected);
            }
            finished += 1;
        }
        Ok(finished)
    }
    pub fn next_event(&self, wait_ms: u32) -> Result<Option<String>> {
        let mut feed = self.feed.lock().map_err(|_| BridgeError::Resync)?;
        match self.runtime.block_on(async {
            tokio::time::timeout(
                Duration::from_millis(u64::from(wait_ms.min(5000))),
                feed.recv(),
            )
            .await
        }) {
            Ok(Ok(v)) => Ok(Some(v.to_string())),
            Err(_) => Ok(None),
            Ok(Err(_)) => Err(BridgeError::Resync),
        }
    }
}

fn issue_number_tx(project: &str, id: &str, actor: &str, time: i64) -> Result<V> {
    if project.is_empty()
        || id.len() != 24
        || !id.bytes().all(|c| c.is_ascii_hexdigit())
        || actor.is_empty()
        || time <= 0
    {
        return Err(BridgeError::Input);
    }
    Ok(json!({
        "_id": id, "_class":"core:class:TxUpdateDoc", "space":"core:space:Tx",
        "objectId":project, "objectClass":"tracker:class:Project", "objectSpace":"core:space:Space",
        "operations":{"$inc":{"sequence":1}}, "retrieve": true, "modifiedOn":time, "modifiedBy":actor
    }))
}

#[uniffi::export]
impl Session {
    /// Only a successful retrieve can assign an identifier. Never replay this increment on reconnect.
    pub fn issue_number(
        &self,
        project: String,
        id: String,
        actor: String,
        time: i64,
    ) -> Result<i64> {
        let tx = issue_number_tx(&project, &id, &actor, time)?;
        let reply = self.runtime.block_on(self.client.call("tx", json!([tx])))?;
        reply["object"]["sequence"]
            .as_i64()
            .filter(|n| *n > 0)
            .ok_or(BridgeError::Protocol)
    }
}

#[cfg(test)]
mod sequence_tests {
    use super::*;
    #[test]
    fn allocation_is_retrieved_from_server() {
        let tx = issue_number_tx("test", "00000000001234567890abcd", "person", 123).unwrap();
        assert_eq!(tx["retrieve"], true);
        assert_eq!(tx["objectClass"], "tracker:class:Project");
        assert_eq!(tx["operations"], json!({"$inc":{"sequence":1}}));
        assert!(issue_number_tx("", "bad", "", 0).is_err());
    }
}

#[cfg(test)]
mod office_tests;
