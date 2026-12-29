// SPDX-License-Identifier: EPL-2.0
use crate::{Error, Result};
use serde_json::{Value as V, json};
use url::Url;
use uuid::Uuid;
pub const INBOX: &str = "notification:class:InboxNotification";
pub fn notification_type(kind: &str) -> bool {
    matches!(
        kind,
        INBOX
            | "notification:class:ActivityInboxNotification"
            | "notification:class:CommonInboxNotification"
            | "notification:class:MentionInboxNotification"
            | "notification:class:ReactionInboxNotification"
    )
}
pub struct Event {
    pub workspace: String,
    pub account: String,
    pub id: String,
    pub clear: Vec<u8>,
}
pub fn valid_id(id: &str) -> bool {
    (1..=128).contains(&id.len())
        && !matches!(id, "." | "..")
        && id
            .bytes()
            .all(|c| c.is_ascii_alphanumeric() || b"_.:-~".contains(&c))
}
fn text(fields: &[&V], fallback: &str, budget: usize) -> String {
    let value = fields
        .iter()
        .filter_map(|v| v.as_str())
        .map(str::trim)
        .find(|v| !v.is_empty() && !v.contains(":string:"))
        .unwrap_or(fallback);
    let mut result = String::new();
    for ch in value.chars().filter(|c| !c.is_control()) {
        if result.len() + ch.len_utf8() > budget {
            break;
        }
        result.push(ch);
    }
    result
}
pub fn decode(front: &Url, workspace: &[u8], value: &[u8]) -> Result<Option<Event>> {
    if value.len() > 4 * 1024 * 1024 {
        return Err(Error::Input);
    }
    let tx: V = serde_json::from_slice(value).map_err(|_| Error::Input)?;
    // A nested transaction in a condition is not proof of commitment.
    if tx["_class"] != "core:class:TxCreateDoc"
        || !notification_type(tx["objectClass"].as_str().unwrap_or(""))
    {
        return Ok(None);
    }
    let fields = &tx["attributes"];
    if fields["archived"] == true || fields["isViewed"] == true {
        return Ok(None);
    }
    let workspace = Uuid::try_parse_ascii(workspace).map_err(|_| Error::Input)?;
    let account =
        Uuid::parse_str(fields["user"].as_str().ok_or(Error::Input)?).map_err(|_| Error::Input)?;
    if workspace.is_nil() || account.is_nil() {
        return Err(Error::Input);
    }
    let workspace = workspace.to_string();
    let id = tx["objectId"]
        .as_str()
        .filter(|s| valid_id(s))
        .ok_or(Error::Input)?
        .to_owned();
    let params = &fields["intlParams"];
    let title = text(
        &[
            &params["title"],
            &params["senderName"],
            &fields["title"],
            &fields["header"],
        ],
        "Huly",
        128,
    );
    let body = text(
        &[
            &params["body"],
            &params["message"],
            &fields["body"],
            &fields["message"],
        ],
        "New inbox notification",
        640,
    );
    let mut link = front.clone();
    link.path_segments_mut()
        .map_err(|_| Error::Config)?
        .pop_if_empty()
        .extend(["workbench", &workspace, "inbox", &id]);
    let clear = json!({"id":id,"title":title,"body":body,"link":link.as_str()})
        .to_string()
        .into_bytes();
    if clear.len() > 2400 {
        return Err(Error::Input);
    }
    Ok(Some(Event {
        workspace,
        account: account.to_string(),
        id,
        clear,
    }))
}
