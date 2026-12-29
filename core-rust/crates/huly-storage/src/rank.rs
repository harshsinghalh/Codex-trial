// SPDX-License-Identifier: EPL-2.0
//! Bounded single-phrase ranking for the workspace FTS5 index.
use super::{Connection, Error, Result};
use rusqlite::ffi;
use std::ptr::{addr_of_mut, null_mut};

fn check(code: i32) -> Result<()> {
    if code == ffi::SQLITE_OK {
        Ok(())
    } else {
        Err(Error::Sql(rusqlite::Error::SqliteFailure(
            ffi::Error::new(code),
            None,
        )))
    }
}

/// Register on this connection only. FTS5 supplies the API via a typed output pointer.
pub(super) fn register(db: &mut Connection) -> Result<()> {
    let mut query = null_mut();
    let mut api: *mut ffi::fts5_api = null_mut();
    // SAFETY: the handle is exclusively borrowed. The bound out parameter lives
    // until after finalize and its tag has static lifetime. No user data escapes.
    unsafe {
        check(ffi::sqlite3_prepare_v2(
            db.handle(),
            c"SELECT fts5(?1)".as_ptr(),
            -1,
            &mut query,
            null_mut(),
        ))?;
        let bound = ffi::sqlite3_bind_pointer(
            query,
            1,
            addr_of_mut!(api).cast(),
            c"fts5_api_ptr".as_ptr(),
            None,
        );
        let step = if bound == ffi::SQLITE_OK {
            ffi::sqlite3_step(query)
        } else {
            bound
        };
        let done = ffi::sqlite3_finalize(query);
        check(done)?;
        if step != ffi::SQLITE_ROW {
            check(step)?;
        }
        let create = api
            .as_ref()
            .and_then(|a| a.xCreateFunction)
            .ok_or(Error::Invalid)?;
        check(create(
            api,
            c"huly_phrase_rank".as_ptr(),
            null_mut(),
            Some(score),
            None,
        ))
    }
}

// A single phrase has one positive IDF multiplier for every matching row.
// Omitting that common multiplier preserves ordering and avoids a separate
// walk of the entire posting list. Multi-phrase queries still use bm25().
unsafe extern "C" fn score(
    api: *const ffi::Fts5ExtensionApi,
    ctx: *mut ffi::Fts5Context,
    result: *mut ffi::sqlite3_context,
    argc: i32,
    _args: *mut *mut ffi::sqlite3_value,
) {
    // SAFETY: FTS5 owns all three pointers for the duration of the callback.
    // Only use documented APIs on this cursor. No allocation or panic crosses C.
    unsafe {
        let api = &*api;
        let (Some(phrases), Some(instances), Some(size), Some(rows), Some(tokens)) = (
            api.xPhraseCount,
            api.xInstCount,
            api.xColumnSize,
            api.xRowCount,
            api.xColumnTotalSize,
        ) else {
            return ffi::sqlite3_result_error_code(result, ffi::SQLITE_ERROR);
        };
        if argc != 0 || phrases(ctx) != 1 {
            return ffi::sqlite3_result_error_code(result, ffi::SQLITE_ERROR);
        }
        let (mut freq, mut len, mut count, mut total) = (0, 0, 0, 0);
        for rc in [
            instances(ctx, &mut freq),
            size(ctx, -1, &mut len),
            rows(ctx, &mut count),
            tokens(ctx, -1, &mut total),
        ] {
            if rc != ffi::SQLITE_OK {
                return ffi::sqlite3_result_error_code(result, rc);
            }
        }
        if count <= 0 || total <= 0 || freq <= 0 || len <= 0 {
            return ffi::sqlite3_result_error_code(result, ffi::SQLITE_CORRUPT);
        }
        let avg = total as f64 / count as f64;
        let f = f64::from(freq);
        let norm = 1.2 * (0.25 + 0.75 * f64::from(len) / avg);
        ffi::sqlite3_result_double(result, -(f * 2.2 / (f + norm)));
    }
}

#[cfg(test)]
mod tests {
    use crate::Store;
    use huly_crypto::DatabaseKey;
    use rusqlite::params;
    use serde_json::json;

    #[test]
    fn same_order_as_builtin_bm25_for_repetition_diacritics_and_ties() {
        let dir = tempfile::tempdir().unwrap();
        let key = DatabaseKey::new(&[9; 32], "rank").unwrap();
        let mut db = Store::open(&dir.path().join("cache"), &key).unwrap();
        let rows = (0..180)
            .map(|i| {
                let title = match i % 6 {
                    0 => "résumé résumé résumé",
                    1 => "Resume tomorrow",
                    2 => "Project REV-100",
                    3 => "review REV-100 Résumé",
                    4 => "नमस्ते 世界",
                    _ => "revised",
                };
                json!({"_class":"tracker:class:Issue","_id":format!("r{i}"),"title":title,
                   "description":"note ".repeat(i%13), "modifiedOn":i})
            })
            .collect::<Vec<_>>();
        db.merge_page(&rows).unwrap();
        // Independent built-in ranking over the same bounded set of candidates.
        let mut original = db
            .db
            .prepare(
                "WITH hits AS MATERIALIZED (
                SELECT rowid AS n,bm25(search_idx) AS score,id
                FROM search_idx WHERE search_idx MATCH ?1 ORDER BY rowid DESC LIMIT ?2)
             SELECT id FROM hits ORDER BY score,n DESC LIMIT ?3",
            )
            .unwrap();
        for term in [
            "r",
            "ré",
            "res",
            "rev",
            "REV-1",
            "नमस्ते",
            "世",
            "note",
            "resume rev",
            "rev note",
            "absent",
        ] {
            let query = term
                .split_whitespace()
                .map(|word| format!("\"{word}\"*"))
                .collect::<Vec<_>>()
                .join(" AND ");
            for limit in [1, 7, 50, 200, 513] {
                let k = limit.min(512);
                let expected = original
                    .query_map(params![query, 2 * k, k], |r| r.get::<_, String>(0))
                    .unwrap()
                    .collect::<rusqlite::Result<Vec<_>>>()
                    .unwrap();
                let actual = db
                    .search(term, limit)
                    .unwrap()
                    .into_iter()
                    .map(|v| v["_id"].as_str().unwrap().to_string())
                    .collect::<Vec<_>>();
                assert_eq!(actual, expected, "{term} at {limit}");
            }
        }
    }

    #[test]
    fn multi_phrase_scoring_is_never_accepted_by_single_phrase_helper() {
        let mut db = rusqlite::Connection::open_in_memory().unwrap();
        super::register(&mut db).unwrap();
        db.execute_batch(
            "CREATE VIRTUAL TABLE t USING fts5(body); INSERT INTO t VALUES('one two');",
        )
        .unwrap();
        let result = db.query_row(
            "SELECT huly_phrase_rank(t) FROM t WHERE t MATCH 'one AND two'",
            [],
            |row| row.get::<_, f64>(0),
        );
        assert!(matches!(result, Err(rusqlite::Error::SqliteFailure(..))));
    }
}
