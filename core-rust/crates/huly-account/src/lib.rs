// SPDX-License-Identifier: EPL-2.0
//! Front and account endpoints are selected per login profile.
use huly_rpc::{Error, Network, Result, SecretToken, endpoint, web};
use serde_json::{Value as V, json};
use url::Url;
#[derive(Clone)]
pub struct Server {
    pub front: Url,
    pub config: V,
    pub certificate: Vec<u8>,
    pub network: Network,
}
impl Server {
    pub async fn discover(front: &str, overrides: &V, network: Network) -> Result<Self> {
        let mut front = Url::parse(front.trim()).map_err(|_| Error::Endpoint)?;
        endpoint(&front)?;
        if front.query().is_some() || front.scheme() != "https" {
            return Err(Error::Endpoint);
        }
        if !front.path().ends_with('/') {
            front
                .path_segments_mut()
                .map_err(|_| Error::Endpoint)?
                .push("");
        }
        let (config, certificate) = network
            .json_and_certificate(
                network
                    .http
                    .get(front.join("config.json").map_err(|_| Error::Endpoint)?),
            )
            .await?;
        let mut server = Self::from_config(front, config, overrides, network)?;
        server.certificate = certificate;
        Ok(server)
    }
    pub fn from_config(front: Url, mut config: V, overrides: &V, network: Network) -> Result<Self> {
        endpoint(&front)?;
        let obj = config.as_object_mut().ok_or(Error::Protocol)?;
        for (k, v) in overrides.as_object().ok_or(Error::Protocol)? {
            if !(k.ends_with("_URL") || matches!(k.as_str(), "LOVE_ENDPOINT" | "LIVEKIT_WS"))
                || !v.is_string()
            {
                return Err(Error::Protocol);
            }
            obj.insert(k.clone(), v.clone());
        }
        let server = Self {
            front,
            certificate: vec![],
            config,
            network,
        };
        server.service("ACCOUNTS_URL")?;
        Ok(server)
    }
    pub fn service(&self, key: &str) -> Result<Url> {
        let s = self.config[key]
            .as_str()
            .filter(|s| !s.trim().is_empty())
            .ok_or(Error::Endpoint)?;
        let dest = self.front.join(s).map_err(|_| Error::Endpoint)?;
        endpoint(&dest)?;
        Ok(dest)
    }
    pub async fn account(&self, method: &str, params: V, token: Option<&SecretToken>) -> Result<V> {
        let public = matches!(
            method,
            "login" | "loginOtp" | "validateOtp" | "signUp" | "requestPasswordReset"
        );
        if !public && token.is_none() {
            return Err(Error::Unauthorized);
        }
        let mut request = self
            .network
            .http
            .post(web(self.service("ACCOUNTS_URL")?)?)
            .json(&body(method, params)?);
        if let Some(t) = token.filter(|_| !public) {
            request = request.bearer_auth(t.expose())
        }
        let mut result = self.network.json(request).await?;
        if !result["error"].is_null() {
            return Err(match result["error"]["code"].as_str() {
                Some("platform:status:Unauthorized") => Error::Unauthorized,
                _ => Error::Rejected,
            });
        }
        let mut value = result.get_mut("result").map(V::take).unwrap_or_default();
        if method == "getUserWorkspaces" {
            for data in value.as_array_mut().ok_or(Error::Protocol)? {
                let map = data.as_object_mut().ok_or(Error::Protocol)?;
                if let Some(V::Object(status)) = map.remove("status") {
                    map.extend(status)
                }
            }
        }
        Ok(value)
    }
    pub async fn select(&self, account: &SecretToken, workspace: &str) -> Result<Workspace> {
        let mut response = self
            .account(
                "selectWorkspace",
                json!({"workspaceUrl":workspace}),
                Some(account),
            )
            .await?;
        let endpoint_url =
            Url::parse(required(&response, "endpoint")?).map_err(|_| Error::Endpoint)?;
        endpoint(&endpoint_url)?;
        let workspace = required(&response, "workspace")?.to_string();
        let V::String(secret) = response["token"].take() else {
            return Err(Error::Unauthorized);
        };
        Ok(Workspace {
            id: workspace,
            endpoint: endpoint_url,
            token: SecretToken::new(secret)?,
        })
    }
}
pub struct Workspace {
    pub id: String,
    pub endpoint: Url,
    pub token: SecretToken,
}
fn required<'a>(params: &'a V, key: &str) -> Result<&'a str> {
    params[key]
        .as_str()
        .filter(|s| !s.is_empty())
        .ok_or(Error::Protocol)
}
pub fn body(method: &str, mut params: V) -> Result<V> {
    if !params.is_object() {
        return Err(Error::Protocol);
    }
    let fields: &[&str] = match method {
        "login" => &["email", "password"],
        "signUp" => &["email", "password", "firstName", "lastName"],
        "validateOtp" => &["email", "code"],
        "requestPasswordReset" | "loginOtp" => &["email"],
        "getUserWorkspaces"
        | "getLoginInfoByToken"
        | "getLoginWithWorkspaceInfo"
        | "requestPasswordSetup" => &[],
        "changePassword" => &["oldPassword", "newPassword"],
        "sendInvite" => &["email", "role"],
        "createWorkspace" => &["workspaceName"],
        "selectWorkspace" => {
            params["kind"] = json!("external");
            params["externalRegions"] = json!([]);
            &["workspaceUrl"]
        }
        _ => return Err(Error::Protocol),
    };
    for k in fields {
        required(&params, k)?;
    }
    Ok(json!({"method":method,"params":params}))
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn named_parameters() {
        let frames: Vec<V> = serde_json::from_str(include_str!(
            "../../../../protocol-fixtures/golden/http.json"
        ))
        .unwrap();
        for frame in &frames[0..13] {
            let wire = &frame["data"];
            let name = wire["method"].as_str().unwrap();
            let mut params = wire["params"].clone();
            if name == "selectWorkspace" {
                params = json!({"workspaceUrl":params["workspaceUrl"]})
            }
            assert_eq!(&body(name, params).unwrap(), wire)
        }
        assert!(body("signUp", json!({"first":"x","last":"y"})).is_err());
    }
    #[test]
    fn reverse_proxy() {
        let config = json!({"ACCOUNTS_URL":"account","PULSE_URL":"/pulse"});
        let s = Server::from_config(
            Url::parse("https://test.invalid/prefix/").unwrap(),
            config,
            &json!({"PULSE_URL":"wss://test.invalid/live"}),
            Network::new(None, None).unwrap(),
        )
        .unwrap();
        assert_eq!(s.service("ACCOUNTS_URL").unwrap().path(), "/prefix/account");
        assert_eq!(s.service("PULSE_URL").unwrap().scheme(), "wss");
        assert!(s.service("FILES_URL").is_err())
    }
}
