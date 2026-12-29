// SPDX-License-Identifier: EPL-2.0
use axum::{
    Router,
    http::{HeaderMap, StatusCode, Uri},
    response::{IntoResponse, Redirect},
    routing::{get, post},
};
use futures_util::{SinkExt, StreamExt};
use huly_crypto::{InboxKey, mobile};
use huly_mobile_gateway::{
    App,
    auth::Authority,
    broker::Broker,
    events::{self, INBOX},
    media::Media,
    now,
    registry::{Outcome, Registry},
    relay::Relays,
    reply::Transactor,
    router,
};
use huly_rpc::Network;
use jsonwebtoken::{EncodingKey, Header, encode};
use rdkafka::{
    ClientConfig,
    message::{Header as KafkaHeader, OwnedHeaders},
    producer::{FutureProducer, FutureRecord},
};
use reqwest::Client;
use serde_json::{Value as V, json};
use std::{
    fs,
    io::Cursor,
    process::Command,
    sync::{Arc, Mutex},
    time::Duration,
};
use tokio::{net::TcpListener, time::timeout};
use tokio_rustls::{TlsAcceptor, rustls::ServerConfig};
use tokio_tungstenite::{accept_async, tungstenite::Message};
use url::Url;

const SECRET: &[u8] = b"isolated-temporary-integration-test-signing-key";
const ACCOUNT: &str = "051f8ae8-3ad5-4953-871d-9d3a6fe325cc";
const WS: &str = "115df77c-d30a-44d9-b1d2-135e6a25da91";
const OTHER: &str = "4beb0c5d-9f35-4dac-88d7-1088ca3b2d6f";
fn sign(data: V) -> String {
    encode(&Header::default(), &data, &EncodingKey::from_secret(SECRET)).unwrap()
}
fn token() -> String {
    sign(json!({"workspace":WS,"account":ACCOUNT}))
}
fn authority() -> Authority {
    Authority::new(SECRET).unwrap()
}
fn client() -> Client {
    Client::builder()
        .no_proxy()
        .timeout(Duration::from_secs(25))
        .build()
        .unwrap()
}
fn front() -> Url {
    Url::parse("https://site.invalid/base/").unwrap()
}
fn event() -> V {
    json!({"_class":"core:class:TxCreateDoc","objectClass":INBOX,"objectId":"n-1","attributes":{"user":ACCOUNT,"isViewed":false,"intlParams":{"title":"Secret subject","body":"Confidential"}}})
}
fn sample() -> events::Event {
    events::decode(&front(), WS.as_bytes(), event().to_string().as_bytes())
        .unwrap()
        .unwrap()
}
async fn serve(routes: Router) -> String {
    let socket = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let addr = socket.local_addr().unwrap();
    tokio::spawn(async move { axum::serve(socket, routes).await.unwrap() });
    format!("http://{addr}")
}
fn app(dir: &tempfile::TempDir) -> App {
    App {
        auth: authority(),
        registry: Registry::open(&dir.path().join("registry"), &[1; 32]).unwrap(),
        relays: Relays::new(
            None,
            Some("https://relay.invalid/unified/".parse().unwrap()),
        )
        .unwrap(),
        media: None,
        transactor: None,
    }
}

#[test]
fn requires_signed_workspace_identity_limits_leases_and_rejects_delegation() {
    let auth = authority();
    let identity = auth.verify(&token()).unwrap();
    assert!(identity.expires > now() && identity.expires <= now() + 7 * 86400);
    assert!(Authority::new(&[3; 32]).unwrap().verify(&token()).is_err());
    for (k, v) in [
        ("grant", json!({"role":"admin"})),
        ("sub", json!(OTHER)),
        ("nbf", json!(now() + 100)),
        ("exp", json!(now() - 1)),
        ("workspace", V::Null),
        ("account", json!("invalid")),
    ] {
        let mut data = json!({"account":ACCOUNT,"workspace":WS});
        data[k] = v;
        assert!(auth.verify(&sign(data)).is_err(), "{k}");
    }
}

#[test]
fn filters_inactive_or_uncommitted_transactions_and_rejects_invalid_ids() {
    for field in ["archived", "isViewed"] {
        let mut row = event();
        row["attributes"][field] = json!(true);
        assert!(
            events::decode(&front(), WS.as_bytes(), row.to_string().as_bytes())
                .unwrap()
                .is_none()
        );
    }
    let wrapper = json!({"_class":"core:class:TxApplyIf","txes":[event()]});
    assert!(
        events::decode(&front(), WS.as_bytes(), wrapper.to_string().as_bytes())
            .unwrap()
            .is_none()
    );
    for id in ["..", "a/b", "", "a?b"] {
        let mut row = event();
        row["objectId"] = json!(id);
        assert!(events::decode(&front(), WS.as_bytes(), row.to_string().as_bytes()).is_err());
    }
}

