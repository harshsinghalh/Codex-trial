-- SPDX-License-Identifier: EPL-2.0
CREATE TABLE IF NOT EXISTS documents(docno INTEGER PRIMARY KEY,id TEXT UNIQUE NOT NULL, class TEXT NOT NULL, space TEXT, modified INTEGER NOT NULL, author TEXT, body TEXT NOT NULL CHECK(json_valid(body)));
CREATE INDEX IF NOT EXISTS by_class ON documents(class,space,modified DESC);
CREATE INDEX IF NOT EXISTS issues ON documents(space,json_extract(body,'$.status'),json_extract(body,'$.assignee'),json_extract(body,'$.rank')) WHERE class='tracker:class:Issue';
CREATE INDEX IF NOT EXISTS messages ON documents(json_extract(body,'$.attachedTo'),json_extract(body,'$.createdOn')) WHERE class='chunter:class:ChatMessage';
CREATE INDEX IF NOT EXISTS notifications ON documents(json_extract(body,'$.user'),json_extract(body,'$.isViewed'),json_extract(body,'$.archived')) WHERE class LIKE 'notification:%';
CREATE INDEX IF NOT EXISTS tree ON documents(space,json_extract(body,'$.parent')) WHERE class='document:class:Document';
CREATE VIRTUAL TABLE IF NOT EXISTS search_idx USING fts5(id UNINDEXED,content,tokenize='unicode61 remove_diacritics 2',prefix='1 2 3');
CREATE TABLE IF NOT EXISTS drafts(id TEXT PRIMARY KEY,data TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS processed(txid TEXT PRIMARY KEY);
CREATE TABLE IF NOT EXISTS outbox(seq INTEGER PRIMARY KEY AUTOINCREMENT,txid TEXT NOT NULL UNIQUE,object_id TEXT NOT NULL,body TEXT NOT NULL,base TEXT NOT NULL,conflict INTEGER NOT NULL DEFAULT 0);
CREATE INDEX IF NOT EXISTS queue_object ON outbox(object_id,seq);
CREATE TABLE IF NOT EXISTS crdt_updates(id TEXT NOT NULL,seq INTEGER NOT NULL,delta BLOB NOT NULL,synced INTEGER NOT NULL,PRIMARY KEY(id,seq)) WITHOUT ROWID;
CREATE TABLE IF NOT EXISTS outbox_groups(head TEXT PRIMARY KEY REFERENCES outbox(txid) ON DELETE CASCADE,body TEXT NOT NULL CHECK(json_valid(body)));
CREATE INDEX IF NOT EXISTS board_window ON documents(class,space,json_extract(body,'$.status'),json_extract(body,'$.rank'),id);
CREATE INDEX IF NOT EXISTS conversation_window ON documents(class,json_extract(body,'$.attachedTo'),json_extract(body,'$.createdOn') DESC,id);
CREATE INDEX IF NOT EXISTS recent_window ON documents(class,modified DESC,id);
CREATE INDEX IF NOT EXISTS inbox_window ON documents(class,json_extract(body,'$.user'),modified DESC,id);
CREATE INDEX IF NOT EXISTS initial_window ON documents(class,id);
CREATE INDEX IF NOT EXISTS project_window ON documents(class,space,json_extract(body,'$.rank'),id);
-- Cover large, ordered windows without duplicating bodies for other domains.
CREATE INDEX IF NOT EXISTS board_cover ON documents(space,json_extract(body,'$.status'),json_extract(body,'$.rank'),id,body) WHERE class='tracker:class:Issue';
CREATE INDEX IF NOT EXISTS chat_cover ON documents(json_extract(body,'$.attachedTo'),json_extract(body,'$.createdOn') DESC,id,body) WHERE class='chunter:class:ChatMessage';
