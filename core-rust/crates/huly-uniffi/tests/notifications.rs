// SPDX-License-Identifier: EPL-2.0
use huly_crypto::mobile;
use huly_uniffi::Engine;
use serde_json::{Value, json};
#[test]
fn recipient_is_durable_scoped_and_revocable() {
    let dir = tempfile::tempdir().unwrap();
    let open = || {
        Engine::open(
            dir.path().join("workspace").display().to_string(),
            "https://front.invalid".into(),
            "person".into(),
            "team".into(),
            vec![8; 32],
        )
        .unwrap()
    };
    let registration: Value =
        serde_json::from_str(&open().notification_registration().unwrap()).unwrap();
    let to = mobile::address(registration["publicKey"].as_str().unwrap()).unwrap();
    let clear =
        json!({"id":"note","title":"Update","body":"नमस्ते","link":"workbench/test/inbox/note"})
            .to_string();
    let frame = |ws| {
        mobile::encrypt(to, ws, "person", clear.as_bytes())
            .unwrap()
            .to_string()
    };
    let db = open();
    assert_eq!(db.open_notification(frame("team")).unwrap(), clear);
    assert!(db.open_notification(frame("other")).is_err());
    assert!(db.forget_notifications("wrong device".into()).is_err());
    db.forget_notifications(registration["device"].as_str().unwrap().to_owned())
        .unwrap();
    assert!(db.open_notification(frame("team")).is_err());
    assert_ne!(
        registration.to_string(),
        db.notification_registration().unwrap()
    );
    assert!(db.open_notification(frame("team")).is_err());
}
