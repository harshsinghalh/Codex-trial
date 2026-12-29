// SPDX-License-Identifier: EPL-2.0
//! Versioned device envelope. All application identifiers live inside the sealed payload.
use super::{Error, InboxKey, seal};
use base64::{Engine, engine::general_purpose::URL_SAFE_NO_PAD as B64};
use serde_json::{Value, json};
use sha2::{Digest, Sha256};
use zeroize::Zeroizing;
pub fn device(address: &[u8; 32]) -> String {
    Sha256::digest(address)[..16]
        .iter()
        .map(|b| format!("{b:02x}"))
        .collect()
}
pub fn registration(key: &InboxKey) -> Value {
    let point = key.address();
    json!({"device":device(&point),"publicKey":B64.encode(point)})
}
pub fn address(raw: &str) -> Result<[u8; 32], Error> {
    if raw.len() != 43 {
        return Err(Error);
    }
    let point = B64
        .decode(raw)
        .map_err(|_| Error)?
        .try_into()
        .map_err(|_| Error)?;
    seal(point, b"huly.mobile.registration.v1", b"")?;
    Ok(point)
}
fn context(workspace: &str, account: &str, id: &str) -> Result<Vec<u8>, Error> {
    if workspace.is_empty() || account.is_empty() {
        return Err(Error);
    }
    Ok(json!(["huly.mobile.v1", workspace, account, id])
        .to_string()
        .into_bytes())
}
pub fn encrypt(
    recipient: [u8; 32],
    workspace: &str,
    account: &str,
    clear: &[u8],
) -> Result<Value, Error> {
    let id = device(&recipient);
    let frame = seal(recipient, &context(workspace, account, &id)?, clear)?;
    Ok(json!({"v":"1","device":id,"frame":B64.encode(frame)}))
}
pub fn decrypt(
    key: &InboxKey,
    workspace: &str,
    account: &str,
    wire: &Value,
) -> Result<Zeroizing<Vec<u8>>, Error> {
    let id = device(&key.address());
    if wire["v"] != "1" || wire["device"] != id {
        return Err(Error);
    }
    let frame = wire["frame"]
        .as_str()
        .filter(|s| s.len() <= 8192)
        .ok_or(Error)?;
    key.open(
        &B64.decode(frame).map_err(|_| Error)?,
        &context(workspace, account, &id)?,
    )
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn relay_contains_only_opaque_fields() {
        let key = InboxKey::generate();
        let point = address(registration(&key)["publicKey"].as_str().unwrap()).unwrap();
        let wire = encrypt(point, "tenant-one", "account-one", b"private message").unwrap();
        for s in ["tenant-one", "account-one", "private message"] {
            assert!(!wire.to_string().contains(s));
        }
        assert_eq!(
            &**decrypt(&key, "tenant-one", "account-one", &wire).unwrap(),
            b"private message"
        );
        assert!(decrypt(&key, "tenant-two", "account-one", &wire).is_err());
        assert!(decrypt(&key, "tenant-one", "account-two", &wire).is_err());
        assert!(decrypt(&InboxKey::generate(), "tenant-one", "account-one", &wire).is_err());
        assert!(address(&B64.encode([0u8; 32])).is_err());
    }
}
