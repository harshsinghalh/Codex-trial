// SPDX-License-Identifier: EPL-2.0
//! Range reads, restartable Datalake multipart uploads and a scoped content cache.
use huly_rpc::{Error, Network, Result, SecretToken, path, web};
use serde_json::{Value as V, json};
use sha2::{Digest, Sha256};
use std::{
    io::SeekFrom,
    path::{Path, PathBuf},
    time::SystemTime,
};
use tokio::io::{AsyncReadExt, AsyncSeekExt, AsyncWriteExt};
use url::Url;
const BLOCK: u64 = 10 * 1024 * 1024;
pub struct Lake {
    network: Network,
    base: Url,
    workspace: String,
    token: SecretToken,
}
impl Lake {
    pub fn new(network: Network, base: Url, workspace: String, token: SecretToken) -> Result<Self> {
        Ok(Self {
            network,
            base: web(base)?,
            workspace,
            token,
        })
    }
    fn authorized(&self, r: reqwest::RequestBuilder) -> reqwest::RequestBuilder {
        r.bearer_auth(self.token.expose())
    }
    fn multipart(&self, key: &str) -> Result<Url> {
        path(
            self.base.clone(),
            &["upload", "multipart", &self.workspace, key],
        )
    }
    pub async fn start(&self, key: &str, mime: &str, modified: SystemTime) -> Result<String> {
        let req = self
            .network
            .http
            .post(self.multipart(key)?)
            .header("Content-Type", mime)
            .header("Last-Modified", httpdate::fmt_http_date(modified))
            .header("Content-Length", 0);
        let res = self.network.json(self.authorized(req)).await?;
        res["uploadId"]
            .as_str()
            .filter(|v| !v.is_empty())
            .map(str::to_owned)
            .ok_or(Error::Protocol)
    }
    /// Store the returned part in the encrypted workspace journal before requesting another part.
    pub async fn upload_part(&self, key: &str, upload: &str, n: u32, file: &Path) -> Result<V> {
        if !(1..=10000).contains(&n) {
            return Err(Error::Size);
        }
        let mut part = path(self.multipart(key)?, &["part"])?;
        part.query_pairs_mut()
            .append_pair("uploadId", upload)
            .append_pair("partNumber", &n.to_string());
        let mut source = tokio::fs::File::open(file)
            .await
            .map_err(|_| Error::Rejected)?;
        source
            .seek(SeekFrom::Start(u64::from(n - 1) * BLOCK))
            .await
            .map_err(|_| Error::Rejected)?;
        let mut data = Vec::new();
        source
            .take(BLOCK)
            .read_to_end(&mut data)
            .await
            .map_err(|_| Error::Rejected)?;
        if data.is_empty() {
            return Err(Error::Size);
        }
        let req = self.authorized(self.network.http.put(part).body(data));
        let result = self.network.json(req).await?;
        if result["partNumber"] != n || result["etag"].as_str().is_none_or(str::is_empty) {
            return Err(Error::Protocol);
        }
        Ok(result)
    }
    pub async fn complete(&self, key: &str, upload: &str, parts: &[V]) -> Result<V> {
        validate(parts)?;
        let mut url = path(self.multipart(key)?, &["complete"])?;
        url.query_pairs_mut().append_pair("uploadId", upload);
        self.network
            .json(self.authorized(self.network.http.post(url).json(&json!({"parts":parts}))))
            .await
    }
    pub async fn abort(&self, key: &str, upload: &str) -> Result<()> {
        let mut dest = path(self.multipart(key)?, &["abort"])?;
        dest.query_pairs_mut().append_pair("uploadId", upload);
        let response = self
            .authorized(self.network.http.post(dest))
            .send()
            .await
            .map_err(|_| Error::Network)?;
        if !response.status().is_success() {
            return Err(Error::Rejected);
        }
        Ok(())
    }
    pub async fn download(
        &self,
        key: &str,
        hulylake: bool,
        start: u64,
        destination: &Path,
    ) -> Result<u64> {
        let url = path(
            self.base.clone(),
            &[if hulylake { "api" } else { "blob" }, &self.workspace, key],
        )?;
        let mut req = self.authorized(self.network.http.get(url));
        if start > 0 {
            req = req.header("Range", format!("bytes={start}-"))
        }
        let mut res = req.send().await.map_err(|_| Error::Network)?;
        if start > 0 {
            let range = res
                .headers()
                .get("Content-Range")
                .and_then(|s| s.to_str().ok())
                .ok_or(Error::Protocol)?;
            if res.status() != 206 || !range.starts_with(&format!("bytes {start}-")) {
                return Err(Error::Protocol);
            }
        } else if res.status() != 200 {
            return Err(Error::Rejected);
        }
        let mut file = tokio::fs::OpenOptions::new()
            .write(true)
            .create(true)
            .truncate(start == 0)
            .open(destination)
            .await
            .map_err(|_| Error::Rejected)?;
        if file.metadata().await.map_err(|_| Error::Rejected)?.len() != start {
            return Err(Error::Resync);
        }
        file.seek(SeekFrom::Start(start))
            .await
            .map_err(|_| Error::Rejected)?;
        let mut current = start;
        while let Some(chunk) = res.chunk().await.map_err(|_| Error::Network)? {
            file.write_all(&chunk).await.map_err(|_| Error::Rejected)?;
            current = current.checked_add(chunk.len() as u64).ok_or(Error::Size)?;
        }
        file.sync_data().await.map_err(|_| Error::Rejected)?;
        Ok(current)
    }
}
fn validate(parts: &[V]) -> Result<()> {
    if parts.is_empty()
        || parts.len() > 10000
        || parts
            .iter()
            .enumerate()
            .any(|(i, p)| p["partNumber"] != i + 1 || p["etag"].as_str().is_none_or(str::is_empty))
    {
        return Err(Error::Protocol);
    }
    Ok(())
}
pub struct Cache {
    dir: PathBuf,
    quota: u64,
}
fn valid(hash: &str) -> bool {
    hash.len() == 64 && hash.bytes().all(|b| b.is_ascii_hexdigit())
}
impl Cache {
    pub fn open(dir: &Path, quota: u64) -> std::io::Result<Self> {
        std::fs::create_dir_all(dir)?;
        Ok(Self {
            dir: dir.into(),
            quota,
        })
    }
    pub fn insert(&self, staged: &Path, pin: bool) -> std::io::Result<String> {
        let mut reader = std::fs::File::open(staged)?;
        let mut sha = Sha256::new();
        std::io::copy(&mut reader, &mut sha)?;
        let name = format!("{:x}", sha.finalize());
        let dest = self.dir.join(&name);
        if staged != dest {
            if dest.exists() {
                std::fs::remove_file(staged)?
            } else {
                std::fs::rename(staged, &dest)?
            }
        }
        if pin {
            self.pin(&name, true)?
        }
        self.access(&name)?;
        self.trim()?;
        if !dest.is_file() {
            return Err(std::io::ErrorKind::StorageFull.into());
        }
        Ok(name)
    }
    pub fn pin(&self, hash: &str, enabled: bool) -> std::io::Result<()> {
        if !valid(hash) || (enabled && !self.dir.join(hash).is_file()) {
            return Err(std::io::ErrorKind::InvalidInput.into());
        }
        let flag = self.dir.join(format!("{hash}.pin"));
        if enabled {
            std::fs::write(flag, [])?
        } else if flag.is_file() {
            std::fs::remove_file(flag)?
        }
        Ok(())
    }
    pub fn access(&self, hash: &str) -> std::io::Result<PathBuf> {
        if !valid(hash) {
            return Err(std::io::ErrorKind::InvalidInput.into());
        }
        let file = self.dir.join(hash);
        std::fs::File::open(&file)?.set_modified(SystemTime::now())?;
        Ok(file)
    }
    pub fn trim(&self) -> std::io::Result<()> {
        let mut files = vec![];
        let mut total = 0u64;
        for entry in std::fs::read_dir(&self.dir)? {
            let f = entry?;
            let name = f.file_name().to_string_lossy().into_owned();
            if valid(&name) && f.file_type()?.is_file() {
                let stat = f.metadata()?;
                total += stat.len();
                if !f.path().with_extension("pin").exists() {
                    files.push((stat.modified()?, stat.len(), f.path()))
                }
            }
        }
        files.sort();
        for (_, size, file) in files {
            if total <= self.quota {
                break;
            }
            std::fs::remove_file(file)?;
            total -= size
        }
        Ok(())
    }
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn bounded_and_pinned() {
        let dir = tempfile::tempdir().unwrap();
        let cache = Cache::open(dir.path(), 7).unwrap();
        let staged = dir.path().join("incomplete");
        let add = |s: &str, pin: bool| {
            std::fs::write(&staged, s).unwrap();
            cache.insert(&staged, pin).unwrap()
        };
        let id = add("old", true);
        assert_eq!(id, add("old", false));
        let mid = add("mid", false);
        std::thread::sleep(std::time::Duration::from_millis(4));
        let new = add("new", false);
        assert!(cache.access(&mid).is_err());
        assert!(cache.access(&id).is_ok());
        assert!(cache.access(&new).is_ok());
        assert!(cache.access("../").is_err())
    }
    #[test]
    fn ordered_parts() {
        assert!(validate(&[json!({"partNumber":1,"etag":"a"})]).is_ok());
        assert!(validate(&[json!({"partNumber":2,"etag":"b"})]).is_err());
    }
}