#[tokio::test]
async fn durable_rotation_retry_dedup_and_selective_revocation() {
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path().join("registry");
    let db = Registry::open(&path, &[1; 32]).unwrap();
    let key = InboxKey::generate();
    let mut identity = authority().verify(&token()).unwrap();
    let device = db
        .register(
            identity.clone(),
            key.address(),
            "fcm".into(),
            "registration-a".into(),
        )
        .await
        .unwrap();
    assert_eq!(db.enqueue_at(sample(), Some(now() - 30)).await.unwrap(), 0);
    assert_eq!(db.enqueue_at(sample(), None).await.unwrap(), 1);
    let old = db.due().await.unwrap().unwrap();
    db.register(
        identity.clone(),
        key.address(),
        "fcm".into(),
        "registration-b".into(),
    )
    .await
    .unwrap();
    db.finish(old, Outcome::Expired).await.unwrap();
    let retry = db.due().await.unwrap().unwrap();
    assert_eq!(retry.endpoint, "registration-b");
    db.finish(retry, Outcome::Retry).await.unwrap();
    drop(db);
    assert!(Registry::open(&path, &[2; 32]).is_err());
    assert!(!String::from_utf8_lossy(&fs::read(&path).unwrap()).contains("registration-b"));
    let db = Registry::open(&path, &[1; 32]).unwrap();
    tokio::time::sleep(Duration::from_millis(1100)).await;
    let next = db.due().await.unwrap().unwrap();
    assert_eq!(next.attempts, 1);
    db.finish(next, Outcome::Accepted).await.unwrap();
    assert_eq!(db.enqueue_at(sample(), None).await.unwrap(), 0);
    assert!(db.due().await.unwrap().is_none());
    identity.workspace = OTHER.into();
    assert!(!db.revoke(identity, device.clone()).await.unwrap());
    assert!(
        db.revoke(authority().verify(&token()).unwrap(), device)
            .await
            .unwrap()
    );
    assert_eq!(db.enqueue_at(sample(), None).await.unwrap(), 0);
}

#[tokio::test]
async fn registry_enforces_authentication_owner_and_approved_transport() {
    let dir = tempfile::tempdir().unwrap();
    let base = serve(router(Arc::new(app(&dir)))).await;
    let api = format!("{base}/v1/devices/register");
    let registration = mobile::registration(&InboxKey::generate());
    let mut req = json!({"provider":"unifiedpush","endpoint":"https://relay.invalid/unified/phone","publicKey":registration["publicKey"]});
    let http = client();
    assert_eq!(
        http.post(&api).json(&req).send().await.unwrap().status(),
        401
    );
    let resp = http
        .post(&api)
        .bearer_auth(token())
        .json(&req)
        .send()
        .await
        .unwrap()
        .error_for_status()
        .unwrap()
        .json::<V>()
        .await
        .unwrap();
    assert_eq!(resp["id"], registration["device"]);
    for bad in [
        "https://relay.invalid/unified-evil/token",
        "http://relay.invalid/unified/token",
        "https://else.invalid/unified/token",
        "https://relay.invalid/unified/%2e%2e/x",
    ] {
        req["endpoint"] = json!(bad);
        assert_eq!(
            http.post(&api)
                .bearer_auth(token())
                .json(&req)
                .send()
                .await
                .unwrap()
                .status(),
            403
        );
    }
    let url = format!("{base}/v1/devices/{}", resp["id"].as_str().unwrap());
    let other = sign(json!({"account":OTHER,"workspace":WS}));
    for (jwt, expected) in [(other, 404), (token(), 204), (token(), 404)] {
        assert_eq!(
            http.delete(&url)
                .bearer_auth(jwt)
                .send()
                .await
                .unwrap()
                .status(),
            expected
        );
    }
}

