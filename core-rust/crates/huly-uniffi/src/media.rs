// SPDX-License-Identifier: EPL-2.0
//! Resolve immutable file keys against the selected tenant's advertised template.
use super::*;
use huly_rpc::{path, web};
use url::Url;

pub(super) fn media_url(template: &Url, workspace: &str, key: &str) -> Result<Url> {
    let safe = |value: &str| {
        !value.is_empty()
            && value.len() <= 512
            && !matches!(value, "." | "..")
            && value
                .bytes()
                .all(|b| b.is_ascii_alphanumeric() || b"-_.~".contains(&b))
    };
    if !safe(workspace) || !safe(key) {
        return Err(BridgeError::Input);
    }
    let template = web(template.clone())?;
    let source = template.as_str();
    if !source.contains(":blobId") && !source.contains(":filename") {
        return Err(BridgeError::Protocol);
    }
    let path = source
        .replace(":workspace", workspace)
        .replace(":blobId", key)
        .replace(":filename", key);
    let url = Url::parse(&path).map_err(|_| BridgeError::Input)?;
    if url.origin() != template.origin() {
        return Err(BridgeError::Credential);
    }
    Ok(url)
}

#[uniffi::export]
impl Session {
    pub fn image_bytes(&self, key: String) -> Result<Vec<u8>> {
        self.attachment_bytes(key, false)
    }
    pub fn voice_bytes(&self, key: String) -> Result<Vec<u8>> {
        self.attachment_bytes(key, true)
    }
    pub fn upload_voice(&self, key: String, data: Vec<u8>) -> Result<()> {
        if data.is_empty() || data.len() > 10 * 1024 * 1024 || uuid::Uuid::parse_str(&key).is_err()
        {
            return Err(BridgeError::Input);
        }
        let http = &self.backend.network.http;
        let endpoint = self.storage_endpoint()?;
        let request = match endpoint {
            Endpoint::Huly(base) => http
                .put(path(base, &["api", &self.workspace, &key])?)
                .header("Content-Type", "audio/mp4")
                .body(data),
            other => {
                let url = match other {
                    Endpoint::Front(base) => path(base, &[&self.workspace])?,
                    Endpoint::Data(base) => path(base, &["upload", "form-data", &self.workspace])?,
                    _ => return Err(BridgeError::Protocol),
                };
                let boundary = uuid::Uuid::new_v4().simple().to_string();
                let mut body=format!("--{boundary}\r\nContent-Disposition: form-data; name=\"file\"; filename=\"{key}\"\r\nContent-Type: audio/mp4\r\n\r\n").into_bytes();
                body.extend_from_slice(&data);
                body.extend_from_slice(format!("\r\n--{boundary}--\r\n").as_bytes());
                http.post(url)
                    .header(
                        "Content-Type",
                        format!("multipart/form-data; boundary={boundary}"),
                    )
                    .body(body)
            }
        };
        let response = self
            .runtime
            .block_on(
                request
                    .bearer_auth(self.credential()?.expose())
                    .timeout(std::time::Duration::from_secs(60))
                    .send(),
            )
            .map_err(|_| BridgeError::Network)?;
        if !response.status().is_success() {
            return Err(BridgeError::Rejected);
        }
        Ok(())
    }
}

pub(super) enum Endpoint {
    Data(Url),
    Huly(Url),
    Front(Url),
}
impl Endpoint {
    pub(super) fn download(self, workspace: &str, key: &str) -> Result<Url> {
        Ok(match self {
            Self::Data(base) => path(base, &["blob", workspace, key])?,
            Self::Huly(base) => path(base, &["api", workspace, key])?,
            Self::Front(base) => {
                let mut url = path(base, &[workspace, key])?;
                url.query_pairs_mut()
                    .append_pair("file", key)
                    .append_pair("workspace", workspace);
                url
            }
        })
    }
}
impl Session {
    pub(super) fn storage_endpoint(&self) -> Result<Endpoint> {
        let configured = |k: &str| {
            self.backend.config[k]
                .as_str()
                .is_some_and(|s| !s.is_empty())
        };
        Ok(if configured("DATALAKE_URL") {
            Endpoint::Data(web(self.backend.service("DATALAKE_URL")?)?)
        } else if configured("HULYLAKE_URL") {
            Endpoint::Huly(web(self.backend.service("HULYLAKE_URL")?)?)
        } else {
            Endpoint::Front(web(self.backend.service("UPLOAD_URL")?)?)
        })
    }
    fn attachment_bytes(&self, key: String, voice: bool) -> Result<Vec<u8>> {
        let url = match self.storage_endpoint() {
            Ok(endpoint) => endpoint.download(&self.workspace, &key)?,
            Err(_) => media_url(&self.backend.service("FILES_URL")?, &self.workspace, &key)?,
        };
        let token = self.credential()?;
        let request = self
            .backend
            .network
            .http
            .get(url)
            .bearer_auth(token.expose())
            .timeout(std::time::Duration::from_secs(20));
        self.runtime.block_on(async {
            let mut response = request.send().await.map_err(|_| BridgeError::Network)?;
            let kind = response
                .headers()
                .get("content-type")
                .and_then(|v| v.to_str().ok())
                .unwrap_or_default()
                .split(';')
                .next()
                .unwrap_or_default();
            let supported = if voice {
                matches!(
                    kind,
                    "audio/mp4" | "audio/x-m4a" | "audio/mpeg" | "audio/ogg" | "audio/webm"
                )
            } else {
                matches!(
                    kind,
                    "image/jpeg" | "image/png" | "image/webp" | "image/gif" | "image/avif"
                )
            };
            if response.status() != 200 || !supported {
                return Err(BridgeError::Rejected);
            }
            let mut buffer = vec![];
            while let Some(chunk) = response.chunk().await.map_err(|_| BridgeError::Network)? {
                if chunk.len() > huly_rpc::MAX - buffer.len() {
                    return Err(BridgeError::Input);
                }
                buffer.extend_from_slice(&chunk)
            }
            Ok(buffer)
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn storage_client_routes() {
        let base = Url::parse("https://store.invalid/root").unwrap();
        for (route, suffix) in [
            (Endpoint::Data(base.clone()), "/root/blob/ws/song"),
            (Endpoint::Huly(base.clone()), "/root/api/ws/song"),
            (
                Endpoint::Front(base.clone()),
                "/root/ws/song?file=song&workspace=ws",
            ),
        ] {
            assert!(
                route
                    .download("ws", "song")
                    .unwrap()
                    .as_str()
                    .ends_with(suffix)
            )
        }
        assert!(Endpoint::Huly(base).download("ws", "../song").is_err());
    }
    #[test]
    fn front_file_template() {
        let url = Url::parse(
            "https://media.invalid/f/:workspace/:filename?file=:blobId&workspace=:workspace",
        )
        .unwrap();
        assert_eq!(
            media_url(&url, "acme", "logo.png").unwrap().as_str(),
            "https://media.invalid/f/acme/logo.png?file=logo.png&workspace=acme"
        );
        for bad in ["..", "a/b", "?token=a", "%2e", "https://other.invalid"] {
            assert!(media_url(&url, "acme", bad).is_err())
        }
    }
}
