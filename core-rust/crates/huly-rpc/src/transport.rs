// SPDX-License-Identifier: EPL-2.0
//! Transport shared by discovery, account, transactor, presence and document sessions.
use super::{Error, MAX, Result, pressure::Attempt};
use base64::{Engine, engine::general_purpose::STANDARD};
use rustls::{
    ClientConfig, DigitallySignedStruct, Error as TlsError, RootCertStore, SignatureScheme,
    client::{
        WebPkiServerVerifier,
        danger::{HandshakeSignatureValid, ServerCertVerified, ServerCertVerifier},
    },
    pki_types::{CertificateDer, ServerName, UnixTime},
};
use sha2::{Digest, Sha256};
use std::{sync::Arc, time::Duration};
use tokio_tungstenite::{
    Connector, MaybeTlsStream, WebSocketStream, connect_async_tls_with_config,
    tungstenite::protocol::WebSocketConfig,
};
use url::Url;
use zeroize::Zeroizing;
pub type Socket = WebSocketStream<MaybeTlsStream<tokio::net::TcpStream>>;
#[derive(Clone)]
pub struct SecretToken(Zeroizing<String>);
impl std::fmt::Debug for SecretToken {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str("[REDACTED_HULY_JWT]")
    }
}
impl SecretToken {
    pub fn new(value: String) -> Result<Self> {
        let s = Zeroizing::new(value);
        if s.is_empty()
            || s.len() > 32768
            || !s
                .bytes()
                .all(|b| b.is_ascii_alphanumeric() || b"-_.".contains(&b))
        {
            return Err(Error::Unauthorized);
        }
        Ok(Self(s))
    }
    pub fn expose(&self) -> &str {
        &self.0
    }
}
#[derive(Debug)]
struct Trust {
    native: Arc<dyn ServerCertVerifier>,
    private: Option<Arc<dyn ServerCertVerifier>>,
    pin: Option<[u8; 32]>,
}
impl ServerCertVerifier for Trust {
    fn verify_server_cert(
        &self,
        cert: &CertificateDer<'_>,
        chain: &[CertificateDer<'_>],
        name: &ServerName<'_>,
        ocsp: &[u8],
        now: UnixTime,
    ) -> std::result::Result<ServerCertVerified, TlsError> {
        let official = self.native.verify_server_cert(cert, chain, name, ocsp, now);
        let proof = match (&self.private, official) {
            (Some(custom), Err(_)) => custom.verify_server_cert(cert, chain, name, ocsp, now)?,
            (_, proof) => proof?,
        };
        if let Some(pin) = self.pin {
            let (_, parsed) = x509_parser::parse_x509_certificate(cert.as_ref())
                .map_err(|_| TlsError::InvalidCertificate(rustls::CertificateError::BadEncoding))?;
            let got: [u8; 32] = Sha256::digest(parsed.public_key().raw).into();
            if got != pin {
                return Err(TlsError::InvalidCertificate(
                    rustls::CertificateError::ApplicationVerificationFailure,
                ));
            }
        }
        Ok(proof)
    }
    fn verify_tls12_signature(
        &self,
        msg: &[u8],
        cert: &CertificateDer<'_>,
        sig: &DigitallySignedStruct,
    ) -> std::result::Result<HandshakeSignatureValid, TlsError> {
        self.native.verify_tls12_signature(msg, cert, sig)
    }
    fn verify_tls13_signature(
        &self,
        msg: &[u8],
        cert: &CertificateDer<'_>,
        sig: &DigitallySignedStruct,
    ) -> std::result::Result<HandshakeSignatureValid, TlsError> {
        self.native.verify_tls13_signature(msg, cert, sig)
    }
    fn supported_verify_schemes(&self) -> Vec<SignatureScheme> {
        self.native.supported_verify_schemes()
    }
}
#[derive(Clone)]
pub struct Network {
    pub http: reqwest::Client,
    tls: Arc<ClientConfig>,
}
pub fn endpoint(url: &Url) -> Result<()> {
    if !matches!(url.scheme(), "https" | "wss")
        || url.host_str().is_none()
        || !url.username().is_empty()
        || url.password().is_some()
        || url.fragment().is_some()
    {
        Err(Error::Endpoint)
    } else {
        Ok(())
    }
}
pub fn web(mut url: Url) -> Result<Url> {
    endpoint(&url)?;
    url.set_scheme("https").map_err(|_| Error::Endpoint)?;
    Ok(url)
}
pub fn path(mut url: Url, parts: &[&str]) -> Result<Url> {
    endpoint(&url)?;
    if parts
        .iter()
        .any(|s| s.is_empty() || matches!(*s, "." | "..") || s.contains(['/', '\\', '\0']))
    {
        return Err(Error::Endpoint);
    }
    url.path_segments_mut()
        .map_err(|_| Error::Endpoint)?
        .pop_if_empty()
        .extend(parts);
    Ok(url)
}
impl Network {
    pub fn new(pem: Option<&str>, pin: Option<&str>) -> Result<Self> {
        let provider = Arc::new(rustls::crypto::aws_lc_rs::default_provider());
        let native = Arc::new(
            rustls_platform_verifier::Verifier::new(provider.clone())
                .map_err(|_| Error::Endpoint)?,
        );
        let private: Option<Arc<dyn ServerCertVerifier>> =
            if let Some(s) = pem.filter(|s| !s.is_empty()) {
                let mut roots = RootCertStore::empty();
                for cert in rustls_pemfile::certs(&mut s.as_bytes()) {
                    roots
                        .add(cert.map_err(|_| Error::Endpoint)?)
                        .map_err(|_| Error::Endpoint)?
                }
                Some(
                    WebPkiServerVerifier::builder_with_provider(Arc::new(roots), provider.clone())
                        .build()
                        .map_err(|_| Error::Endpoint)?,
                )
            } else {
                None
            };
        let pin = pin
            .filter(|s| !s.is_empty())
            .map(|value| {
                STANDARD
                    .decode(value.strip_prefix("sha256/").unwrap_or(value))
                    .ok()
                    .and_then(|b| b.try_into().ok())
                    .ok_or(Error::Endpoint)
            })
            .transpose()?;
        let tls = ClientConfig::builder_with_provider(provider)
            .with_safe_default_protocol_versions()
            .map_err(|_| Error::Endpoint)?
            .dangerous()
            .with_custom_certificate_verifier(Arc::new(Trust {
                native,
                private,
                pin,
            }))
            .with_no_client_auth();
        let http = reqwest::Client::builder()
            .use_preconfigured_tls(tls.clone())
            .https_only(true)
            .tls_info(true)
            .redirect(reqwest::redirect::Policy::none())
            .connect_timeout(Duration::from_secs(10))
            .read_timeout(Duration::from_secs(30))
            .build()
            .map_err(|_| Error::Endpoint)?;
        Ok(Self {
            http,
            tls: Arc::new(tls),
        })
    }
    pub async fn socket(&self, mut url: Url) -> Result<Socket> {
        endpoint(&url)?;
        url.set_scheme("wss").map_err(|_| Error::Endpoint)?;
        let attempt = Attempt::begin(&url)?;
        let config = WebSocketConfig::default()
            .max_message_size(Some(MAX))
            .max_frame_size(Some(MAX));
        let future = connect_async_tls_with_config(
            url.as_str(),
            Some(config),
            true,
            Some(Connector::Rustls(self.tls.clone())),
        );
        let opening = tokio::time::timeout(Duration::from_secs(10), future)
            .await
            .map_err(|_| Error::Timeout)?;
        let ws = match opening {
            Ok((ws, _)) => {
                attempt.response(101, None)?;
                ws
            }
            Err(tokio_tungstenite::tungstenite::Error::Http(r)) => {
                let status = r.status().as_u16();
                attempt.response(
                    status,
                    r.headers().get("retry-after").and_then(|v| v.to_str().ok()),
                )?;
                return Err(if matches!(status, 401 | 403) {
                    Error::Unauthorized
                } else {
                    Error::Network
                });
            }
            Err(_) => return Err(Error::Network),
        };
        Ok(ws)
    }
    pub async fn json(&self, request: reqwest::RequestBuilder) -> Result<serde_json::Value> {
        Ok(self.json_and_certificate(request).await?.0)
    }
    pub async fn json_and_certificate(
        &self,
        request: reqwest::RequestBuilder,
    ) -> Result<(serde_json::Value, Vec<u8>)> {
        let (client, request) = request.timeout(Duration::from_secs(30)).build_split();
        let request = request.map_err(|_| Error::Network)?;
        let attempt = Attempt::begin(request.url())?;
        let mut response = client.execute(request).await.map_err(|_| Error::Network)?;
        attempt.response(
            response.status().as_u16(),
            response
                .headers()
                .get("retry-after")
                .and_then(|v| v.to_str().ok()),
        )?;
        match response.status().as_u16() {
            200..=299 => {}
            401 | 403 => return Err(Error::Unauthorized),
            _ => return Err(Error::Rejected),
        }
        let cert = response
            .extensions()
            .get::<reqwest::tls::TlsInfo>()
            .and_then(reqwest::tls::TlsInfo::peer_certificate)
            .unwrap_or_default()
            .to_vec();
        let mut data = vec![];
        while let Some(piece) = response.chunk().await.map_err(|_| Error::Network)? {
            if piece.len() > MAX - data.len() {
                return Err(Error::Size);
            }
            data.extend_from_slice(&piece)
        }
        Ok((
            serde_json::from_slice(&data).map_err(|_| Error::Protocol)?,
            cert,
        ))
    }
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn boundaries() {
        assert_eq!(
            format!("{:?}", SecretToken::new("a.b.c".into()).unwrap()),
            "[REDACTED_HULY_JWT]"
        );
        for bad in [
            "http://front.invalid",
            "https://user@front.invalid",
            "https://front.invalid/#x",
        ] {
            assert!(endpoint(&Url::parse(bad).unwrap()).is_err())
        }
        let host = Url::parse("https://front.invalid/path/").unwrap();
        assert!(path(host.clone(), &["../key"]).is_err());
        assert_eq!(path(host, &["x", "y"]).unwrap().path(), "/path/x/y");
        assert!(Network::new(None, Some("bad")).is_err());
        assert!(Network::new(Some("malformed"), None).is_err());
        assert!(Network::new(None, None).is_ok())
    }
}
