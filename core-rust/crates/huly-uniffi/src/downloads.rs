// SPDX-License-Identifier: EPL-2.0
//! One range per worker checkpoint. A full-body response restarts from zero.
//! Never append an unchecked HTTP response to an existing file.
use super::{media::media_url, *};
use std::path::Path;
use tokio::io::AsyncWriteExt;

const WINDOW: u64 = 4 * 1024 * 1024;

fn range_length(header: &str, start: u64, end: u64, total: u64) -> Result<u64> {
    let (range, size) = header
        .strip_prefix("bytes ")
        .and_then(|value| value.split_once('/'))
        .ok_or(BridgeError::Protocol)?;
    let (left, right) = range.split_once('-').ok_or(BridgeError::Protocol)?;
    let number = |s: &str| s.parse::<u64>().map_err(|_| BridgeError::Protocol);
    let last = number(right)?;
    if number(left)? != start
        || number(size)? != total
        || last < start
        || last > end
        || last >= total
    {
        return Err(BridgeError::Protocol);
    }
    Ok(last - start + 1)
}

#[uniffi::export]
impl Session {
    pub fn download_next(
        &self,
        engine: Arc<Engine>,
        key: String,
        partial: String,
        size: u64,
    ) -> Result<u64> {
        if self.workspace != engine.workspace || self.server != engine.server {
            return Err(BridgeError::Credential);
        }
        let path = Path::new(&partial);
        let safe = key
            .bytes()
            .all(|c| c.is_ascii_alphanumeric() || b"-_.~".contains(&c));
        if !safe
            || key.is_empty()
            || key.len() > 512
            || matches!(key.as_str(), "." | "..")
            || path.extension().and_then(|s| s.to_str()) != Some("partial")
            || size == 0
        {
            return Err(BridgeError::Input);
        }
        let start = match path.symlink_metadata() {
            Ok(meta) if meta.is_file() => meta.len(),
            Err(e) if e.kind() == std::io::ErrorKind::NotFound => 0,
            _ => return Err(BridgeError::Storage),
        };
        if start == size {
            return Ok(size);
        }
        if start > size {
            return Err(BridgeError::Input);
        }
        self.runtime
            .block_on(self.fetch_range(&key, path, start, size))
    }
}

impl Session {
    async fn fetch_range(&self, key: &str, path: &Path, start: u64, size: u64) -> Result<u64> {
        let url = match self.storage_endpoint() {
            Ok(storage) => storage.download(&self.workspace, key)?,
            Err(_) => media_url(&self.backend.service("FILES_URL")?, &self.workspace, key)?,
        };
        let end = start.saturating_add(WINDOW - 1).min(size - 1);
        let mut response = self
            .backend
            .network
            .http
            .get(url)
            .header("Range", format!("bytes={start}-{end}"))
            .header("Accept-Encoding", "identity")
            .bearer_auth(self.credential()?.expose())
            .timeout(std::time::Duration::from_secs(180))
            .send()
            .await
            .map_err(|_| BridgeError::Network)?;
        let (offset, length) = match response.status().as_u16() {
            206 => {
                let range = response
                    .headers()
                    .get("Content-Range")
                    .and_then(|h| h.to_str().ok())
                    .ok_or(BridgeError::Protocol)?;
                (start, range_length(range, start, end, size)?)
            }
            200 => (0, size),
            408 | 429 | 500..=599 => return Err(BridgeError::Network),
            _ => return Err(BridgeError::Rejected),
        };
        if response.content_length().is_some_and(|n| n != length) {
            return Err(BridgeError::Protocol);
        }
        let mut output = tokio::fs::OpenOptions::new()
            .write(true)
            .create(true)
            .append(offset != 0)
            .truncate(offset == 0)
            .open(path)
            .await
            .map_err(|_| BridgeError::Storage)?;
        if output
            .metadata()
            .await
            .map_err(|_| BridgeError::Storage)?
            .len()
            != offset
        {
            return Err(BridgeError::Resync);
        }
        let mut sent = 0u64;
        while let Some(data) = response.chunk().await.map_err(|_| BridgeError::Network)? {
            sent = sent
                .checked_add(data.len() as u64)
                .filter(|n| *n <= length)
                .ok_or(BridgeError::Protocol)?;
            output
                .write_all(&data)
                .await
                .map_err(|_| BridgeError::Storage)?;
        }
        output.sync_data().await.map_err(|_| BridgeError::Storage)?;
        if sent != length {
            return Err(BridgeError::Network);
        }
        Ok(offset + sent)
    }
}

