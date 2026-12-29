// SPDX-License-Identifier: EPL-2.0
mod find;
mod session;
mod snappy_js;
pub use session::*;
mod pressure;
pub use pressure::retry_seconds;
mod transport;
pub use transport::*;
mod pack;
use serde_json::{Value as V, json};
use snap::raw::{Decoder, Encoder, decompress_len};
use std::collections::BTreeMap;
pub const MAX: usize = 16 << 20;
#[derive(Debug, thiserror::Error, PartialEq)]
pub enum Error {
    #[error("invalid RPC frame")]
    Protocol,
    #[error("frame or buffer limit exceeded")]
    Size,
    #[error("invalid endpoint")]
    Endpoint,
    #[error("connection lost")]
    Network,
    #[error("server refused operation")]
    Rejected,
    #[error("authorization required")]
    Unauthorized,
    #[error("session requires a new snapshot")]
    Resync,
    #[error("deadline exceeded")]
    Timeout,
}
pub type Result<T> = std::result::Result<T, Error>;
#[derive(Default, Clone, Copy, Debug)]
pub struct Codec {
    binary: bool,
    compression: bool,
}
impl Codec {
    pub fn hello() -> V {
        json!({"method":"hello","params":[],"id":-1,"binary":true,"compression":true})
    }
    pub fn negotiate(resp: &V) -> Result<Self> {
        if resp["result"] != "hello" || resp["id"] != -1 {
            return Err(Error::Protocol);
        }
        Ok(Self {
            binary: resp["binary"].as_bool().ok_or(Error::Protocol)?,
            compression: resp["useCompression"].as_bool().unwrap_or(false),
        })
    }
    pub fn encode(self, v: &V) -> Result<Vec<u8>> {
        let body = if self.binary {
            pack::encode(v)?
        } else {
            serde_json::to_vec(v).map_err(|_| Error::Protocol)?
        };
        if body.len() > MAX {
            return Err(Error::Size);
        }
        Ok(body)
    }
    pub fn decode(self, data: &[u8]) -> Result<V> {
        if data.len() > MAX {
            return Err(Error::Size);
        }
        let plain;
        let data = if self.compression {
            if decompress_len(data).map_err(|_| Error::Protocol)? > MAX {
                return Err(Error::Size);
            }
            plain = Decoder::new()
                .decompress_vec(data)
                .map_err(|_| Error::Protocol)?;
            &plain[..]
        } else {
            data
        };
        if self.binary {
            pack::decode(data)
        } else {
            serde_json::from_slice(data).map_err(|_| Error::Protocol)
        }
    }
    pub fn compress(bytes: &[u8]) -> Result<Vec<u8>> {
        if bytes.len() > MAX {
            return Err(Error::Size);
        }
        if bytes.len() >= 15 {
            return Ok(snappy_js::compress(bytes));
        }
        Self::compress_block(bytes)
    }
    /// Standard raw Snappy for endpoints that do not require snappyjs tokenization.
    pub fn compress_block(bytes: &[u8]) -> Result<Vec<u8>> {
        if bytes.len() > MAX {
            return Err(Error::Size);
        }
        Encoder::new()
            .compress_vec(bytes)
            .map_err(|_| Error::Protocol)
    }
}
#[derive(Default)]
pub struct Chunks {
    parts: BTreeMap<u64, V>,
    size: usize,
}
impl Chunks {
    pub fn push(&mut self, frame: V) -> Result<Option<V>> {
        let result = frame.get("result").ok_or(Error::Protocol)?;
        if frame["chunk"].is_null() {
            return Ok(Some(result.clone()));
        }
        let index = frame["chunk"]["index"].as_u64().ok_or(Error::Protocol)?;
        let done = frame["chunk"]["final"].as_bool().ok_or(Error::Protocol)?;
        self.size += result.to_string().len();
        if self.size > MAX || self.parts.len() >= 1024 {
            return Err(Error::Size);
        }
        if self.parts.insert(index, result.clone()).is_some() {
            return Err(Error::Protocol);
        }
        if !done {
            return Ok(None);
        }
        let mut rows = vec![];
        let mut total = json!(-1);
        let mut lookup = V::Null;
        for v in self.parts.values() {
            let data = v
                .as_array()
                .or_else(|| v["value"].as_array())
                .ok_or(Error::Protocol)?;
            rows.extend_from_slice(data);
            if v["total"].as_i64().is_some_and(|x| x != 0) {
                total = v["total"].clone()
            }
            if !v["lookupMap"].is_null() {
                lookup = v["lookupMap"].clone()
            }
        }
        self.parts.clear();
        self.size = 0;
        Ok(Some(
            json!({"dataType":"TotalArray","value":rows,"total":total,"lookupMap":lookup}),
        ))
    }
}
