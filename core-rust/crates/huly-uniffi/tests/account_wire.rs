// SPDX-License-Identifier: EPL-2.0
//! Exercise the synchronous Android entry points over HTTPS using captured account request bodies.
#[path = "support/tls.rs"]
mod tls;

use huly_uniffi::{BridgeError, Server};
use serde_json::{Value, json};
use std::{sync::Arc, time::Duration};
use tokio::{
    io::{AsyncBufReadExt, AsyncReadExt, AsyncWriteExt, BufReader},
    net::{TcpListener, TcpStream},
    runtime::{Builder, Runtime},
    task::JoinHandle,
};
use tokio_rustls::server::TlsStream;

struct Request {
    line: String,
    authorization: Vec<String>,
    body: Value,
}

async fn exchange(socket: TlsStream<TcpStream>, status: &str, reply: &Value) -> Request {
    let mut stream = BufReader::new(socket);
    let mut line = String::new();
    stream.read_line(&mut line).await.unwrap();
    let mut length = None;
    let mut authorization = Vec::new();
    loop {
        let mut header = String::new();
        assert!(stream.read_line(&mut header).await.unwrap() > 0);
        if header == "\r\n" {
            break;
        }
        let (key, value) = header.split_once(':').unwrap();
        match key.to_ascii_lowercase().as_str() {
            "authorization" => authorization.push(value.trim().to_owned()),
            "content-length" => {
                let count: usize = value.trim().parse().unwrap();
                assert!(count <= 65536 && length.replace(count).is_none());
            }
            "transfer-encoding" => panic!("expected fixed-length JSON"),
            _ => {}
        }
    }
    let mut bytes = vec![0; length.unwrap_or(0)];
    stream.read_exact(&mut bytes).await.unwrap();
    let body = if bytes.is_empty() {
        Value::Null
    } else {
        serde_json::from_slice(&bytes).unwrap()
    };
    let payload = reply.to_string();
    let response = format!(
        "HTTP/1.1 {status}\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{payload}",
        payload.len()
    );
    stream.write_all(response.as_bytes()).await.unwrap();
    stream.flush().await.unwrap();
    Request {
        line: line.trim().to_owned(),
        authorization,
        body,
    }
}

struct Peer {
    runtime: Runtime,
    task: JoinHandle<Vec<Request>>,
    server: Arc<Server>,
}

