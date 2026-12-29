// SPDX-License-Identifier: EPL-2.0
//! Synchronous UniFFI boundary. Kotlin invokes blocking calls on Dispatchers.IO.
//! Database guards never cross network I/O or callbacks into Kotlin.
mod delivery;
mod downloads;
mod editor;
mod love;
mod media;
mod notifications;
pub use love::*;
mod refresh;
mod session;
mod signals;
mod transfer;
pub use editor::*;
use huly_crypto::DatabaseKey;
use huly_storage::{Store, Subscriptions};
use serde_json::{Value as V, json};
pub use session::*;
pub use signals::*;
use std::{
    collections::HashMap,
    sync::{Arc, Mutex, MutexGuard},
};
use zeroize::Zeroizing;
uniffi::setup_scaffolding!();
#[cfg(target_os = "android")]
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_huly_android_core_enginebridge_AndroidTrust_initialize(
    mut env: jni::JNIEnv<'_>,
    _class: jni::objects::JClass<'_>,
    context: jni::objects::JObject<'_>,
) -> jni::sys::jboolean {
    u8::from(rustls_platform_verifier::android::init_with_env(&mut env, context).is_ok())
}
#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum BridgeError {
    #[error("invalid input")]
    Input,
    #[error("storage is unavailable")]
    Storage,
    #[error("workspace access denied")]
    Credential,
    #[error("network unavailable")]
    Network,
    #[error("operation rejected")]
    Rejected,
    #[error("incompatible server response")]
    Protocol,
    #[error("local version changed")]
    Conflict,
    #[error("resync required")]
    Resync,
}
type Result<T> = std::result::Result<T, BridgeError>;
impl From<huly_storage::Error> for BridgeError {
    fn from(e: huly_storage::Error) -> Self {
        match e {
            huly_storage::Error::Conflict => Self::Conflict,
            huly_storage::Error::Invalid
            | huly_storage::Error::Data(_)
            | huly_storage::Error::Json(_) => Self::Input,
            _ => Self::Storage,
        }
    }
}
impl From<huly_rpc::Error> for BridgeError {
    fn from(e: huly_rpc::Error) -> Self {
        use huly_rpc::Error::*;
        match e {
            Unauthorized => Self::Credential,
            Endpoint => Self::Input,
            Timeout | Network => Self::Network,
            Rejected => Self::Rejected,
            Resync => Self::Resync,
            _ => Self::Protocol,
        }
    }
}
fn decode(s: &str) -> Result<V> {
    if s.len() > huly_rpc::MAX {
        return Err(BridgeError::Input);
    }
    serde_json::from_str(s).map_err(|_| BridgeError::Input)
}
#[uniffi::export(callback_interface)]
pub trait Observer: Send + Sync {
    fn changed(&self, id: u64, patches: String);
}
struct Data {
    db: Store,
    schema: huly_core::Schema,
    live: Subscriptions,
    observers: HashMap<u64, Arc<dyn Observer>>,
}
#[derive(uniffi::Object)]
pub struct Engine {
    data: Mutex<Data>,
    sender: Arc<Mutex<()>>,
    account: String,
    workspace: String,
    server: String,
}
impl Engine {
    fn lock(&self) -> Result<MutexGuard<'_, Data>> {
        self.data.lock().map_err(|_| BridgeError::Resync)
    }
    fn publish(&self, kinds: Vec<String>) -> Result<()> {
        let notifications = {
            let mut g = self.lock()?;
            let Data {
                db,
                live,
                observers,
                ..
            } = &mut *g;
            live.update(db, &kinds)?
                .into_iter()
                .filter_map(|(id, delta)| {
                    observers
                        .get(&id)
                        .map(|o| (o.clone(), id, V::Array(delta).to_string()))
                })
                .collect::<Vec<_>>()
        };
        for (cb, id, patch) in notifications {
            cb.changed(id, patch)
        }
        Ok(())
    }
}
#[uniffi::export]
impl Engine {
    #[uniffi::constructor]
    pub fn open(
        path: String,
        server: String,
        account: String,
        workspace: String,
        key: Vec<u8>,
    ) -> Result<Arc<Self>> {
        let key = Zeroizing::new(key);
        if [path.as_str(), &server, &account, &workspace]
            .iter()
            .any(|s| s.is_empty())
        {
            return Err(BridgeError::Input);
        }
        let scope = json!([server, account, workspace]).to_string();
        let secret = DatabaseKey::new(&key, &scope).map_err(|_| BridgeError::Credential)?;
        let mut db = Store::open(std::path::Path::new(&path), &secret)?;
        let mut schema = huly_core::Schema::default();
        if let Some(raw) = db.draft("system:model")? {
            (db.hierarchy, schema) = decode_model(&raw)?;
        }
        Ok(Arc::new(Self {
            sender: delivery::sender(&path)?,
            account,
            data: Mutex::new(Data {
                db,
                schema,
                live: Subscriptions::default(),
                observers: HashMap::new(),
            }),
            workspace,
            server,
        }))
    }
    pub fn draft(&self, id: String) -> Result<Option<String>> {
        Ok(self.lock()?.db.draft(&id)?)
    }
    pub fn save_draft(&self, id: String, value: Option<String>) -> Result<()> {
        Ok(self.lock()?.db.save_draft(&id, value.as_deref())?)
    }
    pub fn apply(&self, tx: String, optimistic: bool) -> Result<Vec<String>> {
        let t = decode(&tx)?;
        let ids = self.lock()?.db.apply(&t, optimistic)?;
        let mut types = vec![];
        for change in std::iter::once(&t).chain(t["txes"].as_array().into_iter().flatten()) {
            if let Some(kind) = change["objectClass"].as_str() {
                types.push(kind.into())
            }
        }
        self.publish(types)?;
        Ok(ids)
    }
    pub fn merge_page(&self, raw: String) -> Result<()> {
        let V::Array(rows) = decode(&raw)? else {
            return Err(BridgeError::Input);
        };
        self.merge_rows(&rows)
    }
    pub fn query(&self, class_ref: String, filter: String, options: String) -> Result<String> {
        Ok(V::Array(
            self.lock()?
                .db
                .query(&class_ref, &decode(&filter)?, &decode(&options)?)?,
        )
        .to_string())
    }
    pub fn search(&self, text: String, limit: u32) -> Result<String> {
        Ok(V::Array(self.lock()?.db.search(&text, limit as usize)?).to_string())
    }
    pub fn follow(
        &self,
        id: u64,
        class_ref: String,
        filter: String,
        options: String,
        observer: Box<dyn Observer>,
    ) -> Result<String> {
        let mut state = self.lock()?;
        let Data {
            db,
            live,
            observers,
            ..
        } = &mut *state;
        let rows = live.listen(db, id, class_ref, decode(&filter)?, decode(&options)?)?;
        observers.insert(id, Arc::from(observer));
        Ok(V::Array(rows).to_string())
    }
    pub fn unfollow(&self, id: u64) -> Result<()> {
        let mut state = self.lock()?;
        state.live.remove(id);
        state.observers.remove(&id);
        Ok(())
    }
    pub fn pending(&self) -> Result<Option<String>> {
        Ok(self.lock()?.db.pending()?.map(|v| v.to_string()))
    }
    pub fn has_pending(&self) -> Result<bool> {
        Ok(self.lock()?.db.delivery()?.is_some())
    }
    pub fn blocked_transaction(&self) -> Result<Option<String>> {
        Ok(self
            .lock()?
            .db
            .delivery()?
            .filter(|head| head.conflicted)
            .map(|head| head.mutation.to_string()))
    }
    pub fn finish(&self, txid: String, accepted: bool) -> Result<()> {
        let kinds = {
            let _guard = self.sender.lock().map_err(|_| BridgeError::Resync)?;
            let mut state = self.lock()?;
            let head = state.db.delivery()?.ok_or(BridgeError::Conflict)?;
            state.db.finish(&txid, accepted)?;
            delivery::kinds(&head.mutation)
        };
        self.publish(kinds)
    }
    pub fn describe(&self, class_ref: String, fields: Vec<String>) -> Result<String> {
        self.lock()?
            .schema
            .describe(&class_ref, &fields)
            .map(|v| v.to_string())
            .map_err(|_| BridgeError::Input)
    }
    pub fn load_model(&self, transactions: String) -> Result<u64> {
        let (hierarchy, schema) = decode_model(&transactions)?;
        let count = schema.class_count();
        let mut db = self.lock()?;
        db.db.save_draft("system:model", Some(&transactions))?;
        db.db.hierarchy = hierarchy;
        db.schema = schema;
        let kinds = db.live.watched_classes();
        drop(db);
        self.publish(kinds)?;
        Ok(count)
    }
}
#[uniffi::export]
pub fn between(prev: Option<String>, next: Option<String>) -> Result<String> {
    huly_core::rank_between(prev.as_deref(), next.as_deref()).map_err(|_| BridgeError::Input)
}

fn decode_model(transactions: &str) -> Result<(huly_core::Hierarchy, huly_core::Schema)> {
    let value = decode(transactions)?;
    huly_core::Schema::replay(value.as_array().ok_or(BridgeError::Input)?)
        .map_err(|_| BridgeError::Protocol)
}
