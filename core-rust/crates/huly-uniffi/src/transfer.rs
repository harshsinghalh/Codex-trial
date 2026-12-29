// SPDX-License-Identifier: EPL-2.0
//! A worker checkpoints every Datalake part in the tenant database. Other
//! providers accept one streamed request to the same stable UUID on retry.
use super::{media::Endpoint, *};
use huly_blob::Lake;
use huly_rpc::path;
use std::{
    io::Cursor,
    path::Path,
    time::{Duration, SystemTime},
};
use tokio::io::AsyncReadExt;
use tokio_util::io::ReaderStream;

const PART: u64 = 10 * 1024 * 1024;

fn validate_file(file: &Path, key: &str, mime: &str) -> Result<u64> {
    let valid = |token: &str| {
        !token.is_empty()
            && token
                .bytes()
                .all(|b| b.is_ascii_alphanumeric() || b".!#$&^_+-".contains(&b))
    };
    if !mime
        .split_once('/')
        .is_some_and(|(a, b)| valid(a) && valid(b))
        || mime.len() > 255
        || uuid::Uuid::parse_str(key).is_err()
        || file.file_name().and_then(|v| v.to_str()) != Some(key)
    {
        return Err(BridgeError::Input);
    }
    let meta = file.symlink_metadata().map_err(|_| BridgeError::Storage)?;
    if !meta.is_file() || meta.len() == 0 || meta.len() > PART * 10000 {
        return Err(BridgeError::Input);
    }
    Ok(meta.len())
}

#[uniffi::export]
impl Session {
    pub fn upload_next(
        &self,
        engine: Arc<Engine>,
        file: String,
        key: String,
        mime: String,
    ) -> Result<u64> {
        if self.workspace != engine.workspace || self.server != engine.server {
            return Err(BridgeError::Credential);
        }
        let file = Path::new(&file);
        let size = validate_file(file, &key, &mime)?;
        let endpoint = self.storage_endpoint()?;
        let checkpoint = format!("system:upload:{key}");
        let mut state = engine
            .draft(checkpoint.clone())?
            .map(|s| decode(&s))
            .transpose()?
            .unwrap_or_else(|| json!({"size":size,"mime":mime}));
        if state["size"] != size || state["mime"] != mime {
            return Err(BridgeError::Input);
        }
        if state["done"] == true {
            return Ok(size);
        }
        let sent = match endpoint {
            Endpoint::Data(base) if size > PART => {
                let lake = Lake::new(
                    self.backend.network.clone(),
                    base,
                    self.workspace.clone(),
                    self.credential()?,
                )?;
                self.runtime
                    .block_on(advance(&lake, file, &key, &mut state))?
            }
            other => {
                self.runtime
                    .block_on(self.stream_file(other, file, &key, &mime, size))?;
                size
            }
        };
        state["done"] = json!(sent == size);
        engine.save_draft(checkpoint, Some(state.to_string()))?;
        Ok(sent)
    }
}

async fn advance(lake: &Lake, file: &Path, key: &str, state: &mut V) -> Result<u64> {
    let size = state["size"].as_u64().ok_or(BridgeError::Input)?;
    if state["upload"].is_null() {
        let mime = state["mime"].as_str().ok_or(BridgeError::Input)?;
        let modified = file
            .metadata()
            .and_then(|m| m.modified())
            .unwrap_or_else(|_| SystemTime::now());
        state["upload"] = json!(lake.start(key, mime, modified).await?);
        state["parts"] = json!([]);
        return Ok(0);
    }
    let upload = state["upload"]
        .as_str()
        .ok_or(BridgeError::Input)?
        .to_owned();
    let parts = state["parts"].as_array_mut().ok_or(BridgeError::Input)?;
    if parts.len() as u64 == size.div_ceil(PART) {
        lake.complete(key, &upload, parts).await?;
        return Ok(size);
    }
    let n = u32::try_from(parts.len() + 1).map_err(|_| BridgeError::Input)?;
    parts.push(lake.upload_part(key, &upload, n, file).await?);
    // Reserve the last byte of progress until the completion RPC succeeds.
    Ok((u64::from(n) * PART).min(size - 1))
}

impl Session {
    async fn stream_file(
        &self,
        endpoint: Endpoint,
        file: &Path,
        key: &str,
        mime: &str,
        size: u64,
    ) -> Result<()> {
        let source = tokio::fs::File::open(file)
            .await
            .map_err(|_| BridgeError::Storage)?;
        let http = &self.backend.network.http;
        let request = match endpoint {
            Endpoint::Huly(base) => http
                .put(path(base, &["api", &self.workspace, key])?)
                .header("Content-Type", mime)
                .header("Content-Length", size)
                .body(reqwest::Body::wrap_stream(ReaderStream::new(source))),
            other => {
                let url = match other {
                    Endpoint::Front(base) => path(base, &[&self.workspace])?,
                    Endpoint::Data(base) => path(base, &["upload", "form-data", &self.workspace])?,
                    Endpoint::Huly(_) => return Err(BridgeError::Input),
                };
                let boundary = uuid::Uuid::new_v4().simple().to_string();
                let head = format!(
                    "--{boundary}\r\nContent-Disposition: form-data; name=\"file\"; filename=\"{key}\"\r\nContent-Type: {mime}\r\n\r\n"
                );
                let tail = format!("\r\n--{boundary}--\r\n");
                let total = size + (head.len() + tail.len()) as u64;
                let body = Cursor::new(head.into_bytes())
                    .chain(source)
                    .chain(Cursor::new(tail.into_bytes()));
                http.post(url)
                    .header(
                        "Content-Type",
                        format!("multipart/form-data; boundary={boundary}"),
                    )
                    .header("Content-Length", total)
                    .body(reqwest::Body::wrap_stream(ReaderStream::new(body)))
            }
        };
        let response = request
            .bearer_auth(self.credential()?.expose())
            .timeout(Duration::from_secs(300))
            .send()
            .await
            .map_err(|_| BridgeError::Network)?;
        if response.status().is_server_error() {
            return Err(BridgeError::Network);
        }
        if !response.status().is_success() {
            return Err(BridgeError::Rejected);
        }
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn staged_bytes_are_bound_to_the_key_and_media_type() {
        let dir = tempfile::tempdir().unwrap();
        let name = uuid::Uuid::new_v4().to_string();
        let path = dir.path().join(&name);
        std::fs::write(&path, b"data").unwrap();
        assert_eq!(validate_file(&path, &name, "application/pdf").unwrap(), 4);
        for mime in ["pdf", "audio/mp4\r\nX: bad", "image/", "image/*"] {
            assert!(validate_file(&path, &name, mime).is_err());
        }
        assert!(validate_file(&path, &uuid::Uuid::new_v4().to_string(), "image/png").is_err());
    }
}