#[tokio::test]
async fn pinned_lake_never_follows_redirects_or_forwards_to_other_origins() {
    let dir = tempfile::tempdir().unwrap();
    let mut state = app(&dir);
    let calls = Arc::new(Mutex::new(Vec::new()));
    let seen = calls.clone();
    let origin = serve(
        Router::new().fallback(get(move |uri: Uri, headers: HeaderMap| {
            let seen = seen.clone();
            async move {
                seen.lock().unwrap().push(uri.path().to_string());
                assert_eq!(headers["authorization"], format!("Bearer {}", token()));
                if uri.path().ends_with("/jump") {
                    return Redirect::temporary("/trap").into_response();
                }
                let mut file = Cursor::new(Vec::new());
                image::DynamicImage::new_rgba8(64, 32)
                    .write_to(&mut file, image::ImageFormat::Png)
                    .unwrap();
                file.into_inner().into_response()
            }
        })),
    )
    .await
    .replace("127.0.0.1", "lake.invalid");
    state.media = Some(Media::new(&origin, "127.0.0.1".parse().unwrap()).unwrap());
    let url = format!("{}/v1/thumbnail", serve(router(Arc::new(state))).await);
    let http = client();
    let fetch = |source: &str, blob: &str, format: &str| {
        http.get(&url)
            .bearer_auth(token())
            .query(&[
                ("origin", source),
                ("blob", blob),
                ("size", "32"),
                ("format", format),
            ])
            .send()
    };
    for bad in [
        "https://external.invalid",
        "http://127.0.0.1",
        "http://10.0.0.2",
        "http://lake.invalid",
    ] {
        assert_eq!(fetch(bad, "file", "webp").await.unwrap().status(), 403);
    }
    assert!(calls.lock().unwrap().is_empty());
    assert_eq!(fetch(&origin, "jump", "webp").await.unwrap().status(), 403);
    assert_eq!(*calls.lock().unwrap(), [format!("/api/{WS}/jump")]);
    for format in ["webp", "avif"] {
        let res = fetch(&origin, "file", format)
            .await
            .unwrap()
            .error_for_status()
            .unwrap();
        assert_eq!(res.headers()["content-type"], format!("image/{format}"));
        assert!(res.headers()["x-blurhash"].len() > 10);
        let bytes = res.bytes().await.unwrap();
        if format == "webp" {
            let thumb = image::load_from_memory(&bytes).unwrap();
            assert_eq!((thumb.width(), thumb.height()), (32, 16));
        } else {
            assert_eq!(&bytes[4..12], b"ftypavif");
        }
    }
    assert_eq!(calls.lock().unwrap().len(), 3);
}

async fn deliver(servers: &str, topic: &str) {
    let dir = tempfile::tempdir().unwrap();
    let mut state = app(&dir);
    let incoming = Arc::new(Mutex::new(Vec::new()));
    let sent = incoming.clone();
    let relay = serve(
        Router::new().fallback(post(move |uri: Uri, h: HeaderMap, body: String| {
            let sent = sent.clone();
            async move {
                let raw: V = serde_json::from_str(&body).unwrap();
                assert!(
                    !body.contains(ACCOUNT)
                        && !body.contains(WS)
                        && !body.contains("Secret subject")
                        && !body.contains("Confidential")
                );
                let (data, ttl) = match uri.path() {
                    "/fcm" => {
                        assert_eq!(h["authorization"], "Bearer local-token");
                        assert_eq!(raw["message"]["token"], "local-phone");
                        let ttl = raw["message"]["android"]["ttl"]
                            .as_str()
                            .unwrap()
                            .strip_suffix('s')
                            .unwrap()
                            .parse::<i64>()
                            .unwrap();
                        (raw["message"]["data"].clone(), ttl)
                    }
                    "/push/android" => {
                        assert!(!h.contains_key("authorization"));
                        (raw, h["ttl"].to_str().unwrap().parse::<i64>().unwrap())
                    }
                    _ => panic!("unexpected relay"),
                };
                sent.lock()
                    .unwrap()
                    .push((uri.path().to_owned(), data, ttl));
                StatusCode::OK
            }
        })),
    )
    .await;
    let credentials = dir.path().join("access");
    fs::write(&credentials, "local-token").unwrap();
    state.relays = Relays::new(
        Some((format!("{relay}/fcm").parse().unwrap(), credentials)),
        Some(format!("{relay}/push/").parse().unwrap()),
    )
    .unwrap();
    let state = Arc::new(state);
    let api = serve(router(state.clone())).await;
    let keys = [InboxKey::generate(), InboxKey::generate()];
    let expires = [now() + 300, now() + 600];
    for (key, provider, endpoint, exp) in [
        (&keys[0], "fcm", "local-phone".to_owned(), expires[0]),
        (
            &keys[1],
            "unifiedpush",
            format!("{relay}/push/android"),
            expires[1],
        ),
    ] {
        let body = json!({"provider":provider,"endpoint":endpoint,"publicKey":mobile::registration(key)["publicKey"]});
        client()
            .post(format!("{api}/v1/devices/register"))
            .bearer_auth(sign(
                json!({"workspace": WS, "account": ACCOUNT, "exp": exp}),
            ))
            .json(&body)
            .send()
            .await
            .unwrap()
            .error_for_status()
            .unwrap();
    }
    let mut consumer =
        Broker::connect(servers, topic, topic, None, front(), state.registry.clone()).unwrap();
    let producer: FutureProducer = ClientConfig::new()
        .set("bootstrap.servers", servers)
        .set("message.timeout.ms", "8000")
        .create()
        .unwrap();
    let payload = event().to_string();
    for (workspace, expected) in [(OTHER, 0), (WS, 2), (WS, 0)] {
        let headers = OwnedHeaders::new().insert(KafkaHeader {
            key: "workspace",
            value: Some(workspace),
        });
        producer
            .send(
                FutureRecord::to(topic)
                    .key("partition")
                    .payload(&payload)
                    .headers(headers),
                Duration::from_secs(5),
            )
            .await
            .unwrap();
        assert_eq!(
            timeout(Duration::from_secs(30), consumer.consume_next())
                .await
                .unwrap()
                .unwrap(),
            expected
        );
    }
    let before = now();
    for expected in [true, true, false] {
        assert_eq!(
            state.relays.dispatch(&state.registry).await.unwrap(),
            expected
        );
    }
    let frames = incoming.lock().unwrap();
    assert_eq!(frames.len(), 2);
    assert!(frames.iter().any(|(path, _, _)| path == "/fcm"));
    assert!(frames.iter().any(|(path, _, _)| path == "/push/android"));
    for (path, wire, ttl) in frames.iter() {
        let index = usize::from(path != "/fcm");
        assert!(*ttl > 0);
        assert!((expires[index] - now()..=expires[index] - before).contains(ttl));
        let clear = mobile::decrypt(&keys[index], WS, ACCOUNT, wire).unwrap();
        assert_eq!(*clear, sample().clear);
        assert!(mobile::decrypt(&keys[1 - index], WS, ACCOUNT, wire).is_err());
        assert!(mobile::decrypt(&keys[index], OTHER, ACCOUNT, wire).is_err());
    }
}

