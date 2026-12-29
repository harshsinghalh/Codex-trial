// SPDX-License-Identifier: EPL-2.0
//! Generate a private, short-lived test CA and a leaf for the loopback interface.
use std::{fs, process::Command, sync::Arc};
use tokio_rustls::{TlsAcceptor, rustls::ServerConfig};

pub fn certificates() -> (String, TlsAcceptor) {
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path();
    for args in [
        "req -x509 -newkey ec -pkeyopt ec_paramgen_curve:P-256 -nodes -days 1 -subj /CN=LoopbackCA -addext basicConstraints=critical,CA:TRUE -keyout ca.key -out ca.pem",
        "req -new -newkey ec -pkeyopt ec_paramgen_curve:P-256 -nodes -subj /CN=localhost -keyout leaf.key -out leaf.csr",
        "x509 -req -in leaf.csr -CA ca.pem -CAkey ca.key -CAcreateserial -days 1 -extfile extensions -out leaf.pem",
    ] {
        fs::write(
            path.join("extensions"),
            "subjectAltName=IP:127.0.0.1\nbasicConstraints=CA:FALSE\nextendedKeyUsage=serverAuth\n",
        )
        .unwrap();
        let output = Command::new("openssl")
            .current_dir(path)
            .args(args.split_whitespace())
            .output()
            .unwrap();
        assert!(
            output.status.success(),
            "{}",
            String::from_utf8_lossy(&output.stderr)
        );
    }
    let root = fs::read_to_string(path.join("ca.pem")).unwrap();
    let leaf = fs::read(path.join("leaf.pem")).unwrap();
    let key = fs::read(path.join("leaf.key")).unwrap();
    let config = ServerConfig::builder_with_provider(Arc::new(
        tokio_rustls::rustls::crypto::aws_lc_rs::default_provider(),
    ))
    .with_safe_default_protocol_versions()
    .unwrap()
    .with_no_client_auth()
    .with_single_cert(
        rustls_pemfile::certs(&mut leaf.as_slice())
            .collect::<std::io::Result<_>>()
            .unwrap(),
        rustls_pemfile::private_key(&mut key.as_slice())
            .unwrap()
            .unwrap(),
    )
    .unwrap();
    (root, TlsAcceptor::from(Arc::new(config)))
}
