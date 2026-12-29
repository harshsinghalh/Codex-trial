// SPDX-License-Identifier: EPL-2.0
//! Linux driver for stress-tests/verify-offline.sh. Uses only the mobile API.
use huly_uniffi::{BridgeError, Engine, Server, Session};
use serde_json::{Value as V, json};
use std::{
    fs,
    path::Path,
    sync::{Arc, Barrier},
    thread,
    time::{Duration, Instant},
};

const COUNT: usize = 500;
const ISSUE: &str = "tracker:class:Issue";
const CHAT: &str = "chunter:class:ChatMessage";
const FILE: &str = "drive:class:File";
const VERSION: &str = "drive:class:FileVersion";
const MIME: &str = "application/octet-stream";

fn open(dir: &Path, origin: &str) -> Arc<Engine> {
    Engine::open(
        dir.join("queue").display().to_string(),
        origin.into(),
        "actor".into(),
        "team".into(),
        vec![17; 32],
    )
    .unwrap()
}
fn read(raw: &str) -> V {
    serde_json::from_str(raw).unwrap()
}

fn create(id: &str, kind: &str, attrs: V, time: usize) -> V {
    json!({"_id":format!("create-{id}"),"_class":"core:class:TxCreateDoc","objectId":id,
        "objectClass":kind,"space":"core:space:Tx","objectSpace":if kind == ISSUE || kind == CHAT {"project"} else {"drive"},
        "attributes":attrs, "modifiedBy":"actor","modifiedOn":time})
}
fn file_pair(n: usize, key: &str, size: usize) -> V {
    let file = format!("file-{n}");
    let version = format!("version-{n}");
    let title = format!("{n}.bin");
    let first = create(
        &file,
        FILE,
        json!({"parent":"drive:ids:Root","path":[],"title":title,"file":version,"version":1,"versions":0}),
        n + 1,
    );
    let mut second = create(
        &version,
        VERSION,
        json!({"title":title,"version":1,"file":key,"size":size,"type":MIME,"lastModified":n+1}),
        n + 1,
    );
    second["attachedTo"] = json!(file);
    second["attachedToClass"] = json!(FILE);
    second["collection"] = json!("versions");
    json!({"_id":format!("pair-{n}"),"_class":"core:class:TxApplyIf","space":"core:space:Tx","objectSpace":"core:space:Tx",
        "modifiedBy":"actor","modifiedOn":n+1,"match":[],"notMatch":[],"txes":[first,second],"notify":true,"extraNotify":[]})
}

fn stage(dir: &Path, db: &Engine) {
    let mut previous = None;
    for n in 0..COUNT {
        let issue = format!("issue-{n}");
        let time = 10 * n + 1;
        let rank = huly_core::rank_between(previous.as_deref(), None).unwrap();
        let moved = huly_core::rank_between(previous.as_deref(), Some(&rank)).unwrap();
        let initial = create(
            &issue,
            ISSUE,
            json!({"title":format!("Issue {n}"),"estimation":0,"status":"open","rank":rank}),
            time,
        );
        previous = Some(rank);
        let update = |prefix: &str, operations: V, ts: usize| {
            json!({"_id":format!("{prefix}-{n}"),"_class":"core:class:TxUpdateDoc",
            "objectId":issue,"objectClass":ISSUE,"objectSpace":"project","space":"core:space:Tx",
            "operations":operations,"modifiedOn":ts,"modifiedBy":"actor"})
        };
        let edit = update("edit", json!({"$inc":{"estimation":1}}), time + 1);
        let reorder = update("reorder", json!({"status":"active","rank":moved}), time + 2);
        let mut comment = create(
            &format!("comment-{n}"),
            CHAT,
            json!({"message":format!("<p>Review {n}</p>"),"attachments":0}),
            time + 3,
        );
        comment["attachedTo"] = json!(issue);
        comment["attachedToClass"] = json!(ISSUE);
        comment["collection"] = json!("comments");
        for op in [initial, edit, reorder, comment] {
            assert_eq!(db.apply(op.to_string(), true).unwrap().len(), 1);
        }
        let key = uuid::Uuid::new_v4().to_string();
        let bytes = format!("attachment-{n:04}\n").repeat(128);
        fs::write(dir.join(&key), &bytes).unwrap();
        let plan = json!({"files":[{"file":key,"size":bytes.len(),"type":MIME}],
            "transaction":file_pair(n,&key,bytes.len()).to_string()});
        db.save_draft(format!("user.transfer.{n}"), Some(plan.to_string()))
            .unwrap();
    }
}