#[tokio::test]
async fn kafka_to_both_relay_contracts_and_native_decrypt() {
    let cluster = rdkafka::mocking::MockCluster::new(1).unwrap();
    cluster.create_topic("test-tx", 1, 1).unwrap();
    deliver(&cluster.bootstrap_servers(), "test-tx").await;
}

#[cfg(feature = "redpanda-test")]
#[tokio::test]
async fn redpanda_to_both_relay_contracts_and_native_decrypt() {
    use rdkafka::{
        admin::{AdminClient, AdminOptions, NewTopic, TopicReplication},
        client::DefaultClientContext,
    };
    let servers = std::env::var("GATEWAY_TEST_BROKER")
        .expect("set GATEWAY_TEST_BROKER to a disposable test broker");
    let name = format!("huly-test-{}", uuid::Uuid::new_v4());
    let admin: AdminClient<DefaultClientContext> = ClientConfig::new()
        .set("bootstrap.servers", &servers)
        .create()
        .unwrap();
    let options = AdminOptions::new().operation_timeout(Some(Duration::from_secs(10)));
    admin
        .create_topics(
            &[NewTopic::new(&name, 1, TopicReplication::Fixed(1))],
            &options,
        )
        .await
        .unwrap()
        .pop()
        .unwrap()
        .unwrap();
    deliver(&servers, &name).await;
    admin
        .delete_topics(&[&name], &options)
        .await
        .unwrap()
        .pop()
        .unwrap()
        .unwrap();
}
fn certificates() -> (Network, TlsAcceptor) {
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path();
    for args in [
        "req -x509 -newkey ec -pkeyopt ec_paramgen_curve:P-256 -nodes -days 1 -subj /CN=LoopbackCA -addext basicConstraints=critical,CA:TRUE -keyout ca.key -out ca.pem",
        "req -new -newkey ec -pkeyopt ec_paramgen_curve:P-256 -nodes -subj /CN=localhost -keyout leaf.key -out leaf.csr",
        "x509 -req -in leaf.csr -CA ca.pem -CAkey ca.key -CAcreateserial -days 1 -extfile extensions -out leaf.pem",
    ] {
        fs::write(
            path.join("extensions"),
            "subjectAltName=IP:127.0.0.1\nbasicConstraints=CA:FALSE\nextendedKeyUsage=serverAuth\n",
        )
        .unwrap();
        let output = Command::new("openssl")
            .current_dir(path)
            .args(args.split_whitespace())
            .output()
            .unwrap();
        assert!(
            output.status.success(),
            "{}",
            String::from_utf8_lossy(&output.stderr)
        );
    }
    let network = Network::new(
        Some(&fs::read_to_string(path.join("ca.pem")).unwrap()),
        None,
    )
    .unwrap();
    let leaf = fs::read(path.join("leaf.pem")).unwrap();
    let key = fs::read(path.join("leaf.key")).unwrap();
    let config = ServerConfig::builder_with_provider(Arc::new(
        tokio_rustls::rustls::crypto::aws_lc_rs::default_provider(),
    ))
    .with_safe_default_protocol_versions()
    .unwrap()
    .with_no_client_auth()
    .with_single_cert(
        rustls_pemfile::certs(&mut leaf.as_slice())
            .collect::<std::io::Result<_>>()
            .unwrap(),
        rustls_pemfile::private_key(&mut key.as_slice())
            .unwrap()
            .unwrap(),
    )
    .unwrap();
    (network, TlsAcceptor::from(Arc::new(config)))
}

