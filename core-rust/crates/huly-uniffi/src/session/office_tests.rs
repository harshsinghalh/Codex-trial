// SPDX-License-Identifier: EPL-2.0
//! Two native clients, real TLS WebSockets and a loopback-only transactor/Pulse peer.
//! The peer implements only the requests exercised here. No LiveKit grant is issued.
use super::*;
use futures_util::{SinkExt, StreamExt};
use std::sync::atomic::{AtomicBool, Ordering};
use tokio::net::{TcpListener, TcpStream};
use tokio_rustls::{TlsAcceptor, server::TlsStream};
use tokio_tungstenite::{WebSocketStream, accept_async, tungstenite::Message};
use url::Url;

type Socket = WebSocketStream<TlsStream<TcpStream>>;

#[path = "../../tests/support/tls.rs"]
mod tls;

async fn accept(listener: &TcpListener, tls: &TlsAcceptor) -> Socket {
    let (tcp, _) = listener.accept().await.unwrap();
    tcp.set_nodelay(true).unwrap();
    accept_async(tls.accept(tcp).await.unwrap()).await.unwrap()
}
fn url(listener: &TcpListener) -> Url {
    format!("wss://{}/", listener.local_addr().unwrap())
        .parse()
        .unwrap()
}
#[derive(Clone)]
struct World {
    host: Arc<Mutex<String>>,
    active: Arc<AtomicBool>,
    events: broadcast::Sender<V>,
    records: Arc<Mutex<HashMap<String, String>>>,
}

impl World {
    fn result(&self, me: &str, req: &V) -> V {
        let account = format!("{me}-uuid");
        match req["method"].as_str().unwrap() {
            "hello" => json!("hello"),
            "getAccount" => json!({"uuid":account,"role":"USER","primarySocialId":me}),
            "findAll" => {
                let query = &req["params"][1];
                let people=["host","visitor"].map(|id|json!({"_id":id,"_class":"contact:class:Person","name":id,
                    "personUuid":format!("{id}-uuid"),"contact:mixin:Employee":{"active":id=="host"||self.active.load(Ordering::SeqCst)}}));
                let docs = match req["params"][0].as_str().unwrap() {
                    "contact:class:Person" => people.to_vec(),
                    "love:class:Room" => vec![
                        json!({"_class":"love:class:Room","_id":"blue","name":"Blue","type":0,"width":4,"access":1}),
                    ],
                    "love:class:ParticipantInfo" => vec![
                        json!({"_class":"love:class:ParticipantInfo","_id":"row","person":"host","room":"blue",
                        "account":"host-uuid","sessionId":*self.host.lock().unwrap()}),
                    ],
                    other => panic!("unexpected class {other}"),
                };
                V::Array(
                    docs.into_iter()
                        .filter(|row| query.as_object().unwrap().iter().all(|(k, v)| row[k] == *v))
                        .collect(),
                )
            }
            other => panic!("unexpected rpc {other}"),
        }
    }
    async fn transactor(&self, me: &str, mut socket: Socket) {
        while let Some(Ok(msg)) = socket.next().await {
            let req: V = serde_json::from_slice(&msg.into_data()).unwrap();
            let result = self.result(me, &req);
            let reply =
                json!({"id":req["id"],"result":result,"binary":false,"useCompression":false});
            socket.send(Message::text(reply.to_string())).await.unwrap();
        }
    }
    fn process(&self, req: &V, prefixes: &mut Vec<String>) -> V {
        let key = req["key"].as_str().unwrap();
        let mut records = self.records.lock().unwrap();
        match req["type"].as_str().unwrap() {
            "sub" => prefixes.push(key.into()),
            "list" => {
                return V::Array(
                    records
                        .iter()
                        .filter(|(k, _)| k.starts_with(key))
                        .map(|(k, v)| json!({"key":k,"data":v,"ttl":4}))
                        .collect(),
                );
            }
            "put" => {
                let value = req["data"].as_str().unwrap();
                records.insert(key.into(), value.into());
                self.events
                    .send(json!({"message":"Set","key":key,"value":value}))
                    .unwrap();
            }
            "delete" => {
                records.remove(key);
                self.events
                    .send(json!({"message":"Del","key":key}))
                    .unwrap();
            }
            other => panic!("unexpected pulse command {other}"),
        }
        V::Null
    }
    async fn pulse(&self, mut socket: Socket) {
        let mut events = self.events.subscribe();
        let mut prefixes = Vec::new();
        loop {
            let reply = tokio::select! {
                message=socket.next()=>{
                    let Some(Ok(message))=message else{break};
                    let req:V=serde_json::from_slice(&message.into_data()).unwrap();
                    json!({"correlation":req["correlation"],"result":self.process(&req,&mut prefixes)})
                },
                event=events.recv()=>{
                    let event=event.unwrap();
                    if !prefixes.iter().any(|p|event["key"].as_str().unwrap().starts_with(p)){continue;}
                    event
                }
            };
            socket.send(Message::text(reply.to_string())).await.unwrap();
        }
    }
    async fn connect(
        &self,
        rt: Arc<Runtime>,
        network: Network,
        tls: TlsAcceptor,
        me: &'static str,
    ) -> Session {
        let rpc = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let pulse = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let transactor = url(&rpc);
        let origin = url(&pulse);
        let server = Backend::from_config(
            origin.clone(),
            json!({"PULSE_URL":origin.as_str(),"ACCOUNTS_URL":origin.as_str(),
            "LOVE_ENDPOINT":"https://local.invalid/","LIVEKIT_WS":origin.as_str()}),
            &json!({}),
            network.clone(),
        )
        .unwrap();
        let worker = self.clone();
        let acceptor = tls.clone();
        tokio::spawn(async move {
            worker.transactor(me, accept(&rpc, &acceptor).await).await;
        });
        let service = self.clone();
        tokio::spawn(async move {
            service.pulse(accept(&pulse, &tls).await).await;
        });
        let client = Client::run(
            network,
            Arc::new(move || {
                let base = transactor.clone();
                Box::pin(async move { Ok((base, SecretToken::new(me.into())?)) })
            }),
        );
        if me == "host" {
            *self.host.lock().unwrap() = client.session_id().to_owned();
        }
        Session {
            cache_account: Default::default(),
            workspace: "tenant".into(),
            server: "local".into(),
            runtime: rt,
            backend: server,
            selected: Arc::new(Mutex::new(SecretToken::new(me.into()).unwrap())),
            feed: Mutex::new(client.subscribe()),
            client,
        }
    }
}

