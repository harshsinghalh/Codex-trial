// SPDX-License-Identifier: EPL-2.0
use crate::{App, Error, Result, auth::Identity, events::valid_id};
use axum::{
    extract::{Query, State},
    response::{IntoResponse, Response},
};
use image::{
    ExtendedColorType, ImageEncoder, ImageFormat, ImageReader, Limits,
    codecs::{avif::AvifEncoder, webp::WebPEncoder},
};
use reqwest::{Client, StatusCode, redirect::Policy};
use serde::Deserialize;
use std::{io::Cursor, net::IpAddr, sync::Arc, time::Duration};
use tokio::sync::Semaphore;
use url::{Host, Url};
const MAX_BYTES: usize = 8 * 1024 * 1024;
const MAX_DIM: u32 = 4096;
pub struct Media {
    base: Url,
    client: Client,
    slots: Arc<Semaphore>,
}
#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
pub struct Thumbnail {
    origin: String,
    blob: String,
    size: u32,
    format: Format,
}
#[derive(Deserialize, Clone, Copy)]
#[serde(rename_all = "lowercase")]
enum Format {
    Avif,
    Webp,
}
impl Media {
    pub fn new(origin: &str, ip: IpAddr) -> Result<Self> {
        let base = Url::parse(origin).map_err(|_| Error::Config)?;
        let private = match ip {
            IpAddr::V4(v) => v.is_loopback() || v.is_private(),
            IpAddr::V6(v) => v.is_loopback() || v.is_unique_local(),
        };
        let same = match base.host() {
            Some(Host::Domain(_)) => true,
            Some(Host::Ipv4(h)) => IpAddr::V4(h) == ip,
            Some(Host::Ipv6(h)) => IpAddr::V6(h) == ip,
            None => false,
        };
        let canonical = base.origin().ascii_serialization();
        if !private
            || !same
            || !matches!(base.scheme(), "http" | "https")
            || (origin != canonical && origin != format!("{canonical}/"))
        {
            return Err(Error::Config);
        }
        let client = Client::builder()
            .no_proxy()
            .redirect(Policy::none())
            .timeout(Duration::from_secs(8))
            .resolve(
                base.host_str().ok_or(Error::Config)?,
                (ip, base.port_or_known_default().ok_or(Error::Config)?).into(),
            )
            .build()
            .map_err(|_| Error::Config)?;
        Ok(Self {
            base,
            client,
            slots: Arc::new(Semaphore::new(2)),
        })
    }
    fn blob_url(&self, origin: &str, workspace: &str, id: &str) -> Result<Url> {
        if origin != self.base.origin().ascii_serialization() && origin != self.base.as_str() {
            return Err(Error::Forbidden);
        }
        if !valid_id(id) {
            return Err(Error::Input);
        }
        let mut url = self.base.clone();
        url.path_segments_mut()
            .map_err(|_| Error::Config)?
            .clear()
            .extend(["api", workspace, id]);
        Ok(url)
    }
    async fn load(&self, url: Url, user: &Identity) -> Result<Vec<u8>> {
        let mut res = self
            .client
            .get(url)
            .bearer_auth(user.token.expose())
            .send()
            .await
            .map_err(|_| Error::Upstream)?;
        match res.status() {
            StatusCode::OK => (),
            StatusCode::NOT_FOUND => return Err(Error::Missing),
            StatusCode::UNAUTHORIZED | StatusCode::FORBIDDEN => return Err(Error::Forbidden),
            status if status.is_redirection() => return Err(Error::Forbidden),
            _ => return Err(Error::Upstream),
        }
        if res.content_length().is_some_and(|n| n > MAX_BYTES as u64) {
            return Err(Error::TooLarge);
        }
        let mut bytes = Vec::new();
        while let Some(chunk) = res.chunk().await.map_err(|_| Error::Upstream)? {
            if bytes.len() + chunk.len() > MAX_BYTES {
                return Err(Error::TooLarge);
            }
            bytes.extend_from_slice(&chunk);
        }
        Ok(bytes)
    }
}
fn render(bytes: &[u8], size: u32, format: Format) -> Result<(Vec<u8>, String, &'static str)> {
    let input = image::guess_format(bytes).map_err(|_| Error::Input)?;
    if !matches!(
        input,
        ImageFormat::Png | ImageFormat::Jpeg | ImageFormat::WebP
    ) {
        return Err(Error::Input);
    }
    let reader = || ImageReader::with_format(Cursor::new(bytes), input);
    let (w, h) = reader().into_dimensions().map_err(|_| Error::Input)?;
    if w == 0 || h == 0 || w > MAX_DIM || h > MAX_DIM || w * h > 12_000_000 {
        return Err(Error::TooLarge);
    }
    let mut limits = Limits::default();
    limits.max_alloc = Some(96 * 1024 * 1024);
    limits.max_image_width = Some(MAX_DIM);
    limits.max_image_height = Some(MAX_DIM);
    let mut decoder = reader();
    decoder.limits(limits);
    let original = decoder.decode().map_err(|_| Error::Input)?;
    let thumb = if w.max(h) > size {
        original.thumbnail(size, size)
    } else {
        original
    };
    let tiny = thumb.thumbnail(32, 32).to_rgba8();
    let hash =
        blurhash::encode(4, 3, tiny.width(), tiny.height(), &tiny).map_err(|_| Error::Input)?;
    let pixels = thumb.into_rgba8();
    let (width, height) = pixels.dimensions();
    let mut data = Vec::new();
    let mime = match format {
        Format::Webp => {
            WebPEncoder::new_lossless(&mut data)
                .write_image(&pixels, width, height, ExtendedColorType::Rgba8)
                .map_err(|_| Error::Input)?;
            "image/webp"
        }
        Format::Avif => {
            AvifEncoder::new_with_speed_quality(&mut data, 8, 70)
                .with_num_threads(Some(2))
                .write_image(&pixels, width, height, ExtendedColorType::Rgba8)
                .map_err(|_| Error::Input)?;
            "image/avif"
        }
    };
    Ok((data, hash, mime))
}
pub async fn serve(
    State(app): State<Arc<App>>,
    user: Identity,
    Query(request): Query<Thumbnail>,
) -> Result<Response> {
    let proxy = app.media.as_ref().ok_or(Error::Forbidden)?;
    let url = proxy.blob_url(&request.origin, &user.workspace, &request.blob)?;
    if !(16..=512).contains(&request.size) {
        return Err(Error::Input);
    }
    let permit = proxy
        .slots
        .clone()
        .try_acquire_owned()
        .map_err(|_| Error::Busy)?;
    let bytes = proxy.load(url, &user).await?;
    let (body, hash, mime) = tokio::task::spawn_blocking(move || {
        let _held = permit;
        render(&bytes, request.size, request.format)
    })
    .await
    .map_err(|_| Error::Upstream)??;
    Ok((
        [
            ("content-type", mime),
            ("x-blurhash", &hash),
            ("x-content-type-options", "nosniff"),
            ("cache-control", "private, no-store"),
        ],
        body,
    )
        .into_response())
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn only_pinned_private_addresses_and_exact_origins() {
        let local = "10.0.0.1".parse().unwrap();
        for bad in [
            "http://user@lake",
            "http://lake/prefix",
            "http://lake?other",
            "file:///",
            "http://lake#other",
            "http://10.0.0.2",
            "https://[::1]",
        ] {
            assert!(Media::new(bad, local).is_err(), "{bad}");
        }
        for bad in [
            "1.1.1.1",
            "169.254.169.254",
            "0.0.0.0",
            "::",
            "fe80::1",
            "::ffff:1.1.1.1",
        ] {
            assert!(
                Media::new("http://lake", bad.parse().unwrap()).is_err(),
                "{bad}"
            );
        }
        let proxy = Media::new("http://lake", local).unwrap();
        for bad in [
            "http://lake.evil",
            "http://lake:9090",
            "http://lake@x",
            "https://lake",
            "http://lake/../",
            "http://10.0.0.1",
        ] {
            assert_eq!(proxy.blob_url(bad, "ws", "file"), Err(Error::Forbidden));
        }
        for id in ["..", ".", "x/y", "%2f", "?", "x\\y", "#", ""] {
            assert_eq!(proxy.blob_url("http://lake", "ws", id), Err(Error::Input));
        }
    }
}
