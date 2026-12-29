// SPDX-License-Identifier: EPL-2.0
//! A bounded request actor. Only reads may be replayed by this layer.
use super::*;
use futures_util::{SinkExt, StreamExt, future::BoxFuture};
use std::sync::Arc;
use std::time::{SystemTime, UNIX_EPOCH};
use tokio::{
    sync::{broadcast, mpsc, oneshot, watch},
    time::{Duration, Instant, sleep_until, timeout},
};
use tokio_tungstenite::tungstenite::Message;
use url::Url;
use uuid::Uuid;
pub type Resolve = Arc<dyn Fn() -> BoxFuture<'static, Result<(Url, SecretToken)>> + Send + Sync>;
#[derive(Clone, Copy, Debug, PartialEq)]
pub enum State {
    Disconnected,
    Connecting,
    Handshaking,
    Syncing,
    Active,
    BackoffReconnecting,
}
struct Request {
    method: String,
    params: V,
    reply: oneshot::Sender<Result<V>>,
}
fn replay(method: &str) -> bool {
    matches!(
        method,
        "getAccount" | "loadModel" | "getDomainHash" | "loadDocs" | "searchFulltext" | "findAll"
    )
}
fn backoff(round: u32, random: u32) -> Duration {
    let cap = 500.0 * 1.8f64.powi(round.min(8) as i32);
    let millis = 500.0 + (cap.min(30000.0) - 500.0) * (f64::from(random) / f64::from(u32::MAX));
    Duration::from_millis(millis as u64)
}
#[derive(Clone)]
pub struct Client {
    session: String,
    commands: mpsc::Sender<Request>,
    status: watch::Receiver<State>,
    events: broadcast::Sender<V>,
    network: watch::Sender<u64>,
    background: watch::Sender<bool>,
}
impl Client {
    pub fn run(net: Network, resolve: Resolve) -> Self {
        let (commands, rx) = mpsc::channel(64);
        let (changes, status) = watch::channel(State::Disconnected);
        let (events, _) = broadcast::channel(256);
        let (network, iface) = watch::channel(0);
        let (background, mode) = watch::channel(false);
        let session = Uuid::new_v4().to_string();
        let actor = Actor {
            net,
            resolve,
            rx,
            changes,
            iface,
            mode,
            events: events.clone(),
            session: session.clone(),
            next: 0,
            retry: None,
        };
        tokio::spawn(actor.run());
        Self {
            session,
            commands,
            status,
            events,
            network,
            background,
        }
    }
    pub fn session_id(&self) -> &str {
        &self.session
    }
    pub fn state(&self) -> State {
        *self.status.borrow()
    }
    pub fn subscribe(&self) -> broadcast::Receiver<V> {
        self.events.subscribe()
    }
    pub fn changed(&self, interface: u64) {
        self.network.send_replace(interface);
    }
    pub fn background(&self, enabled: bool) {
        self.background.send_replace(enabled);
    }
    pub async fn call(&self, method: &str, params: V) -> Result<V> {
        if !params.is_array()
            || !(replay(method)
                || matches!(method, "tx" | "loadChunk" | "closeChunk" | "domainRequest"))
        {
            return Err(Error::Protocol);
        }
        let (reply, answer) = oneshot::channel();
        self.commands
            .try_send(Request {
                method: method.into(),
                params,
                reply,
            })
            .map_err(|_| Error::Resync)?;
        timeout(Duration::from_secs(45), answer)
            .await
            .map_err(|_| Error::Timeout)?
            .map_err(|_| Error::Network)?
    }
}
struct Actor {
    net: Network,
    resolve: Resolve,
    rx: mpsc::Receiver<Request>,
    changes: watch::Sender<State>,
    iface: watch::Receiver<u64>,
    mode: watch::Receiver<bool>,
    events: broadcast::Sender<V>,
    session: String,
    next: i64,
    retry: Option<Request>,
}
async fn read(ws: &mut Socket) -> Result<Message> {
    loop {
        match ws.next().await {
            Some(Ok(msg @ Message::Text(_))) | Some(Ok(msg @ Message::Binary(_))) => {
                return Ok(msg);
            }
            Some(Ok(Message::Ping(_) | Message::Pong(_))) => {
                ws.flush().await.map_err(|_| Error::Network)?;
            }
            _ => return Err(Error::Network),
        }
    }
}
async fn send(ws: &mut Socket, m: Message) -> Result<()> {
    timeout(Duration::from_secs(5), ws.send(m))
        .await
        .map_err(|_| Error::Timeout)?
        .map_err(|_| Error::Network)
}
async fn handshake(ws: &mut Socket) -> Result<Codec> {
    send(ws, Message::text(Codec::hello().to_string())).await?;
    let m = timeout(Duration::from_secs(5), read(ws))
        .await
        .map_err(|_| Error::Timeout)??;
    let v = Codec::default().decode(&m.into_data())?;
    if !v["error"].is_null() {
        return Err(Error::Unauthorized);
    }
    Codec::negotiate(&v)
}
impl Actor {
    fn state(&self, s: State) {
        self.changes.send_replace(s);
    }
    async fn connect(&self) -> Result<(Socket, Codec)> {
        self.state(State::Connecting);
        let (base, secret) = (self.resolve)().await?;
        let mut url = path(base, &[secret.expose()])?;
        url.query_pairs_mut()
            .append_pair("sessionId", &self.session);
        let mut ws = self.net.socket(url).await?;
        self.state(State::Handshaking);
        let codec = handshake(&mut ws).await?;
        Ok((ws, codec))
    }
    async fn run(mut self) {
        let mut round = 0;
        while !self.rx.is_closed() {
            let session = tokio::select! {
             s=self.connect()=>s,
             _=self.changes.closed()=>break
            };
            let error = match session {
                Ok((mut ws, codec)) => {
                    self.state(State::Syncing);
                    let start = Instant::now();
                    let result = self.serve(&mut ws, codec).await;
                    if start.elapsed() > Duration::from_secs(30) {
                        round = 0
                    }
                    match result {
                        Ok(()) => break,
                        Err(e) => e,
                    }
                }
                Err(e) => e,
            };
            if error == Error::Unauthorized {
                if let Some(r) = self.retry.take() {
                    let _ = r.reply.send(Err(Error::Unauthorized));
                }
                while let Ok(r) = self.rx.try_recv() {
                    let _ = r.reply.send(Err(Error::Unauthorized));
                }
            }
            self.state(State::BackoffReconnecting);
            let delay = backoff(round, Uuid::new_v4().as_u128() as u32);
            round = round.saturating_add(1);
            tokio::select! {_=tokio::time::sleep(delay)=>{},_=self.iface.changed()=>round=0,_=self.changes.closed()=>break}
        }
        self.state(State::Disconnected);
    }
    async fn serve(&mut self, ws: &mut Socket, codec: Codec) -> Result<()> {
        self.state(State::Active);
        let mut watchdog = Watchdog::new(*self.mode.borrow());
        loop {
            let request = if let Some(r) = self.retry.take() {
                r
            } else {
                tokio::select! {
                 request=self.rx.recv()=>match request{Some(r)=>r,None=>return Ok(())},
                 message=read(ws)=>{self.route(ws,codec,message?,&mut watchdog).await?;continue},
                 _=self.iface.changed()=>{watchdog.ping(ws,true).await?;continue},
                 _=self.mode.changed()=>{watchdog.mode(*self.mode.borrow());continue},
                 _=sleep_until(watchdog.next)=>{watchdog.ping(ws,false).await?;continue}
                }
            };
            if request.reply.is_closed() {
                continue;
            }
            let response = timeout(
                Duration::from_secs(30),
                self.exchange(ws, codec, &request, &mut watchdog),
            )
            .await
            .unwrap_or(Err(Error::Timeout));
            let reconnect = matches!(
                response,
                Err(Error::Network
                    | Error::Timeout
                    | Error::Unauthorized
                    | Error::Resync
                    | Error::Protocol)
            );
            if reconnect && replay(&request.method) {
                self.retry = Some(request)
            } else {
                let _ = request.reply.send(response);
            }
            if reconnect {
                return Err(Error::Resync);
            }
        }
    }
    async fn route(
        &self,
        ws: &mut Socket,
        codec: Codec,
        message: Message,
        watchdog: &mut Watchdog,
    ) -> Result<Option<V>> {
        let bytes = message.into_data();
        if bytes == b"pong"[..] {
            watchdog.received();
            return Ok(None);
        }
        if bytes == b"ping"[..] {
            send(ws, Message::text("ping")).await?;
            return Ok(None);
        }
        let frame = codec.decode(&bytes)?;
        if frame["result"] == "ping" {
            send(ws, Message::text("ping")).await?;
            return Ok(None);
        }
        if frame["id"].is_null() || frame["id"] == "#tx" {
            let _ = self.events.send(frame["result"].clone());
            return Ok(None);
        }
        Ok(Some(frame))
    }
    async fn exchange(
        &mut self,
        ws: &mut Socket,
        codec: Codec,
        request: &Request,
        watchdog: &mut Watchdog,
    ) -> Result<V> {
        self.next = self.next.checked_add(1).ok_or(Error::Resync)?;
        let time = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map_err(|_| Error::Protocol)?
            .as_millis() as u64;
        let frame = json!({"method":request.method,"params":request.params,"meta":{},"id":self.next,"time":time});
        let message = if codec.binary {
            Message::binary(codec.encode(&frame)?)
        } else {
            Message::text(frame.to_string())
        };
        send(ws, message).await?;
        let mut chunks = Chunks::default();
        loop {
            let msg = tokio::select! {
             msg=read(ws)=>msg?,
             _=self.iface.changed()=>{watchdog.ping(ws,true).await?;continue},
             _=sleep_until(watchdog.next)=>{watchdog.ping(ws,false).await?;continue}
            };
            if let Some(v) = self.route(ws, codec, msg, watchdog).await? {
                if v["id"] != self.next {
                    return Err(Error::Protocol);
                }
                if !v["error"].is_null() {
                    return Err(if v["error"]["code"] == "platform:status:Unauthorized" {
                        Error::Unauthorized
                    } else {
                        Error::Rejected
                    });
                }
                if let Some(mut result) = chunks.push(v)? {
                    if request.method == "findAll" {
                        crate::find::restore(&request.params, &mut result)?;
                    }
                    return Ok(result);
                }
            }
        }
    }
}
struct Watchdog {
    background: bool,
    pending: bool,
    next: Instant,
}
impl Watchdog {
    fn new(background: bool) -> Self {
        let mut me = Self {
            background,
            pending: false,
            next: Instant::now(),
        };
        me.received();
        me
    }
    fn received(&mut self) {
        self.pending = false;
        self.next = Instant::now() + Duration::from_secs(if self.background { 45 } else { 15 });
    }
    fn mode(&mut self, bg: bool) {
        self.background = bg;
        if !self.pending {
            self.received()
        }
    }
    async fn ping(&mut self, ws: &mut Socket, probe: bool) -> Result<()> {
        if self.pending && !probe {
            return Err(Error::Timeout);
        }
        send(ws, Message::text("ping")).await?;
        self.pending = true;
        self.next = Instant::now() + Duration::from_millis(if probe { 2500 } else { 5000 });
        Ok(())
    }
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn replay_and_backoff_limits() {
        assert!(!replay("tx"));
        assert!(!replay("closeChunk"));
        assert!(replay("findAll"));
        assert_eq!(backoff(0, 0).as_millis(), 500);
        assert_eq!(backoff(u32::MAX, u32::MAX).as_secs(), 30)
    }
}