fn upload(dir: &Path, session: &Session, db: &Arc<Engine>) {
    let mut retries = 0;
    for n in 0..COUNT {
        let job = format!("user.transfer.{n}");
        let plan = read(&db.draft(job.clone()).unwrap().unwrap());
        let item = &plan["files"][0];
        let key = item["file"].as_str().unwrap();
        let send = || {
            session.upload_next(
                db.clone(),
                dir.join(key).display().to_string(),
                key.into(),
                MIME.into(),
            )
        };
        loop {
            match send() {
                Err(BridgeError::Network) if retries < 10 => retries += 1,
                result => {
                    assert_eq!(result.unwrap(), item["size"].as_u64().unwrap());
                    break;
                }
            }
        }
        // A restarted worker after a successful PUT must use its checkpoint.
        assert_eq!(send().unwrap(), item["size"].as_u64().unwrap());
        let envelope = plan["transaction"].as_str().unwrap().to_owned();
        assert_eq!(db.apply(envelope.clone(), true).unwrap().len(), 2);
        assert!(db.apply(envelope, true).unwrap().is_empty());
        db.save_draft(job, None).unwrap();
        db.save_draft(format!("system:upload:{key}"), None).unwrap();
    }
    assert_eq!(retries, 2);
}

fn concurrent_drain(dir: &Path, server: &Server) {
    let start = Arc::new(Barrier::new(2));
    let workers = (0..2)
        .map(|_| {
            let db = open(dir, &server.origin());
            let session = server.select("account".into(), "team".into()).unwrap();
            let start = start.clone();
            thread::spawn(move || {
                start.wait();
                let mut faults = 0;
                while db.has_pending().unwrap() {
                    match session.drain(db.clone(), 25) {
                        Ok(_) => {}
                        Err(BridgeError::Network | BridgeError::Resync) if faults < 10 => {
                            faults += 1;
                            session.network_changed(faults);
                        }
                        Err(e) => panic!("unexpected drain failure: {e}"),
                    }
                }
                faults
            })
        })
        .collect::<Vec<_>>();
    let failures: u64 = workers.into_iter().map(|h| h.join().unwrap()).sum();
    assert_eq!(failures, 3);
}

fn account_and_receipt(dir: &Path, server: &Server, session: &Session, committed: &V, latest: &V) {
    // Simulate a stale review in a second cache. The later server receipt wins.
    for account in ["another", "actor"] {
        let db = Engine::open(
            dir.join(account).display().to_string(),
            server.origin(),
            account.into(),
            "team".into(),
            vec![23; 32],
        )
        .unwrap();
        let mut before = latest.clone();
        before["estimation"] = json!(0);
        before["modifiedOn"] = json!(1);
        db.merge_page(json!([before]).to_string()).unwrap();
        db.apply(committed.to_string(), true).unwrap();
        db.merge_page(json!([latest]).to_string()).unwrap();
        assert!(db.blocked_transaction().unwrap().is_some());
        if account == "another" {
            assert!(matches!(
                session.drain(db.clone(), 1),
                Err(BridgeError::Credential)
            ));
            assert!(matches!(
                session.discard_conflict(db.clone(), "edit-0".into()),
                Err(BridgeError::Credential)
            ));
            assert!(db.has_pending().unwrap());
        } else {
            assert!(
                session
                    .discard_conflict(db.clone(), "edit-0".into())
                    .unwrap()
            );
            assert!(!db.has_pending().unwrap());
            let rows = read(&db.query(ISSUE.into(), "{}".into(), "{}".into()).unwrap());
            assert_eq!(&rows[0], latest);
        }
    }
}

