// SPDX-License-Identifier: EPL-2.0
//! Envelope encryption uses an ephemeral X25519 sender key, HKDF-SHA256 and AES-256-GCM.
//! The recipient and workspace context are bound to the envelope.
pub mod mobile;
use aes_gcm::{
    Aes256Gcm, KeyInit, Nonce,
    aead::{Aead, OsRng, Payload, rand_core::RngCore},
};
use hkdf::Hkdf;
use sha2::Sha256;
use x25519_dalek::{PublicKey, StaticSecret};
use zeroize::Zeroizing;
#[derive(Debug, thiserror::Error)]
#[error("key material or encrypted message rejected")]
pub struct Error;
pub struct DatabaseKey(Zeroizing<[u8; 32]>);
impl DatabaseKey {
    pub fn new(seed: &[u8], partition: &str) -> Result<Self, Error> {
        if seed.len() != 32 || partition.is_empty() {
            return Err(Error);
        }
        let mut key = Zeroizing::new([0u8; 32]);
        Hkdf::<Sha256>::new(Some(b"huly.android.sqlcipher.v1"), seed)
            .expand(partition.as_bytes(), key.as_mut())
            .map_err(|_| Error)?;
        Ok(Self(key))
    }
    pub fn bytes(&self) -> &[u8; 32] {
        &self.0
    }
}
fn cipher(private: &StaticSecret, public: &PublicKey, context: &[u8]) -> Result<Aes256Gcm, Error> {
    let shared = private.diffie_hellman(public);
    if context.is_empty() || !shared.was_contributory() {
        return Err(Error);
    }
    let mut key = Zeroizing::new([0; 32]);
    Hkdf::<Sha256>::new(Some(b"huly.android.push.v1"), shared.as_bytes())
        .expand(context, key.as_mut())
        .map_err(|_| Error)?;
    Aes256Gcm::new_from_slice(key.as_ref()).map_err(|_| Error)
}
pub struct InboxKey(StaticSecret);
impl InboxKey {
    pub fn generate() -> Self {
        Self(StaticSecret::random_from_rng(OsRng))
    }
    pub fn restore(secret: [u8; 32]) -> Self {
        Self(StaticSecret::from(secret))
    }
    pub fn secret(&self) -> Zeroizing<[u8; 32]> {
        Zeroizing::new(self.0.to_bytes())
    }
    pub fn address(&self) -> [u8; 32] {
        PublicKey::from(&self.0).to_bytes()
    }
    pub fn open(&self, frame: &[u8], context: &[u8]) -> Result<Zeroizing<Vec<u8>>, Error> {
        if frame.len() < 61 || frame.len() > 65536 || frame[0] != 1 {
            return Err(Error);
        }
        let sender = PublicKey::from(<[u8; 32]>::try_from(&frame[1..33]).map_err(|_| Error)?);
        let data = cipher(&self.0, &sender, context)?
            .decrypt(
                Nonce::from_slice(&frame[33..45]),
                Payload {
                    msg: &frame[45..],
                    aad: context,
                },
            )
            .map_err(|_| Error)?;
        Ok(Zeroizing::new(data))
    }
}
pub fn seal(recipient: [u8; 32], context: &[u8], data: &[u8]) -> Result<Vec<u8>, Error> {
    if data.len() > 65536 - 61 {
        return Err(Error);
    }
    let sender = InboxKey::generate();
    let mut nonce = [0u8; 12];
    OsRng.fill_bytes(&mut nonce);
    let encrypted = cipher(&sender.0, &PublicKey::from(recipient), context)?
        .encrypt(
            Nonce::from_slice(&nonce),
            Payload {
                msg: data,
                aad: context,
            },
        )
        .map_err(|_| Error)?;
    let mut output = vec![1];
    output.extend(sender.address());
    output.extend(nonce);
    output.extend(encrypted);
    Ok(output)
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn envelope_binding() {
        let a = InboxKey::generate();
        let b = InboxKey::restore(*a.secret());
        let mut frame = seal(a.address(), b"a", b"message").unwrap();
        assert_eq!(&**b.open(&frame, b"a").unwrap(), b"message");
        assert!(a.open(&frame, b"b").is_err());
        assert!(InboxKey::generate().open(&frame, b"a").is_err());
        for i in 0..frame.len() {
            assert!(a.open(&frame[..i], b"a").is_err())
        }
        frame[46] ^= 1;
        assert!(a.open(&frame, b"a").is_err());
    }
    #[test]
    fn isolated_storage() {
        let first = DatabaseKey::new(&[8; 32], "one").unwrap();
        let other = DatabaseKey::new(&[8; 32], "two").unwrap();
        assert_ne!(first.bytes(), other.bytes());
        assert!(DatabaseKey::new(&[8; 16], "one").is_err())
    }
}
