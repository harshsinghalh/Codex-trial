// SPDX-License-Identifier: EPL-2.0
use huly_uniffi::{BridgeError, Engine, Observer, TextEdit};
use std::sync::{Arc, Mutex};
type Events = Arc<Mutex<Vec<String>>>;
struct Capture(Events);
impl Observer for Capture {
    fn changed(&self, _: u64, patches: String) {
        self.0.lock().unwrap().push(patches)
    }
}
#[test]
fn callback_and_durable_editor() {
    let dir = tempfile::tempdir().unwrap();
    let file = dir.path().join("engine");
    let open = || {
        Engine::open(
            file.display().to_string(),
            "https://test.invalid/".into(),
            "me".into(),
            "team".into(),
            vec![8; 32],
        )
        .unwrap()
    };
    let engine = open();
    let received = Events::default();
    engine
        .follow(
            1,
            "test:class:Doc".into(),
            "{}".into(),
            "{}".into(),
            Box::new(Capture(received.clone())),
        )
        .unwrap();
    engine
        .merge_page(r#"[{"_id":"doc","_class":"test:class:Doc","title":"Draft"}]"#.into())
        .unwrap();
    assert!(received.lock().unwrap()[0].contains("Added"));
    engine.unfollow(1).unwrap();
    let insert = || TextEdit {
        path: vec![],
        start: 0,
        end: 0,
        text: "नमस्ते 👋".into(),
    };
    let key = "doc%content";
    engine
        .edit_text(key.into(), 0, "content".into(), insert())
        .unwrap();
    assert!(matches!(
        engine.edit_text(key.into(), 0, "content".into(), insert()),
        Err(BridgeError::Conflict)
    ));
    drop(engine);
    let reopened = open();
    let page = reopened
        .editor_snapshot(key.into(), "content".into())
        .unwrap();
    assert_eq!(page.head, 1);
    assert!(page.tree.contains("नमस्ते 👋"));
}

#[test]
fn model_replay_updates_existing_subscriptions_and_survives_offline_reopen() {
    let dir = tempfile::tempdir().unwrap();
    let open = || {
        Engine::open(
            dir.path().join("cache").display().to_string(),
            "https://test.invalid/".into(),
            "account".into(),
            "workspace".into(),
            vec![9; 32],
        )
        .unwrap()
    };
    let engine = open();
    let events = Events::default();
    let class = "notification:class:InboxNotification";
    engine.merge_page(r#"[{"_id":"notice","_class":"notification:class:ActivityInboxNotification","custom:Tag":{"title":"Tagged"}}]"#.into()).unwrap();
    let initial = engine
        .follow(
            7,
            class.into(),
            "{}".into(),
            "{}".into(),
            Box::new(Capture(events.clone())),
        )
        .unwrap();
    assert_eq!(initial, "[]");
    let model = r#"[{"objectClass":"core:class:Class","objectId":"notification:class:ActivityInboxNotification","attributes":{"extends":"notification:class:InboxNotification"}},
        {"objectClass":"core:class:Mixin","objectId":"custom:Tag","attributes":{"extends":"notification:class:InboxNotification"}}]"#;
    assert_eq!(engine.load_model(model.into()).unwrap(), 2);
    assert!(events.lock().unwrap()[0].contains("Added"));
    assert!(engine.load_model("{}".into()).is_err());
    drop(engine);
    let offline = open();
    for kind in [class, "custom:Tag"] {
        let result = offline
            .query(kind.into(), "{}".into(), "{}".into())
            .unwrap();
        assert!(result.contains("notice"));
    }
}
