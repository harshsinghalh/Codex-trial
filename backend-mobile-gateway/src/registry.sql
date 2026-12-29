-- SPDX-License-Identifier: EPL-2.0
PRAGMA foreign_keys=ON;
PRAGMA journal_mode=WAL;
PRAGMA synchronous=FULL;
PRAGMA temp_store=MEMORY;
CREATE TABLE IF NOT EXISTS devices(
 workspace TEXT NOT NULL, account TEXT NOT NULL, id TEXT NOT NULL,
 address BLOB NOT NULL CHECK(length(address)=32), provider TEXT NOT NULL, endpoint TEXT NOT NULL,
 since INTEGER NOT NULL DEFAULT (unixepoch()), expires INTEGER NOT NULL, generation TEXT NOT NULL UNIQUE,
 PRIMARY KEY(workspace,account,id)
);
CREATE TABLE IF NOT EXISTS deliveries(
 seq INTEGER PRIMARY KEY AUTOINCREMENT,
 workspace TEXT NOT NULL, account TEXT NOT NULL, device TEXT NOT NULL, notice TEXT NOT NULL,
 wire TEXT, ready INTEGER NOT NULL, expires INTEGER NOT NULL, attempts INTEGER NOT NULL DEFAULT 0,
 UNIQUE(workspace,account,device,notice),
 FOREIGN KEY(workspace,account,device) REFERENCES devices(workspace,account,id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS by_ready ON deliveries(ready) WHERE wire IS NOT NULL;
CREATE INDEX IF NOT EXISTS expiry ON deliveries(expires);
CREATE INDEX IF NOT EXISTS device_expiry ON devices(expires);