async fn reply_case(mode: &'static str, expected: u16) {
    let (network, tls) = certificates();
    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let dest = format!("wss://{}/", listener.local_addr().unwrap())
        .parse()
        .unwrap();
    let dir = tempfile::tempdir().unwrap();
    let mut state = app(&dir);
    state.transactor = Some(Transactor::new(dest, network).unwrap());
    let base = serve(router(Arc::new(state))).await;
    let upstream = tokio::spawn(async move {
        let (conn, _) = listener.accept().await.unwrap();
        let mut ws = accept_async(tls.accept(conn).await.unwrap()).await.unwrap();
        let mut count = 0;
        while let Some(Ok(Message::Text(raw))) = ws.next().await {
            let req: V = serde_json::from_str(&raw).unwrap();
            let p = &req["params"];
            let method = req["method"].as_str().unwrap();
            let result = match method {
                "hello" => json!("hello"),
                "getAccount" => {
                    json!({"uuid":ACCOUNT,"role":if mode=="readonly" {"READONLY"}else{"USER"},"primarySocialId":"social-id"})
                }
                "findAll" if p[0] == INBOX => {
                    assert_eq!(p[1], json!({"_id":"n-1","user":ACCOUNT}));
                    json!([{"_id":"n-1","_class":INBOX,"user":if mode=="foreign" {OTHER}else{ACCOUNT},"objectClass":"chunter:class:ChatMessage","objectId":"message"}])
                }
                "findAll" => {
                    assert_eq!(p[0], "chunter:class:ChatMessage");
                    assert_eq!(p[1]["_id"], "message");
                    json!({"value":[{"_id":"message","_class":"chunter:class:ChatMessage","space":"room","attachedTo":"room","attachedToClass":"chunter:class:Channel"}]})
                }
                "tx" => {
                    count += 1;
                    let tx = &p[0];
                    assert_eq!(tx["attachedTo"], "message");
                    assert_eq!(tx["modifiedBy"], "social-id");
                    assert_eq!(tx["collection"], "replies");
                    assert_eq!(tx["objectClass"], "chunter:class:ThreadMessage");
                    let doc: V =
                        serde_json::from_str(tx["attributes"]["message"].as_str().unwrap())
                            .unwrap();
                    assert_eq!(doc["content"][0]["content"][0]["text"], "Hello <world>");
                    if mode == "failure" {
                        json!({"success":false})
                    } else {
                        json!({})
                    }
                }
                other => panic!("unexpected method {other}"),
            };
            let response =
                json!({"id":req["id"],"result":result,"binary":false,"useCompression":false});
            ws.send(Message::Text(response.to_string().into()))
                .await
                .unwrap();
            if method == "tx"
                || (mode == "readonly" && method == "getAccount")
                || (mode == "foreign" && method == "findAll")
            {
                break;
            }
        }
        count
    });
    let reply = client()
        .post(format!("{base}/v1/reply"))
        .bearer_auth(token())
        .json(&json!({"notificationId":"n-1","text":"Hello <world>"}))
        .send()
        .await
        .unwrap();
    assert_eq!(reply.status(), expected, "{mode}");
    assert_eq!(upstream.await.unwrap(), usize::from(expected != 403));
}
#[tokio::test]
async fn authenticated_reply_resolves_live_destination_and_rejects_denied_or_failed_writes() {
    for (mode, status) in [
        ("ok", 200),
        ("readonly", 403),
        ("foreign", 403),
        ("failure", 502),
    ] {
        reply_case(mode, status).await;
    }
}
