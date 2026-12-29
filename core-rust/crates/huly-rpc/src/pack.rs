// SPDX-License-Identifier: EPL-2.0
//! Bounded decoder for the Huly RPCHandler's msgpackr records and string bundles.
use super::{Error, MAX, Result};
use serde_json::{Map, Value as V, json};
use std::collections::HashMap;
use std::sync::Arc;
struct Reader<'a> {
    bytes: &'a [u8],
    pos: usize,
    end: usize,
    remaining: usize,
    records: HashMap<u8, Arc<Vec<String>>>,
    strings: [Vec<u16>; 2],
    offset: [usize; 2],
}
pub fn decode(bytes: &[u8]) -> Result<V> {
    if bytes.len() > MAX {
        return Err(Error::Size);
    }
    let mut r = Reader {
        bytes,
        pos: 0,
        end: bytes.len(),
        remaining: MAX * 2,
        records: HashMap::new(),
        strings: Default::default(),
        offset: [0; 2],
    };
    let v = r.next(0)?;
    if r.pos != r.end || r.offset != [r.strings[0].len(), r.strings[1].len()] {
        return Err(Error::Protocol);
    }
    Ok(v)
}
impl<'a> Reader<'a> {
    fn budget(&mut self, n: usize) -> Result<()> {
        self.remaining = self.remaining.checked_sub(n).ok_or(Error::Size)?;
        Ok(())
    }
    fn take(&mut self, n: usize) -> Result<&'a [u8]> {
        let end = self
            .pos
            .checked_add(n)
            .filter(|i| *i <= self.end)
            .ok_or(Error::Protocol)?;
        let slice = &self.bytes[self.pos..end];
        self.pos = end;
        Ok(slice)
    }
    fn byte(&mut self) -> Result<u8> {
        Ok(self.take(1)?[0])
    }
    fn number(&mut self, n: usize) -> Result<u64> {
        Ok(self.take(n)?.iter().fold(0, |a, b| a << 8 | u64::from(*b)))
    }
    fn string(&mut self, tag: u8) -> Result<&'a str> {
        let size = match tag {
            0xa0..=0xbf => usize::from(tag & 31),
            0xd9..=0xdb => self.number(1 << (tag - 0xd9))? as usize,
            _ => return Err(Error::Protocol),
        };
        self.budget(size)?;
        std::str::from_utf8(self.take(size)?).map_err(|_| Error::Protocol)
    }
    fn bundle(&mut self, depth: u8) -> Result<V> {
        if self.byte()? != 0x62 || self.end != self.bytes.len() {
            return Err(Error::Protocol);
        }
        let pos = self.pos;
        let size = self.number(4)? as usize;
        let resume = self.pos;
        self.pos = pos
            .checked_add(size)
            .filter(|p| *p >= resume && *p < self.end)
            .ok_or(Error::Protocol)?;
        let end = self.pos;
        for i in 0..2 {
            let tag = self.byte()?;
            self.strings[i] = self.string(tag)?.encode_utf16().collect()
        }
        if self.pos != self.end {
            return Err(Error::Protocol);
        }
        self.pos = resume;
        self.end = end;
        self.next(depth + 1)
    }
    fn bundled(&mut self, depth: u8) -> Result<V> {
        let len = self.next(depth + 1)?.as_i64().ok_or(Error::Protocol)?;
        let idx = usize::from(len > 0);
        let start = self.offset[idx];
        let n = usize::try_from(len.unsigned_abs()).map_err(|_| Error::Size)?;
        let end = start.checked_add(n).ok_or(Error::Size)?;
        let slice = self.strings[idx].get(start..end).ok_or(Error::Protocol)?;
        self.offset[idx] = end;
        Ok(V::String(
            String::from_utf16(slice).map_err(|_| Error::Protocol)?,
        ))
    }
    fn record(&mut self, id: u8, depth: u8) -> Result<V> {
        let fields = self.records.get(&id).ok_or(Error::Protocol)?.clone();
        let mut map = Map::new();
        for key in fields.iter() {
            self.budget(key.len())?;
            if map.insert(key.clone(), self.next(depth + 1)?).is_some() {
                return Err(Error::Protocol);
            }
        }
        Ok(V::Object(map))
    }
    fn next(&mut self, depth: u8) -> Result<V> {
        if depth > 64 {
            return Err(Error::Size);
        }
        self.budget(64)?;
        let tag = self.byte()?;
        match tag {
            0x40..=0x7f if self.records.contains_key(&tag) => self.record(tag, depth),
            0..=0x7f => Ok(json!(tag)),
            0xe0..=0xff => Ok(json!(tag as i8)),
            0x80..=0x8f | 0xde | 0xdf => {
                let count = if tag < 0x90 {
                    u64::from(tag & 15)
                } else {
                    self.number(2 << (tag - 0xde))?
                };
                let mut map = Map::new();
                for _ in 0..count {
                    let V::String(key) = self.next(depth + 1)? else {
                        return Err(Error::Protocol);
                    };
                    if map.insert(key, self.next(depth + 1)?).is_some() {
                        return Err(Error::Protocol);
                    }
                }
                Ok(V::Object(map))
            }
            0x90..=0x9f | 0xdc | 0xdd => {
                let count = if tag < 0xa0 {
                    u64::from(tag & 15)
                } else {
                    self.number(2 << (tag - 0xdc))?
                };
                let mut values = vec![];
                for _ in 0..count {
                    values.push(self.next(depth + 1)?)
                }
                Ok(V::Array(values))
            }
            0xa0..=0xbf | 0xd9..=0xdb => Ok(V::String(self.string(tag)?.into())),
            0xc0 => Ok(V::Null),
            0xc1 => self.bundled(depth),
            0xc2 => Ok(V::Bool(false)),
            0xc3 => Ok(V::Bool(true)),
            0xca | 0xcb => {
                let n = if tag == 0xca {
                    f32::from_bits(self.number(4)? as u32) as f64
                } else {
                    f64::from_bits(self.number(8)?)
                };
                if !n.is_finite() {
                    return Err(Error::Protocol);
                }
                if n.fract() == 0.0 && n.abs() <= 9007199254740991.0 {
                    Ok(json!(n as i64))
                } else {
                    Ok(json!(n))
                }
            }
            0xcc..=0xcf => Ok(json!(self.number(1 << (tag - 0xcc))?)),
            0xd0..=0xd3 => {
                let n = 1 << (tag - 0xd0);
                let shift = 64 - 8 * n;
                Ok(json!((self.number(n)? as i64) << shift >> shift))
            }
            0xd4 => {
                let extension = self.byte()?;
                let key = self.byte()?;
                if extension == 0 && key == 0 {
                    return Ok(V::Null);
                }
                if extension != 0x72 || !(64..=127).contains(&key) {
                    return Err(Error::Protocol);
                }
                let V::Array(fields) = self.next(depth + 1)? else {
                    return Err(Error::Protocol);
                };
                let names = fields
                    .into_iter()
                    .map(|f| match f {
                        V::String(s) => Ok(s),
                        _ => Err(Error::Protocol),
                    })
                    .collect::<Result<Vec<_>>>()?;
                self.records.insert(key, Arc::new(names));
                self.record(key, depth)
            }
            0xd6 => self.bundle(depth),
            _ => Err(Error::Protocol),
        }
    }
}

