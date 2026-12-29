// SPDX-License-Identifier: EPL-2.0
pub mod auth;
pub mod broker;
pub mod events;
pub mod media;
pub mod registry;
pub mod relay;
pub mod reply;
use auth::{Authority, Identity};
use axum::{
    Json, Router,
    extract::{DefaultBodyLimit, Path, State},
    http::{StatusCode, header},
    response::{IntoResponse, Response},
    routing::{delete, get, post},
};
use huly_crypto::mobile;
use serde::Deserialize;
use serde_json::{Value, json};
use std::{
    sync::Arc,
    time::{Duration, SystemTime, UNIX_EPOCH},
};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Error {
    Config,
    Input,
    Storage,
    Unauthorized,
    Forbidden,
    Busy,
    Upstream,
    Missing,
    TooLarge,
    Broker,
}
impl From<rusqlite::Error> for Error {
    fn from(_: rusqlite::Error) -> Self {
        Self::Storage
    }
}
impl IntoResponse for Error {
    fn into_response(self) -> Response {
        let code = match self {
            Self::Input => StatusCode::BAD_REQUEST,
            Self::Unauthorized => StatusCode::UNAUTHORIZED,
            Self::Forbidden => StatusCode::FORBIDDEN,
            Self::Busy => StatusCode::TOO_MANY_REQUESTS,
            Self::Upstream => StatusCode::BAD_GATEWAY,
            Self::Missing => StatusCode::NOT_FOUND,
            Self::TooLarge => StatusCode::PAYLOAD_TOO_LARGE,
            Self::Storage | Self::Broker | Self::Config => StatusCode::SERVICE_UNAVAILABLE,
        };
        (code, [(header::CACHE_CONTROL, "no-store")]).into_response()
    }
}
pub type Result<T> = std::result::Result<T, Error>;
pub fn now() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .expect("invalid system clock")
        .as_secs() as i64
}
pub struct App {
    pub auth: Authority,
    pub registry: registry::Registry,
    pub relays: relay::Relays,
    pub media: Option<media::Media>,
    pub transactor: Option<reply::Transactor>,
}
pub fn router(app: Arc<App>) -> Router {
    let permits = Arc::new(tokio::sync::Semaphore::new(64));
    Router::new()
        .route("/healthz", get(|| async { StatusCode::NO_CONTENT }))
        .route("/v1/devices/register", post(register))
        .route("/v1/devices/{id}", delete(revoke))
        .route("/v1/reply", post(reply::send))
        .route("/v1/thumbnail", get(media::serve))
        .layer(DefaultBodyLimit::max(16384))
        .layer(axum::middleware::from_fn(
            move |req: axum::extract::Request, next: axum::middleware::Next| {
                let permits = permits.clone();
                async move {
                    let Ok(_guard) = permits.try_acquire() else {
                        return Error::Busy.into_response();
                    };
                    tokio::time::timeout(Duration::from_secs(30), next.run(req))
                        .await
                        .unwrap_or_else(|_| StatusCode::GATEWAY_TIMEOUT.into_response())
                }
            },
        ))
        .with_state(app)
}
#[derive(Deserialize)]
#[serde(deny_unknown_fields, rename_all = "camelCase")]
struct Registration {
    provider: String,
    endpoint: String,
    public_key: String,
}
async fn register(
    State(app): State<Arc<App>>,
    user: Identity,
    Json(data): Json<Registration>,
) -> Result<Json<Value>> {
    app.relays.validate(&data.provider, &data.endpoint)?;
    let key = mobile::address(&data.public_key).map_err(|_| Error::Input)?;
    let expires = user.expires;
    let id = app
        .registry
        .register(user, key, data.provider, data.endpoint)
        .await?;
    Ok(Json(json!({"id":id,"expiresAt":expires})))
}
async fn revoke(
    State(app): State<Arc<App>>,
    user: Identity,
    Path(id): Path<String>,
) -> Result<StatusCode> {
    if app.registry.revoke(user, id).await? {
        Ok(StatusCode::NO_CONTENT)
    } else {
        Err(Error::Missing)
    }
}
