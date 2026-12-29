// SPDX-License-Identifier: EPL-2.0
use super::{BridgeError, Engine, Result, Session, V, decode, json};
use huly_crypto::mobile;
use std::sync::Arc;
use url::Url;

#[uniffi::export]
impl Engine {
    pub fn notification_registration(&self) -> Result<String> {
        let key = self
            .lock()?
            .db
            .notification_key(true)?
            .ok_or(BridgeError::Storage)?;
        Ok(mobile::registration(&key).to_string())
    }
    pub fn open_notification(&self, wire: String) -> Result<String> {
        if wire.len() > 8192 {
            return Err(BridgeError::Input);
        }
        let data = decode(&wire)?;
        let key = self
            .lock()?
            .db
            .notification_key(false)?
            .ok_or(BridgeError::Credential)?;
        let clear = mobile::decrypt(&key, &self.workspace, &self.account, &data)
            .map_err(|_| BridgeError::Credential)?;
        let text = std::str::from_utf8(&clear).map_err(|_| BridgeError::Input)?;
        let notice = decode(text)?;
        if !["id", "title", "body", "link"]
            .iter()
            .all(|field| notice[field].is_string())
        {
            return Err(BridgeError::Input);
        }
        Ok(text.to_owned())
    }
    pub fn forget_notifications(&self, device: String) -> Result<()> {
        Ok(self.lock()?.db.forget_notification_key(&device)?)
    }
}
fn gateway(front: &Url, base: Url, parts: &[&str]) -> Result<Url> {
    if base.scheme() != "https" || base.origin() != front.origin() || base.query().is_some() {
        return Err(BridgeError::Credential);
    }
    Ok(huly_rpc::path(base, parts)?)
}
impl Session {
    fn mobile_url(&self, parts: &[&str]) -> Result<Url> {
        gateway(
            &self.backend.front,
            self.backend.service("MOBILE_GATEWAY_URL")?,
            parts,
        )
    }
    fn verify_recipient(&self, engine: &Engine) -> Result<()> {
        if self.workspace != engine.workspace || self.server != engine.server {
            return Err(BridgeError::Credential);
        }
        self.check_delivery_account(engine)
    }
    fn mobile_post(&self, url: Url, body: V) -> Result<V> {
        let network = &self.backend.network;
        let request = network
            .http
            .post(url)
            .bearer_auth(self.credential()?.expose())
            .json(&body);
        Ok(self.runtime.block_on(network.json(request))?)
    }
}
#[uniffi::export]
impl Session {
    pub fn notifications_available(&self) -> bool {
        self.mobile_url(&["v1", "devices", "register"]).is_ok()
    }
    pub fn register_notifications(
        &self,
        engine: Arc<Engine>,
        provider: String,
        endpoint: String,
    ) -> Result<String> {
        if !matches!(provider.as_str(), "fcm" | "unifiedpush")
            || endpoint.is_empty()
            || endpoint.len() > 2048
        {
            return Err(BridgeError::Input);
        }
        let url = self.mobile_url(&["v1", "devices", "register"])?;
        self.verify_recipient(&engine)?;
        let keys = decode(&engine.notification_registration()?)?;
        let result = self.mobile_post(
            url,
            json!({"publicKey":keys["publicKey"],"provider":provider,"endpoint":endpoint}),
        )?;
        if result["id"] != keys["device"] || !result["expiresAt"].is_i64() {
            return Err(BridgeError::Protocol);
        }
        Ok(result.to_string())
    }
    pub fn unregister_notifications(&self, engine: Arc<Engine>) -> Result<()> {
        self.verify_recipient(&engine)?;
        let Some(key) = engine.lock()?.db.notification_key(false)? else {
            return Ok(());
        };
        let device = mobile::device(&key.address());
        let url = self.mobile_url(&["v1", "devices", &device])?;
        let request = self
            .backend
            .network
            .http
            .delete(url)
            .bearer_auth(self.credential()?.expose());
        let res = self
            .runtime
            .block_on(request.send())
            .map_err(|_| BridgeError::Network)?;
        match res.status().as_u16() {
            204 | 404 => engine.forget_notifications(device),
            401 | 403 => Err(BridgeError::Credential),
            _ => Err(BridgeError::Rejected),
        }
    }
    pub fn reply_to_notification(
        &self,
        engine: Arc<Engine>,
        notification_id: String,
        text: String,
    ) -> Result<String> {
        if text.trim().is_empty()
            || text.len() > 4096
            || notification_id.is_empty()
            || notification_id.len() > 128
        {
            return Err(BridgeError::Input);
        }
        let url = self.mobile_url(&["v1", "reply"])?;
        self.verify_recipient(&engine)?;
        let response =
            self.mobile_post(url, json!({"notificationId":notification_id,"text":text}))?;
        response["id"]
            .as_str()
            .filter(|v| !v.is_empty())
            .map(str::to_owned)
            .ok_or(BridgeError::Protocol)
    }
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn gateway_must_share_the_front_origin() {
        let front: Url = "https://tenant.invalid/front/".parse().unwrap();
        for bad in [
            "http://tenant.invalid/",
            "https://other.invalid",
            "https://tenant.invalid:8888",
            "https://token@tenant.invalid/",
            "https://tenant.invalid/mobile?a=b",
            "https://tenant.invalid/mobile#fragment",
        ] {
            assert!(gateway(&front, bad.parse().unwrap(), &["v1", "reply"]).is_err());
        }
        assert_eq!(
            gateway(&front, front.join("mobile/").unwrap(), &["v1", "reply"])
                .unwrap()
                .as_str(),
            "https://tenant.invalid/front/mobile/v1/reply"
        );
    }
}
