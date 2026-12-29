// SPDX-License-Identifier: EPL-2.0
//! Hocuspocus 2.15.2 multiplexed messages (lib0 variable-length integers).
use huly_rpc::{Error, MAX, Result};
pub enum Frame<'a> {
    Auth(&'a [u8]),
    Step1(&'a [u8]),
    Step2(&'a [u8]),
    Update(&'a [u8]),
    Awareness(&'a [u8]),
    Other(u32, &'a [u8]),
}
fn var(mut v: u32, b: &mut Vec<u8>) {
    while v > 127 {
        b.push((v as u8 & 127) | 128);
        v >>= 7
    }
    b.push(v as u8)
}
fn put(bytes: &[u8], b: &mut Vec<u8>) {
    var(bytes.len() as u32, b);
    b.extend_from_slice(bytes)
}
fn take(data: &mut &[u8]) -> Result<u32> {
    let mut number = 0;
    for shift in (0..=28).step_by(7) {
        let (&v, rest) = data.split_first().ok_or(Error::Protocol)?;
        if shift == 28 && v > 15 {
            return Err(Error::Size);
        }
        *data = rest;
        number |= u32::from(v & 127) << shift;
        if v < 128 {
            return Ok(number);
        }
    }
    Err(Error::Protocol)
}
fn part<'a>(data: &mut &'a [u8]) -> Result<&'a [u8]> {
    let size = take(data)? as usize;
    let (a, b) = data.split_at_checked(size).ok_or(Error::Protocol)?;
    *data = b;
    Ok(a)
}
pub fn encode(name: &str, msg: Frame<'_>) -> Vec<u8> {
    let mut result = vec![];
    put(name.as_bytes(), &mut result);
    match msg {
        Frame::Auth(token) => {
            result.extend([2, 0]);
            put(token, &mut result)
        }
        Frame::Step1(v) => {
            result.extend([0, 0]);
            put(v, &mut result)
        }
        Frame::Step2(v) => {
            result.extend([0, 1]);
            put(v, &mut result)
        }
        Frame::Update(v) => {
            result.extend([0, 2]);
            put(v, &mut result)
        }
        Frame::Awareness(v) => {
            result.push(1);
            put(v, &mut result)
        }
        Frame::Other(code, raw) => {
            var(code, &mut result);
            result.extend_from_slice(raw)
        }
    };
    result
}
pub fn parse<'a>(name: &str, mut data: &'a [u8]) -> Result<Frame<'a>> {
    if data.len() > MAX {
        return Err(Error::Size);
    }
    if part(&mut data)? != name.as_bytes() {
        return Err(Error::Protocol);
    }
    let bytes_type = take(&mut data)?;
    let msg = match bytes_type {
        0 | 4 => match take(&mut data)? {
            0 => Frame::Step1(part(&mut data)?),
            1 => Frame::Step2(part(&mut data)?),
            2 => Frame::Update(part(&mut data)?),
            _ => return Err(Error::Protocol),
        },
        1 => Frame::Awareness(part(&mut data)?),
        2 if data.first() == Some(&0) => {
            take(&mut data)?;
            Frame::Auth(part(&mut data)?)
        }
        2 => {
            let mut check = data;
            if !matches!(take(&mut check)?, 1 | 2) {
                return Err(Error::Protocol);
            }
            part(&mut check)?;
            if !check.is_empty() {
                return Err(Error::Protocol);
            }
            return Ok(Frame::Other(2, data));
        }
        3 | 7 if data.is_empty() => return Ok(Frame::Other(bytes_type, data)),
        8 if matches!(data, [0] | [1]) => return Ok(Frame::Other(8, data)),
        5 => {
            let mut check = data;
            part(&mut check)?;
            if !check.is_empty() {
                return Err(Error::Protocol);
            }
            return Ok(Frame::Other(5, data));
        }
        _ => return Err(Error::Protocol),
    };
    if !data.is_empty() {
        return Err(Error::Protocol);
    }
    Ok(msg)
}
pub fn auth_response(mut raw: &[u8]) -> Result<bool> {
    if take(&mut raw)? != 2 {
        return Err(Error::Unauthorized);
    }
    let access = part(&mut raw)?;
    match access {
        b"read-write" => Ok(true),
        b"readonly" => Ok(false),
        _ => Err(Error::Protocol),
    }
}