fn until(lobby: &OfficeLobby, ready: impl Fn(&OfficeBoard) -> bool) -> OfficeBoard {
    for _ in 0..12 {
        let board = lobby.step(None).unwrap();
        if ready(&board) {
            return board;
        }
    }
    panic!("timed out waiting for a lobby event")
}

#[test]
fn two_clients_knock_cancel_invite_and_revoke_over_tls() {
    let rt = runtime().unwrap();
    let (ca, tls) = tls::certificates();
    let network = Network::new(Some(&ca), None).unwrap();
    let world = World {
        host: Default::default(),
        active: Arc::new(true.into()),
        records: Default::default(),
        events: broadcast::channel(32).0,
    };
    let host = rt.block_on(world.connect(rt.clone(), network.clone(), tls.clone(), "host"));
    let visitor = rt.block_on(world.connect(rt.clone(), network, tls, "visitor"));
    let host = host
        .office_lobby("host-uuid".into(), Some("blue".into()))
        .unwrap()
        .unwrap();
    let visitor = visitor
        .office_lobby("visitor-uuid".into(), None)
        .unwrap()
        .unwrap();
    let knock = || {
        Some(OfficeAction::Knock {
            room: "blue".into(),
        })
    };
    let outgoing = visitor.step(knock()).unwrap().outgoing.unwrap();
    let first = until(&host, |board| board.incoming.is_some())
        .incoming
        .unwrap();
    assert_eq!(first.person, "visitor");
    visitor
        .step(Some(OfficeAction::Cancel { id: outgoing.id }))
        .unwrap();
    until(&host, |board| board.incoming.is_none());
    assert!(world.records.lock().unwrap().is_empty());
    visitor.step(knock()).unwrap();
    let second = until(&host, |board| board.incoming.is_some())
        .incoming
        .unwrap();
    assert_ne!(first.id, second.id);
    let approve = |id| Some(OfficeAction::Answer { id, accept: true });
    assert!(host.step(approve(first.id)).unwrap().notice.is_some());
    host.step(approve(second.id)).unwrap();
    let entry = until(&visitor, |board| board.admission.is_some())
        .admission
        .unwrap();
    assert_eq!(decode(&entry.room_json()).unwrap()["_id"], "blue");
    until(&host, |board| board.incoming.is_none());
    let invite = || {
        Some(OfficeAction::Invite {
            person: "visitor".into(),
        })
    };
    host.step(invite()).unwrap();
    let request = until(&visitor, |b| b.incoming.is_some()).incoming.unwrap();
    assert!(request.invitation);
    assert!(
        visitor
            .step(approve(request.id))
            .unwrap()
            .admission
            .is_some()
    );
    let done = until(&host, |b| b.outgoing.is_none());
    assert_eq!(done.notice.as_deref(), Some("Invitation accepted"));
    until(&visitor, |board| board.incoming.is_none());
    host.step(invite()).unwrap();
    let old = until(&visitor, |b| b.incoming.is_some()).incoming.unwrap();
    world.active.store(false, Ordering::SeqCst);
    let result = visitor.step(approve(old.id)).unwrap();
    assert!(result.notice.is_some() && result.admission.is_none());
    host.leave();
    visitor.leave();
    assert!(world.records.lock().unwrap().is_empty());
}