fn recover(dir: &Path, server: &Server) {
    let db = open(dir, &server.origin());
    let session = server.select("account".into(), "team".into()).unwrap();
    upload(dir, &session, &db);
    // The peer commits the first increment, then sends half its reply.
    assert!(matches!(
        session.drain(db.clone(), 2),
        Err(BridgeError::Network)
    ));
    let committed = read(&db.pending().unwrap().unwrap());
    assert_eq!(committed["_id"], "edit-0");
    session.network_changed(1);
    let row = read(
        &session
            .read(
                "findAll".into(),
                json!([ISSUE,{"_id":"issue-0"},{"limit":1}]).to_string(),
            )
            .unwrap(),
    );
    assert_eq!(row[0]["estimation"], 1);
    account_and_receipt(dir, server, &session, &committed, &row[0]);
    db.merge_page(row.to_string()).unwrap();
    assert!(matches!(db.pending(), Err(BridgeError::Conflict)));
    assert!(db.has_pending().unwrap());
    drop(db);
    drop(session);
    concurrent_drain(dir, server);
    let db = open(dir, &server.origin());
    assert!(!db.has_pending().unwrap());
    assert!(db.pending().unwrap().is_none());
    let mut snapshot = Vec::new();
    for class in [ISSUE, CHAT, FILE, VERSION] {
        let mut total = 0;
        loop {
            let page = read(
                &db.query(
                    class.into(),
                    "{}".into(),
                    json!({"limit":50,"offset":total}).to_string(),
                )
                .unwrap(),
            );
            let rows = page.as_array().unwrap();
            if rows.is_empty() {
                break;
            }
            snapshot.extend_from_slice(rows);
            total += rows.len();
        }
        assert_eq!(total, COUNT);
    }
    fs::write(
        dir.join("snapshot.json"),
        serde_json::to_vec(&snapshot).unwrap(),
    )
    .unwrap();

    // A competing change with no matching receipt must stay queued.
    let session = server.select("account".into(), "team".into()).unwrap();
    let conflict = json!({"_id":"unconfirmed","_class":"core:class:TxUpdateDoc","objectId":"issue-0",
        "objectClass":ISSUE,"operations":{"title":"local"},"modifiedOn":20000,"modifiedBy":"actor"});
    db.apply(conflict.to_string(), true).unwrap();
    let mut remote = snapshot
        .iter()
        .find(|d| d["_id"] == "issue-0")
        .unwrap()
        .clone();
    remote["title"] = json!("remote");
    remote["modifiedOn"] = json!(21000);
    db.merge_page(json!([remote]).to_string()).unwrap();
    assert!(matches!(
        session.drain(db.clone(), 1),
        Err(BridgeError::Conflict)
    ));
    assert!(db.has_pending().unwrap());
    assert_eq!(read(&db.blocked_transaction().unwrap().unwrap()), conflict);
    assert!(matches!(
        session.discard_conflict(db.clone(), "stale".into()),
        Err(BridgeError::Conflict)
    ));
    assert!(db.has_pending().unwrap());
    assert!(
        !session
            .discard_conflict(db.clone(), "unconfirmed".into())
            .unwrap()
    );
    assert!(db.blocked_transaction().unwrap().is_none());
    assert!(!db.has_pending().unwrap());
    verify_compact_page(dir, server, &session);
}

fn verify_compact_page(dir: &Path, server: &Server, session: &Session) {
    let sample = read(include_str!(
        "../../../../protocol-fixtures/golden/document-queries.json"
    ));
    let page = &sample["compact"];
    let request = &page["request"];
    let mut options = request[2].clone();
    options["projection"] = json!({"title":1});
    let root = dir.join("compact");
    fs::create_dir(&root).unwrap();
    let db = open(&root, &server.origin());
    let model = json!([{"objectClass":"core:class:Class","objectId":"example:class:Escalation","attributes":{"extends":ISSUE}}]);
    db.load_model(model.to_string()).unwrap();
    let refresh = |engine| {
        session.refresh_cache(
            engine,
            ISSUE.into(),
            request[1].to_string(),
            options.to_string(),
        )
    };
    let wrong = Engine::open(
        root.join("foreign").display().to_string(),
        server.origin(),
        "other".into(),
        "team".into(),
        vec![17; 32],
    )
    .unwrap();
    assert!(matches!(
        refresh(wrong.clone()),
        Err(BridgeError::Credential)
    ));
    refresh(db.clone()).unwrap();
    assert!(matches!(refresh(wrong), Err(BridgeError::Credential)));
    drop(db);

    // With no further reads, a projected live query and a complete joined view
    // must both survive reopening the same encrypted database.
    let db = open(&root, &server.origin());
    let query = |opts: &V| {
        read(
            &db.query(ISSUE.into(), request[1].to_string(), opts.to_string())
                .unwrap(),
        )
    };
    let titles = query(&options);
    assert_eq!(titles.as_array().unwrap().len(), 4);
    assert_eq!(titles[0]["title"], "Build Login");
    assert!(titles[0].get("owner").is_none() && titles[0].get("$lookup").is_none());
    assert_eq!(query(&request[2]), page["full"]);
    for doc in sample["documents"].as_array().unwrap() {
        let rows = read(
            &db.query(
                doc["_class"].as_str().unwrap().into(),
                json!({"_id":doc["_id"]}).to_string(),
                "{}".into(),
            )
            .unwrap(),
        );
        assert_eq!(rows, json!([doc]));
    }
}
fn main() {
    let dir = std::env::current_dir().unwrap();
    let port: u16 = std::env::args().nth(1).unwrap().parse().unwrap();
    let origin = format!("https://127.0.0.1:{port}/front/");
    let ca = fs::read_to_string("ca.pem").unwrap();
    let discover = || Server::discover(origin.clone(), "{}".into(), Some(ca.clone()), None);
    let start = Instant::now();
    match std::env::args().nth(2).unwrap().as_str() {
        "stage" => {
            assert!(matches!(discover(), Err(BridgeError::Network)));
            let db = open(&dir, &origin);
            stage(&dir, &db);
            assert!(db.has_pending().unwrap());
            if let Some(rest) = Duration::from_secs(30).checked_sub(start.elapsed()) {
                thread::sleep(rest);
            }
            assert!(matches!(discover(), Err(BridgeError::Network)));
        }
        "replay" => recover(&dir, &discover().unwrap()),
        _ => panic!("expected stage or replay"),
    }
}
