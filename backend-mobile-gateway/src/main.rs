// SPDX-License-Identifier: EPL-2.0
use huly_mobile_gateway::{
    App, Error, Result, auth::Authority, broker::Broker, media::Media, registry::Registry,
    relay::Relays, reply::Transactor, router,
};
use huly_rpc::Network;
use std::{env, fs, path::Path, process::ExitCode, sync::Arc};
use tokio::{
    net::TcpListener,
    signal::unix::{SignalKind, signal},
};
use url::Url;
use zeroize::Zeroizing;
fn optional(name: &str) -> Option<String> {
    env::var(name).ok().filter(|v| !v.is_empty())
}
fn required(name: &str) -> Result<String> {
    optional(name).ok_or_else(|| {
        eprintln!("Required configuration missing: {name}");
        Error::Config
    })
}
fn url(value: &str) -> Result<Url> {
    Url::parse(value).map_err(|_| Error::Config)
}
fn secret(name: &str) -> Result<Zeroizing<Vec<u8>>> {
    Ok(Zeroizing::new(
        fs::read(required(name)?).map_err(|_| Error::Config)?,
    ))
}
fn app() -> Result<Arc<App>> {
    let auth = {
        let mut bytes = secret("HULY_SECRET_FILE")?;
        while matches!(bytes.last(), Some(b'\r' | b'\n')) {
            bytes.pop();
        }
        Authority::new(&bytes)?
    };
    let registry = Registry::open(
        Path::new(&required("GATEWAY_DATABASE")?),
        &secret("GATEWAY_KEY_FILE")?,
    )?;
    let media = match (optional("HULYLAKE_ORIGIN"), optional("HULYLAKE_IP")) {
        (None, None) => None,
        (Some(origin), Some(ip)) => {
            Some(Media::new(&origin, ip.parse().map_err(|_| Error::Config)?)?)
        }
        _ => return Err(Error::Config),
    };
    let fcm = match optional("FCM_SEND_URL") {
        Some(target) => Some((url(&target)?, required("FCM_TOKEN_FILE")?.into())),
        None => None,
    };
    let unified = optional("UNIFIEDPUSH_PREFIX")
        .as_deref()
        .map(url)
        .transpose()?;
    if fcm.is_none() && unified.is_none() {
        eprintln!("Configure at least one push transport");
        return Err(Error::Config);
    }
    let relays = Relays::new(fcm, unified)?;
    let ca = optional("HULY_CA_FILE")
        .map(fs::read_to_string)
        .transpose()
        .map_err(|_| Error::Config)?;
    let transactor = Some(Transactor::new(
        url(&required("HULY_TRANSACTOR_URL")?)?,
        Network::new(ca.as_deref(), None).map_err(|_| Error::Config)?,
    )?);
    Ok(Arc::new(App {
        auth,
        registry,
        media,
        relays,
        transactor,
    }))
}
async fn run() -> Result<()> {
    let bind = optional("GATEWAY_BIND").unwrap_or_else(|| "127.0.0.1:8877".to_owned());
    let listener = TcpListener::bind(bind).await.map_err(|_| Error::Config)?;
    let app = app()?;
    let topic = optional("KAFKA_TOPIC").unwrap_or_else(|| "tx".into());
    let group = optional("KAFKA_GROUP").unwrap_or_else(|| "huly-mobile-gateway".into());
    let broker = Broker::connect(
        &required("KAFKA_BROKERS")?,
        &topic,
        &group,
        optional("KAFKA_CA_FILE").as_deref(),
        url(&required("HULY_FRONT_URL")?)?,
        app.registry.clone(),
    )?;
    let mut term = signal(SignalKind::terminate()).map_err(|_| Error::Config)?;
    let server = axum::serve(listener, router(app.clone())).with_graceful_shutdown(async move {
        tokio::select! {_ = term.recv()=>(),_=tokio::signal::ctrl_c()=>()}
    });
    tokio::select! {
    result=server=>result.map_err(|_|Error::Upstream),
    result=broker.run()=>result,
    result=app.relays.run(&app.registry)=>result,
    }
}
#[tokio::main]
async fn main() -> ExitCode {
    match run().await {
        Ok(()) => ExitCode::SUCCESS,
        Err(error) => {
            eprintln!("Mobile gateway stopped: {error:?}");
            ExitCode::FAILURE
        }
    }
}
