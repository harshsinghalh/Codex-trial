// SPDX-License-Identifier: MIT
//! Deterministic capture encoder for comparison with snappyjs 0.7.0.
//! Adapted from snappyjs, copyright (c) 2016 Zhipeng Jia, MIT.
//! See THIRD_PARTY/snappyjs-LICENSE. The client sends uncompressed requests.
fn literal(dst: &mut Vec<u8>, bytes: &[u8]) {
    let n = bytes.len();
    if n == 0 {
        return;
    }
    let len = (n - 1) as u16;
    if n <= 60 {
        dst.push((len << 2) as u8)
    } else if n < 256 {
        dst.extend([240, len as u8])
    } else {
        dst.push(244);
        dst.extend(len.to_le_bytes())
    }
    dst.extend_from_slice(bytes)
}
fn reference(dst: &mut Vec<u8>, distance: usize, mut count: usize) {
    while count > 0 {
        let size = match count {
            68.. => 64,
            65..=67 => 60,
            _ => count,
        };
        if size < 12 && distance < 2048 {
            dst.extend([
                1 | ((size - 4) << 2) as u8 | ((distance >> 8) << 5) as u8,
                distance as u8,
            ])
        } else {
            dst.push(2 | ((size - 1) << 2) as u8);
            dst.extend((distance as u16).to_le_bytes())
        }
        count -= size
    }
}
fn fragment(dst: &mut Vec<u8>, src: &[u8]) {
    if src.len() < 15 {
        return literal(dst, src);
    }
    let bits = src.len().ilog2().min(14);
    let mut slots = vec![0u16; 1 << bits];
    let slot = |index: usize| {
        let word = i32::from_le_bytes([src[index], src[index + 1], src[index + 2], src[index + 3]]);
        // ECMAScript multiplies as a Number before the unsigned right shift.
        let product = (f64::from(word) * f64::from(0x1e35a7bd_i32)) as i64;
        ((product as u32) >> (32 - bits)) as usize
    };
    let mut previous = |i: usize| std::mem::replace(&mut slots[slot(i)], i as u16) as usize;
    let same = |a: usize, b: usize| src[a..a + 4] == src[b..b + 4];
    let last = src.len() - 15;
    let mut next = 1;
    let mut plain = 0;
    'blocks: while next <= last {
        let mut skip = 32;
        let mut from = loop {
            if next > last {
                break 'blocks;
            }
            let a = previous(next);
            if same(a, next) {
                break a;
            }
            next += skip >> 5;
            skip += 1;
        };
        literal(dst, &src[plain..next]);
        loop {
            let length = 4 + src[next + 4..]
                .iter()
                .zip(&src[from + 4..])
                .take_while(|(a, b)| a == b)
                .count();
            reference(dst, next - from, length);
            next += length;
            plain = next;
            if next >= last {
                break 'blocks;
            }
            previous(next - 1);
            from = previous(next);
            if !same(from, next) {
                next += 1;
                break;
            }
        }
    }
    literal(dst, &src[plain..])
}
pub fn compress(bytes: &[u8]) -> Vec<u8> {
    let mut size = bytes.len();
    let mut dst = Vec::with_capacity(size + 8);
    while size >= 128 {
        dst.push(size as u8 | 128);
        size >>= 7
    }
    dst.push(size as u8);
    for block in bytes.chunks(65536) {
        fragment(&mut dst, block)
    }
    dst
}