impl Peer {
    fn start(prefix: &str, replies: Vec<(&'static str, Value)>) -> Self {
        let (root, tls) = tls::certificates();
        let runtime = Builder::new_multi_thread()
            .worker_threads(1)
            .enable_all()
            .build()
            .unwrap();
        let listener = runtime.block_on(TcpListener::bind("127.0.0.1:0")).unwrap();
        let base = format!("https://{}/{prefix}", listener.local_addr().unwrap());
        let discovery = (
            "200 OK",
            json!({"VERSION":"0.7.426","ACCOUNTS_URL":"account"}),
        );
        let task = runtime.spawn(async move {
            let mut seen = Vec::new();
            for (status, value) in std::iter::once(discovery).chain(replies) {
                let (client, _) = listener.accept().await.unwrap();
                let stream = tls.accept(client).await.unwrap();
                seen.push(exchange(stream, status, &value).await);
            }
            seen
        });
        let server = Server::discover(base.clone(), "{}".into(), Some(root), None).unwrap();
        assert_eq!(server.origin(), format!("{base}/"));
        assert_eq!(server.accounts_url().unwrap(), format!("{base}/account"));
        assert!(!server.front_certificate().is_empty());
        Self {
            runtime,
            task,
            server,
        }
    }

    fn finish(self, prefix: &str) -> Vec<Request> {
        let mut seen = self.runtime.block_on(async {
            tokio::time::timeout(Duration::from_secs(10), self.task)
                .await
                .unwrap()
                .unwrap()
        });
        let probe = seen.remove(0);
        assert_eq!(probe.line, format!("GET /{prefix}/config.json HTTP/1.1"));
        assert!(probe.body.is_null() && probe.authorization.is_empty());
        for call in &seen {
            assert_eq!(call.line, format!("POST /{prefix}/account HTTP/1.1"));
        }
        seen
    }
}

#[test]
fn captured_account_requests_through_the_android_bridge() {
    let requests: Vec<Value> = serde_json::from_str(include_str!(
        "../../../../protocol-fixtures/golden/http.json"
    ))
    .unwrap();
    let requests: Vec<_> = requests
        .into_iter()
        .filter(|r| r["path"] == "/account")
        .collect();
    assert_eq!(requests.len(), 13);
    let spaces = json!([
        {"name":"Atlas","uuid":"u1","url":"alpha","mode":"old","status":{"mode":"active"}},
        {"name":"Studio","uuid":"u2","url":"beta","mode":"creating"}
    ]);
    let replies = requests
        .iter()
        .map(|r| {
            let result = if r["data"]["method"] == "getUserWorkspaces" {
                spaces.clone()
            } else {
                json!({"accepted":true})
            };
            ("200 OK", json!({"result":result}))
        })
        .collect();
    let peer = Peer::start("lab/one", replies);
    for frame in &requests {
        let wire = &frame["data"];
        let method = wire["method"].as_str().unwrap();
        let mut params = wire["params"].clone();
        if method == "selectWorkspace" {
            params = json!({"workspaceUrl":params["workspaceUrl"]});
        }
        // Even if a caller supplies an account credential, public methods must not send it.
        let reply = peer
            .server
            .call(
                method.into(),
                params.to_string(),
                Some("session-one".into()),
            )
            .unwrap();
        let body: Value = serde_json::from_str(&reply).unwrap();
        if method == "getUserWorkspaces" {
            assert_eq!(
                body,
                json!([
                    {"name":"Atlas","uuid":"u1","url":"alpha","mode":"active"},
                    {"name":"Studio","uuid":"u2","url":"beta","mode":"creating"}
                ])
            );
        } else {
            assert_eq!(body, json!({"accepted":true}));
        }
    }
    let seen = peer.finish("lab/one");
    assert_eq!(seen.len(), requests.len());
    for (call, frame) in seen.iter().zip(&requests) {
        assert_eq!(call.body, frame["data"]);
        if frame["authenticated"].as_bool().unwrap() {
            assert_eq!(call.authorization, ["Bearer session-one"]);
        } else {
            assert!(call.authorization.is_empty());
        }
    }
}

#[test]
fn interleaved_servers_keep_separate_routes_and_credentials() {
    let reply = |id: &str| {
        vec![
            (
                "200 OK",
                json!({"result":[{"uuid":"same","url":"team","name":id}]})
            );
            2
        ]
    };
    let a = Peer::start("a", reply("first"));
    let b = Peer::start("b", reply("second"));
    for _ in 0..2 {
        for (peer, name) in [(&a, "first"), (&b, "second")] {
            let body = peer
                .server
                .call("getUserWorkspaces".into(), "{}".into(), Some(name.into()))
                .unwrap();
            assert_eq!(
                serde_json::from_str::<Value>(&body).unwrap()[0]["name"],
                name
            );
        }
    }
    for (server, prefix, name) in [(a, "a", "first"), (b, "b", "second")] {
        let seen = server.finish(prefix);
        assert_eq!(seen.len(), 2);
        for call in seen {
            assert_eq!(call.authorization, [format!("Bearer {name}")]);
        }
    }
}

#[test]
fn failed_workspace_lookups_remain_distinguishable() {
    let peer = Peer::start(
        "tenant",
        vec![
            ("401 Unauthorized", json!({})),
            (
                "200 OK",
                json!({"error":{"code":"platform:status:Unauthorized"}}),
            ),
            ("503 Service Unavailable", json!({})),
            (
                "200 OK",
                json!({"error":{"code":"platform:status:Forbidden"}}),
            ),
            ("200 OK", json!({"result":[null]})),
        ],
    );
    let list = |token| {
        peer.server
            .call("getUserWorkspaces".into(), "{}".into(), token)
    };
    assert!(matches!(list(None), Err(BridgeError::Credential)));
    let authenticated = || list(Some("isolated".into()));
    assert!(matches!(authenticated(), Err(BridgeError::Credential)));
    assert!(matches!(authenticated(), Err(BridgeError::Credential)));
    assert!(matches!(authenticated(), Err(BridgeError::Network)));
    assert!(matches!(authenticated(), Err(BridgeError::Rejected)));
    assert!(matches!(authenticated(), Err(BridgeError::Protocol)));
    let seen = peer.finish("tenant");
    assert_eq!(seen.len(), 5);
    for call in seen {
        assert_eq!(call.authorization, ["Bearer isolated"]);
        assert_eq!(call.body, json!({"method":"getUserWorkspaces","params":{}}));
    }
}

#[test]
fn busy_account_stops_retries_without_blocking_another_server() {
    let busy = Peer::start(
        "slow",
        vec![
            ("502 Bad Gateway", json!({})),
            ("503 Service Unavailable", json!({})),
            ("522 Connection Timed Out", json!({})),
        ],
    );
    let ok = Peer::start("available", vec![("200 OK", json!({"result":[]}))]);
    let url = busy.server.accounts_url().unwrap();
    let list = |peer: &Peer| {
        peer.server
            .call("getUserWorkspaces".into(), "{}".into(), Some("test".into()))
    };
    for _ in 0..3 {
        assert!(matches!(list(&busy), Err(BridgeError::Network)));
    }
    assert!((1..=30).contains(&huly_uniffi::service_retry_seconds(url)));
    assert_eq!(
        huly_uniffi::service_retry_seconds(ok.server.accounts_url().unwrap()),
        0
    );
    assert!(matches!(list(&busy), Err(BridgeError::Network)));
    assert_eq!(list(&ok).unwrap(), "[]");
    assert_eq!(busy.finish("slow").len(), 3);
    assert_eq!(ok.finish("available").len(), 1);
}
