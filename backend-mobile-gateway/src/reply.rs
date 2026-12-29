// SPDX-License-Identifier: EPL-2.0
use crate::{
    App, Error, Result,
    auth::Identity,
    events::{INBOX, notification_type, valid_id},
};
use axum::{Json, extract::State};
use huly_rpc::{Client, Network, Resolve};
use serde::Deserialize;
use serde_json::{Value as V, json};
use std::{
    sync::Arc,
    time::{Duration, SystemTime, UNIX_EPOCH},
};
use url::Url;
#[derive(Deserialize)]
#[serde(deny_unknown_fields, rename_all = "camelCase")]
pub struct Reply {
    notification_id: String,
    text: String,
}
pub struct Transactor {
    url: Url,
    network: Network,
    slots: Arc<tokio::sync::Semaphore>,
}
const CHAT: &str = "chunter:class:ChatMessage";
const THREAD: &str = "chunter:class:ThreadMessage";
const CHANNEL: &str = "chunter:class:Channel";
const DIRECT: &str = "chunter:class:DirectMessage";
const ISSUE: &str = "tracker:class:Issue";
fn required<'a>(row: &'a V, key: &str) -> Result<&'a str> {
    row[key]
        .as_str()
        .filter(|s| !s.trim().is_empty())
        .ok_or(Error::Forbidden)
}
fn fresh() -> String {
    uuid::Uuid::new_v4().simple().to_string()[..24].to_string()
}
fn create(actor: &str, target: &V, text: &str) -> Result<V> {
    let kind = required(target, "_class")?;
    let id = required(target, "_id")?;
    let (class, collection, space) = match kind {
        CHANNEL | DIRECT => (CHAT, "messages", id),
        CHAT | THREAD => (THREAD, "replies", required(target, "space")?),
        ISSUE => (CHAT, "comments", required(target, "space")?),
        _ => return Err(Error::Forbidden),
    };
    let doc = json!({"type":"doc","content":[{"type":"paragraph","content":[{"type":"text","text":text}]}]});
    let mut fields = json!({"message":doc.to_string(),"attachments":0});
    if class == THREAD {
        fields["objectId"] =
            json!(required(target, "objectId").or_else(|_| required(target, "attachedTo"))?);
        fields["objectClass"] = json!(
            required(target, "objectClass").or_else(|_| required(target, "attachedToClass"))?
        );
    }
    let ms = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map_err(|_| Error::Config)?
        .as_millis() as u64;
    Ok(
        json!({"_id":fresh(),"_class":"core:class:TxCreateDoc","space":"core:space:Tx","objectClass":class,
 "objectId":fresh(),"objectSpace":space,"attributes":fields,"createdBy":actor,"modifiedBy":actor,
 "modifiedOn":ms,"attachedTo":id,"attachedToClass":kind,"collection":collection}),
    )
}
async fn call(client: &Client, method: &str, params: V) -> Result<V> {
    client.call(method, params).await.map_err(|e| match e {
        huly_rpc::Error::Rejected | huly_rpc::Error::Unauthorized => Error::Forbidden,
        _ => Error::Upstream,
    })
}
async fn find(client: &Client, kind: &str, query: V) -> Result<V> {
    let result = call(client, "findAll", json!([kind,query,{"limit":1}])).await?;
    let rows = result
        .as_array()
        .or_else(|| result["value"].as_array())
        .ok_or(Error::Upstream)?;
    rows.first()
        .filter(|row| row["_id"] == query["_id"])
        .cloned()
        .ok_or(Error::Missing)
}
impl Transactor {
    pub fn new(url: Url, network: Network) -> Result<Self> {
        huly_rpc::endpoint(&url).map_err(|_| Error::Config)?;
        if url.scheme() != "wss" || url.query().is_some() {
            return Err(Error::Config);
        }
        Ok(Self {
            url,
            network,
            slots: Arc::new(tokio::sync::Semaphore::new(8)),
        })
    }
    async fn forward(&self, user: Identity, reply: Reply) -> Result<Json<V>> {
        let _permit = self.slots.try_acquire().map_err(|_| Error::Busy)?;
        let dest = self.url.clone();
        let resolve: Resolve = Arc::new(move || {
            let pair = (dest.clone(), user.token.clone());
            Box::pin(async move { Ok(pair) })
        });
        let client = Client::run(self.network.clone(), resolve);
        let account = call(&client, "getAccount", json!([])).await?;
        if account["uuid"] != user.account
            || !matches!(
                account["role"].as_str(),
                Some("USER" | "MAINTAINER" | "OWNER" | "ADMIN" | "GUEST")
            )
        {
            return Err(Error::Forbidden);
        }
        let actor = required(&account, "primarySocialId")?;
        let notice = find(
            &client,
            INBOX,
            json!({"_id":reply.notification_id,"user":user.account}),
        )
        .await?;
        if notice["user"] != user.account
            || !notification_type(required(&notice, "_class")?)
            || notice["archived"] == true
        {
            return Err(Error::Forbidden);
        }
        let class = required(&notice, "objectClass")?;
        if !matches!(class, CHANNEL | DIRECT | ISSUE | CHAT | THREAD) {
            return Err(Error::Forbidden);
        }
        let target = find(&client, class, json!({"_id":required(&notice,"objectId")?})).await?;
        if target["_class"] != class {
            return Err(Error::Forbidden);
        }
        let tx = create(actor, &target, &reply.text)?;
        let receipt = json!({"id":tx["objectId"]});
        let result = call(&client, "tx", json!([tx])).await?;
        let first = result.as_array().and_then(|v| v.first()).unwrap_or(&result);
        if !first.is_object() || !first["error"].is_null() || first["success"] == false {
            return Err(Error::Upstream);
        }
        Ok(Json(receipt))
    }
}
pub async fn send(
    State(app): State<Arc<App>>,
    user: Identity,
    Json(reply): Json<Reply>,
) -> Result<Json<V>> {
    if !valid_id(&reply.notification_id)
        || reply.text.trim().is_empty()
        || reply.text.len() > 4096
        || reply.text.contains('\0')
    {
        return Err(Error::Input);
    }
    let target = app.transactor.as_ref().ok_or(Error::Missing)?;
    tokio::time::timeout(Duration::from_secs(20), target.forward(user, reply))
        .await
        .map_err(|_| Error::Upstream)?
}