#[uniffi::export]
pub fn cache_download(directory: String, partial: String, quota: u64) -> Result<String> {
    let source = Path::new(&partial);
    if source.extension().and_then(|s| s.to_str()) != Some("partial")
        || !source.symlink_metadata().is_ok_and(|m| m.is_file())
    {
        return Err(BridgeError::Input);
    }
    huly_blob::Cache::open(Path::new(&directory), quota)
        .and_then(|cache| cache.insert(source, true))
        .map_err(|_| BridgeError::Storage)
}

#[uniffi::export]
pub fn release_download(directory: String, hash: String, quota: u64) -> Result<()> {
    let cache =
        huly_blob::Cache::open(Path::new(&directory), quota).map_err(|_| BridgeError::Storage)?;
    cache
        .pin(&hash, false)
        .and_then(|_| cache.trim())
        .map_err(|_| BridgeError::Storage)
}

/// Changing the quota never evicts a pin, even if its size exceeds the limit.
#[uniffi::export]
pub fn trim_downloads(directory: String, quota: u64) -> Result<()> {
    huly_blob::Cache::open(Path::new(&directory), quota)
        .and_then(|cache| cache.trim())
        .map_err(|_| BridgeError::Storage)
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn response_ranges_must_match_offset_bounds_and_total() {
        assert_eq!(range_length("bytes 12-29/30", 12, 29, 30).unwrap(), 18);
        assert_eq!(range_length("bytes 12-16/30", 12, 29, 30).unwrap(), 5);
        for header in [
            "bytes 0-29/30",
            "bytes 12-30/30",
            "bytes 12-11/30",
            "bytes 12-29/*",
            "bytes 12-29/31",
            "none",
        ] {
            assert!(range_length(header, 12, 29, 30).is_err());
        }
    }
    #[test]
    fn identical_pins_share_content_and_unpin_allows_eviction() {
        let root = tempfile::tempdir().unwrap();
        let dir = root.path().join("cache").display().to_string();
        let a = root.path().join("a.partial");
        let put = || {
            std::fs::write(&a, b"data").unwrap();
            cache_download(dir.clone(), a.display().to_string(), 1).unwrap()
        };
        let hash = put();
        assert_eq!(hash, put());
        assert!(Path::new(&dir).join(&hash).exists());
        release_download(dir.clone(), hash.clone(), 1).unwrap();
        assert!(!Path::new(&dir).join(&hash).exists());
        // A process death before SQLCipher reflects the unpin must be recoverable.
        release_download(dir.clone(), hash, 1).unwrap();
        assert!(release_download(dir, "../".into(), 1).is_err());
    }
    #[test]
    fn changing_quota_keeps_pins_and_reclaims_cached_files() {
        let root = tempfile::tempdir().unwrap();
        let path = root.path().join("temp.partial");
        let dir = root.path().display().to_string();
        std::fs::write(&path, b"pinned").unwrap();
        let keep = cache_download(dir.clone(), path.display().to_string(), 512).unwrap();
        std::fs::write(&path, b"unpin").unwrap();
        let drop = cache_download(dir.clone(), path.display().to_string(), 512).unwrap();
        release_download(dir.clone(), drop.clone(), 512).unwrap();
        assert!(root.path().join(&drop).is_file());
        trim_downloads(dir, 0).unwrap();
        assert!(!root.path().join(&drop).is_file());
        assert!(root.path().join(&keep).is_file());
    }
}
