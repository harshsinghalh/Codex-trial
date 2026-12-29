// SPDX-License-Identifier: EPL-2.0
use crate::{App, Error, Result};
use axum::{
    extract::FromRequestParts,
    http::{header::AUTHORIZATION, request::Parts},
};
use huly_rpc::SecretToken;
use jsonwebtoken::{Algorithm, DecodingKey, Validation, decode};
use serde::Deserialize;
use std::sync::Arc;
use uuid::Uuid;
#[derive(Deserialize)]
struct Claims {
    account: Uuid,
    workspace: Uuid,
    exp: Option<u64>,
    nbf: Option<u64>,
    sub: Option<Uuid>,
    grant: Option<serde_json::Value>,
}
#[derive(Clone)]
pub struct Identity {
    pub workspace: String,
    pub account: String,
    pub expires: i64,
    pub token: SecretToken,
}
pub struct Authority(DecodingKey);
impl Authority {
    pub fn new(secret: &[u8]) -> Result<Self> {
        if secret.len() < 32 {
            return Err(Error::Config);
        }
        Ok(Self(DecodingKey::from_secret(secret)))
    }
    pub fn verify(&self, raw: &str) -> Result<Identity> {
        let token = SecretToken::new(raw.to_owned()).map_err(|_| Error::Unauthorized)?;
        // Huly's generateToken allows exp and nbf to be absent on ordinary workspace credentials.
        let mut policy = Validation::new(Algorithm::HS256);
        policy.required_spec_claims.clear();
        policy.validate_nbf = true;
        policy.leeway = 0;
        let claims = decode::<Claims>(token.expose(), &self.0, &policy)
            .map_err(|_| Error::Unauthorized)?
            .claims;
        let now = crate::now() as u64;
        if claims.workspace.is_nil()
            || claims.account.is_nil()
            || claims.grant.is_some()
            || claims.sub.is_some_and(|sub| sub != claims.account)
            || claims.exp.is_some_and(|v| v <= now)
            || claims.nbf.is_some_and(|v| v > now)
        {
            return Err(Error::Unauthorized);
        }
        let expires = claims.exp.unwrap_or(u64::MAX).min(now + 7 * 86400) as i64;
        Ok(Identity {
            workspace: claims.workspace.to_string(),
            account: claims.account.to_string(),
            expires,
            token,
        })
    }
}
impl FromRequestParts<Arc<App>> for Identity {
    type Rejection = Error;
    async fn from_request_parts(parts: &mut Parts, app: &Arc<App>) -> Result<Self> {
        let mut headers = parts.headers.get_all(AUTHORIZATION).iter();
        let token = headers
            .next()
            .and_then(|h| h.to_str().ok())
            .and_then(|v| v.strip_prefix("Bearer "))
            .ok_or(Error::Unauthorized)?;
        if headers.next().is_some() {
            return Err(Error::Unauthorized);
        }
        app.auth.verify(token)
    }
}