// RPCHandler uses records. Plain MessagePack maps become JavaScript Map and
// 64-bit integers become bigint, neither of which is the account client contract.
fn count(bytes: &mut Vec<u8>, n: usize) -> Result<()> {
    if n < 16 {
        bytes.push(0x90 | n as u8)
    } else if let Ok(len) = u16::try_from(n) {
        bytes.push(0xdc);
        bytes.extend(len.to_be_bytes())
    } else {
        bytes.push(0xdd);
        bytes.extend(u32::try_from(n).map_err(|_| Error::Size)?.to_be_bytes())
    }
    Ok(())
}

#[derive(Default)]
struct Encoder {
    data: Vec<u8>,
    keys: Vec<Vec<String>>,
    slot: usize,
    strings: [String; 2],
    bundle: Option<usize>,
    units: usize,
}
pub fn encode(value: &V) -> Result<Vec<u8>> {
    let mut encoder = Encoder::default();
    encoder.write(value, 0)?;
    if let Some(pos) = encoder.bundle {
        let offset = u32::try_from(encoder.data.len() - pos).map_err(|_| Error::Size)?;
        encoder.data[pos..pos + 4].copy_from_slice(&offset.to_be_bytes());
        for s in encoder.strings {
            rmp_serde::encode::write(&mut encoder.data, &s).map_err(|_| Error::Protocol)?
        }
    }
    Ok(encoder.data)
}
impl Encoder {
    fn number(&mut self, n: &serde_json::Number) -> Result<()> {
        let value = n.as_f64().ok_or(Error::Protocol)?;
        if value.abs() > 9007199254740991.0 {
            return Err(Error::Size);
        }
        if let Some(small @ 64..=127) = n.as_u64() {
            self.data.extend([0xcc, small as u8])
        } else if value > f64::from(u32::MAX) || value < f64::from(i32::MIN) {
            self.data.push(0xcb);
            self.data.extend(value.to_be_bytes())
        } else {
            rmp_serde::encode::write(&mut self.data, n).map_err(|_| Error::Protocol)?
        }
        Ok(())
    }
    fn string(&mut self, s: &str) -> Result<()> {
        let len = s.encode_utf16().count();
        if !(4..4096).contains(&len) || self.units + len > 0x5500 {
            return rmp_serde::encode::write(&mut self.data, s).map_err(|_| Error::Protocol);
        }
        if self.bundle.is_none() {
            self.data.extend([0xd6, 0x62]);
            self.bundle = Some(self.data.len());
            self.data.extend([0; 4]);
        }
        self.units += len;
        self.strings[usize::from(s.is_ascii())].push_str(s);
        self.data.push(0xc1);
        let sign = if s.is_ascii() { 1 } else { -1 };
        self.number(&serde_json::Number::from(sign * len as i64))
    }
    fn write(&mut self, v: &V, depth: u8) -> Result<()> {
        if depth >= 63 || self.data.len() > MAX {
            return Err(Error::Size);
        }
        match v {
            V::Object(map) => {
                if let Some(id) = self.keys.iter().position(|k| k.iter().eq(map.keys())) {
                    self.data.push(0x40 + id as u8);
                } else {
                    let id = self.slot;
                    self.slot = (id + 1) % 64;
                    let fields = map.keys().cloned().collect();
                    if self.keys.len() == id {
                        self.keys.push(fields)
                    } else {
                        self.keys[id] = fields
                    }
                    self.data.extend([0xd4, 0x72, 0x40 + id as u8]);
                    count(&mut self.data, map.len())?;
                    for k in map.keys() {
                        self.string(k)?
                    }
                }
                for field in map.values() {
                    self.write(field, depth + 1)?
                }
            }
            V::Array(items) => {
                count(&mut self.data, items.len())?;
                for item in items {
                    self.write(item, depth + 1)?
                }
            }
            V::String(s) => self.string(s)?,
            V::Number(n) => self.number(n)?,
            _ => rmp_serde::encode::write(&mut self.data, v).map_err(|_| Error::Protocol)?,
        }
        Ok(())
    }
}
