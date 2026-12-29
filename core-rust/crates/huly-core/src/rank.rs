// SPDX-License-Identifier: EPL-2.0
//! Base-36 LexoRank buckets, including arbitrary precision fractional gaps.
use super::{Error, Result};
const MAX: u64 = 36u64.pow(6) - 1;
const DIGITS: &[u8] = b"0123456789abcdefghijklmnopqrstuvwxyz";
fn decode(text: &str) -> Result<(u8, Vec<u8>)> {
    let s = text.as_bytes();
    if s.len() < 9 || s.len() > 1024 || s[0] < b'0' || s[0] > b'2' || s[1] != b'|' || s[8] != b':' {
        return Err(Error::Input);
    }
    let mut n = Vec::with_capacity(s.len() - 3);
    for c in s[2..8].iter().chain(s[9..].iter()) {
        n.push(DIGITS.iter().position(|a| a == c).ok_or(Error::Input)? as u8)
    }
    if n.len() > 6 && (n.ends_with(&[0]) || n[..6] == [35; 6]) {
        return Err(Error::Input);
    }
    Ok((s[0], n))
}
fn encode(bucket: u8, mut n: Vec<u8>) -> String {
    while n.len() > 6 && n.ends_with(&[0]) {
        n.pop();
    }
    let mut out = String::from(bucket as char);
    out.push('|');
    for (i, x) in n.into_iter().enumerate() {
        out.push(DIGITS[x as usize] as char);
        if i == 5 {
            out.push(':')
        }
    }
    out
}
fn whole(mut n: u64) -> Vec<u8> {
    let mut out = vec![0; 6];
    for d in out.iter_mut().rev() {
        *d = (n % 36) as u8;
        n /= 36
    }
    out
}
fn midpoint(mut a: Vec<u8>, mut b: Vec<u8>) -> Result<Vec<u8>> {
    let len = a.len().max(b.len());
    a.resize(len, 0);
    b.resize(len, 0);
    if a >= b {
        return Err(Error::Input);
    }
    let mut digits = vec![0; len];
    let mut carry = 0;
    for i in (0..len).rev() {
        let d = a[i] + b[i] + carry;
        digits[i] = d % 36;
        carry = d / 36;
    }
    for d in &mut digits {
        let sum = carry * 36 + *d;
        *d = sum / 2;
        carry = sum % 2
    }
    if digits == a {
        digits.push(18)
    }
    if digits.len() > 1021 {
        return Err(Error::Input);
    }
    Ok(digits)
}
pub fn rank_between(prev: Option<&str>, next: Option<&str>) -> Result<String> {
    let left = prev
        .filter(|s| !s.trim().is_empty())
        .map(decode)
        .transpose()?;
    let right = next
        .filter(|s| !s.trim().is_empty())
        .map(decode)
        .transpose()?;
    let (bucket, rank) = match (left, right) {
        (None, None) => (b'0', whole(MAX / 2)),
        (Some((a, l)), Some((b, r))) => {
            if a != b {
                return Err(Error::Input);
            }
            (a, midpoint(l, r)?)
        }
        (Some((b, l)), None) => {
            let base = value(&l) + u64::from(l.len() > 6);
            (
                b,
                if base == 0 {
                    whole(36u64.pow(5))
                } else if base + 8 < MAX {
                    whole(base + 8)
                } else {
                    midpoint(l, whole(MAX))?
                },
            )
        }
        (None, Some((b, r))) => {
            let base = value(&r);
            (
                b,
                if base == MAX {
                    whole(34 * 36u64.pow(5))
                } else if base > 8 {
                    whole(base - 8)
                } else {
                    midpoint(whole(0), r)?
                },
            )
        }
    };
    Ok(encode(bucket, rank))
}
fn value(d: &[u8]) -> u64 {
    d[..6].iter().fold(0, |x, i| x * 36 + u64::from(*i))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn place(before: &str, after: &str) -> Option<String> {
        rank_between(Some(before), Some(after)).ok()
    }
    #[test]
    fn edges() {
        for (a, b, want) in [
            ("", "", "0|hzzzzz:"),
            ("0|hzzzzz:", "", "0|i00007:"),
            ("", "0|hzzzzz:", "0|hzzzzr:"),
            ("0|000000:", "", "0|100000:"),
            ("", "1|zzzzzz:", "1|y00000:"),
            ("", "0|000001:", "0|000000:i"),
            ("0|hzzzzr:i", "", "0|i00000:"),
            ("0|000001:", "0|000002:", "0|000001:i"),
        ] {
            assert_eq!(place(a, b).as_deref(), Some(want));
        }
    }
    #[test]
    fn invalid() {
        for (a, b) in [
            ("", "0|000000:"),
            ("0|zzzzzz:", ""),
            ("0|000001:", "0|000001:"),
            ("", "junk"),
            ("0|hzzzzz:", "1|i00007:"),
            ("0|000001:", "0|000000:"),
            ("2|0000ñ0:", ""),
            ("0|zzzzzz:r", ""),
        ] {
            assert_eq!(place(a, b), None);
        }
    }
    #[test]
    fn repeated_inserts() {
        let mut state = 101u32;
        let mut rows: Vec<String> = Vec::new();
        for _ in 0..10000 {
            state = state.wrapping_mul(1664525).wrapping_add(1013904223);
            let pos = state as usize % (rows.len() + 1);
            let left = rows
                .get(pos.wrapping_sub(1))
                .map(String::as_str)
                .unwrap_or("");
            let right = rows.get(pos).map(String::as_str).unwrap_or("");
            let key = place(left, right).unwrap();
            assert!(left < key.as_str() && (right.is_empty() || key.as_str() < right));
            rows.insert(pos, key);
        }
        assert!(rows.windows(2).all(|w| w[0] < w[1]));
    }
}
