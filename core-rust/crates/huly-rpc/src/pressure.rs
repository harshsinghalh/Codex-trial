// SPDX-License-Identifier: EPL-2.0
//! Share temporary overload state across short-lived clients, never credentials or requests.
use super::{Error, Result};
use sha2::{Digest, Sha256};
use std::{
    collections::HashMap,
    sync::{LazyLock, Mutex},
    time::{Duration, Instant},
};
use url::Url;

const WINDOW: Duration = Duration::from_secs(60);
const CAPACITY: usize = 128;
type Key = [u8; 32];
static ROUTES: LazyLock<Mutex<HashMap<Key, State>>> = LazyLock::new(Default::default);

fn key(url: &Url) -> Key {
    let mut hash = Sha256::new();
    hash.update(url.origin().ascii_serialization());
    // WebSocket paths may contain a rotating token. HTTP services can share a reverse proxy.
    if url.scheme() == "https" {
        hash.update(url.path());
    }
    hash.finalize().into()
}

struct State {
    failures: u8,
    last: Instant,
    until: Option<Instant>,
    probing: bool,
}
impl State {
    fn pause(&self, now: Instant) -> u32 {
        self.until.map_or(0, |end| {
            let left = end.saturating_duration_since(now);
            left.as_secs() as u32 + u32::from(left.subsec_nanos() != 0)
        })
    }
}

pub fn retry_seconds(url: &Url) -> u32 {
    ROUTES
        .lock()
        .unwrap_or_else(|e| e.into_inner())
        .get(&key(url))
        .map_or(0, |s| s.pause(Instant::now()))
}

// No lock is held while a request runs. If a half-open request is cancelled, allow another probe.
pub(crate) struct Attempt {
    key: Key,
    probe: bool,
}
impl Attempt {
    pub(crate) fn begin(url: &Url) -> Result<Self> {
        Self::at(key(url), Instant::now())
    }
    fn at(key: Key, now: Instant) -> Result<Self> {
        let mut routes = ROUTES.lock().unwrap_or_else(|e| e.into_inner());
        let mut probe = false;
        if let Some(state) = routes.get_mut(&key) {
            if state.pause(now) > 0 || state.probing {
                return Err(Error::Network);
            }
            if state.until.is_some() {
                state.probing = true;
                probe = true;
            }
        }
        Ok(Self { key, probe })
    }
    pub(crate) fn response(self, status: u16, after: Option<&str>) -> Result<()> {
        self.finish(status, after, Instant::now())
    }
    fn finish(mut self, status: u16, after: Option<&str>, now: Instant) -> Result<()> {
        let mut routes = ROUTES.lock().unwrap_or_else(|e| e.into_inner());
        let probe = std::mem::take(&mut self.probe);
        let overload = matches!(status, 429 | 502 | 503 | 504 | 522 | 524);
        // A late reply from before the break may neither clear nor extend the pause.
        if !probe && routes.get(&self.key).is_some_and(|s| s.until.is_some()) {
            return if overload {
                Err(Error::Network)
            } else {
                Ok(())
            };
        }
        if !overload {
            routes.remove(&self.key);
            return Ok(());
        }
        if routes.len() >= CAPACITY && !routes.contains_key(&self.key) {
            if let Some(oldest) = routes
                .iter()
                .filter(|(_, v)| !v.probing)
                .min_by_key(|(_, v)| v.last)
                .map(|(k, _)| *k)
            {
                routes.remove(&oldest);
            } else {
                return Err(Error::Network);
            }
        }
        let state = routes.entry(self.key).or_insert(State {
            failures: 0,
            last: now,
            until: None,
            probing: false,
        });
        if !probe && now.saturating_duration_since(state.last) > WINDOW {
            state.failures = 0;
        }
        state.failures = state.failures.saturating_add(1);
        state.last = now;
        state.probing = false;
        let seconds = after
            .and_then(|v| v.trim().parse::<u64>().ok())
            .filter(|n| *n > 0);
        if probe || status == 429 || state.failures >= 3 || seconds.is_some() {
            let wait = seconds.unwrap_or(30).clamp(1, 300);
            state.until = Some(now + Duration::from_secs(wait));
        }
        Err(Error::Network)
    }
}
impl Drop for Attempt {
    fn drop(&mut self) {
        if !self.probe {
            return;
        }
        if let Some(s) = ROUTES
            .lock()
            .unwrap_or_else(|e| e.into_inner())
            .get_mut(&self.key)
        {
            s.probing = false;
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    fn route(s: &str) -> Key {
        key(&Url::parse(s).unwrap())
    }
    #[test]
    fn isolated_and_no_bearer_paths() {
        assert_ne!(
            route("https://proxy.invalid/a"),
            route("https://proxy.invalid/b")
        );
        assert_ne!(
            route("https://proxy.invalid/a"),
            route("https://proxy.invalid:9443/a")
        );
        assert_eq!(
            route("wss://proxy.invalid/one"),
            route("wss://proxy.invalid/two")
        );
        assert_eq!(
            route("https://proxy.invalid/a?q=1"),
            route("https://proxy.invalid/a?q=2")
        );
    }
    #[test]
    fn one_probe_after_break_even_when_a_reply_arrives_late() {
        let k = route("https://overload.invalid/api");
        let t = Instant::now();
        let late = Attempt::at(k, t).unwrap();
        for status in [502, 503, 522] {
            assert_eq!(
                Attempt::at(k, t).unwrap().finish(status, None, t),
                Err(Error::Network)
            );
        }
        late.finish(200, None, t).unwrap();
        assert!(Attempt::at(k, t + Duration::from_secs(29)).is_err());
        let later = t + Duration::from_secs(30);
        let attempt = Attempt::at(k, later).unwrap();
        assert!(Attempt::at(k, later).is_err());
        drop(attempt);
        Attempt::at(k, later)
            .unwrap()
            .finish(200, None, later)
            .unwrap();
        assert!(!Attempt::at(k, later).unwrap().probe);
    }
    #[test]
    fn retry_after_cap_and_sparse_failures() {
        let k = route("https://throttled.invalid/config.json");
        let mut t = Instant::now();
        for _ in 0..4 {
            assert!(Attempt::at(k, t).unwrap().finish(503, None, t).is_err());
            t += Duration::from_secs(61);
        }
        assert!(
            Attempt::at(k, t)
                .unwrap()
                .finish(429, Some("99999"), t)
                .is_err()
        );
        assert!(Attempt::at(k, t + Duration::from_secs(299)).is_err());
        t += Duration::from_secs(300);
        assert!(
            Attempt::at(k, t)
                .unwrap()
                .finish(503, Some("4"), t)
                .is_err()
        );
        assert!(Attempt::at(k, t + Duration::from_secs(3)).is_err());
        t += Duration::from_secs(4);
        Attempt::at(k, t).unwrap().finish(401, None, t).unwrap();
        assert!(!Attempt::at(k, t).unwrap().probe);
    }
}
