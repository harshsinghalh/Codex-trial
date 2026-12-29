// SPDX-License-Identifier: EPL-2.0
//! Parameterized windows for the application's ordered lists. Non-scalar predicates,
//! mixins and lookups use the full query evaluator. Only fixed SQL expressions are emitted.
use super::{Result, Store, V};
use rusqlite::{params_from_iter, types::Value};

const MAX_CLASSES: usize = 128;
type Window = (String, &'static str, Vec<Value>);

// Restrict the fast path to scalar Tracker attributes. Unknown fields, complex
// values and other orders still go through the model query evaluator.
fn tracker_window(predicate: &V, order: &V) -> Option<Window> {
    let fields = predicate.as_object()?;
    let space = fields.get("space")?.as_str()?;
    let sort = if order["rank"] == 1 {
        "json_extract(body,'$.rank'),id"
    } else if order["modifiedOn"] == -1 {
        "modified DESC,id"
    } else if order["priority"] == 1 {
        "json_extract(body,'$.priority'),id"
    } else if order["dueDate"] == 1 {
        "json_extract(body,'$.dueDate'),id"
    } else {
        return None;
    };
    let mut filter = String::from("space=?");
    let mut args = vec![Value::Text(space.to_owned())];
    for (key, value) in fields {
        let sql = match key.as_str() {
            "space" => continue,
            "status" if value.is_string() => " AND json_extract(body,'$.status')=?",
            "priority" => {
                filter.push_str(" AND json_extract(body,'$.priority')=?");
                args.push(Value::Integer(value.as_i64()?));
                continue;
            }
            "assignee" => " AND json_extract(body,'$.assignee') IS ?",
            "component" => " AND json_extract(body,'$.component') IS ?",
            "milestone" => " AND json_extract(body,'$.milestone') IS ?",
            _ => return None,
        };
        filter.push_str(sql);
        args.push(match value {
            V::Null => Value::Null,
            V::String(id) => Value::Text(id.clone()),
            _ => return None,
        });
    }
    Some((filter, sort, args))
}

// Match the web editor's exact {_id, _class} reference. The object can be
// embedded directly or be one member of the blockedBy array. A repeated link
// must still return its issue once, before offset/limit are applied.
fn issue_links(fields: &V, order: &V) -> Option<Window> {
    if fields.as_object()?.len() != 1 {
        return None;
    }
    if order["rank"] == 1 {
        return Some((
            "json_extract(body,'$.attachedTo')=?".into(),
            "json_extract(body,'$.rank'),id",
            vec![Value::Text(fields["attachedTo"].as_str()?.into())],
        ));
    }
    if !order.is_null() && order["_id"] != 1 {
        return None;
    }
    if let Some(set) = fields["_id"].as_object() {
        let ids = set.get("$in")?.as_array()?;
        if set.len() != 1 || ids.is_empty() || ids.len() > 128 {
            return None;
        }
        let values = ids
            .iter()
            .map(|v| Some(Value::Text(v.as_str()?.to_owned())))
            .collect::<Option<Vec<_>>>()?;
        let marks = vec!["?"; values.len()].join(",");
        return Some((format!("id IN ({marks})"), "id", values));
    }
    let link = &fields["blockedBy"];
    if link.as_object()?.len() != 2 {
        return None;
    }
    let filter = "EXISTS (SELECT 1 FROM json_each(
        CASE WHEN json_type(body,'$.blockedBy')='array' THEN json_extract(body,'$.blockedBy')
             ELSE json_array(json_extract(body,'$.blockedBy')) END
        ) AS edge WHERE CASE WHEN edge.type='object' THEN
            json_extract(edge.value,'$._id')=? AND json_extract(edge.value,'$._class')=?
            AND (SELECT count(*) FROM json_each(edge.value))=2 ELSE 0 END)";
    Some((
        filter.into(),
        "id",
        vec![
            Value::Text(link["_id"].as_str()?.into()),
            Value::Text(link["_class"].as_str()?.into()),
        ],
    ))
}

fn ordered(kind: &str, predicate: &V, options: &V) -> Option<Window> {
    let fields = predicate.as_object()?;
    let size = fields.len();
    let value = |key: &str| fields.get(key)?.as_str().map(|s| Value::Text(s.to_owned()));
    if !options["sort"].is_null() && options["sort"].as_object()?.len() != 1 {
        return None;
    }
    let order = &options["sort"];
    if size == 1 && fields.get("_id").is_some_and(V::is_string) {
        return Some(("id=?".to_owned(), "id", vec![value("_id")?]));
    }
    if order.is_null() && size == 0 {
        return Some(("1".to_owned(), "id", vec![]));
    }
    if order["modifiedOn"] == -1 {
        if size == 0 {
            return Some(("1".to_owned(), "modified DESC,id", vec![]));
        }
        if size == 1 && kind == "notification:class:InboxNotification" {
            return Some((
                "json_extract(body,'$.user')=?".to_owned(),
                "modified DESC,id",
                vec![value("user")?],
            ));
        }
    }
    if size == 1
        && order["_id"] == 1
        && matches!(kind, "tracker:class:Component" | "tracker:class:Milestone")
    {
        return Some(("space=?".to_owned(), "id", vec![value("space")?]));
    }
    if kind == "tracker:class:Issue" {
        return tracker_window(predicate, order).or_else(|| issue_links(predicate, order));
    }
    if order["createdOn"] == -1
        && size == 1
        && matches!(
            kind,
            "chunter:class:ChatMessage" | "chunter:class:ThreadMessage"
        )
    {
        return Some((
            "json_extract(body,'$.attachedTo')=?".to_owned(),
            "json_extract(body,'$.createdOn') DESC,id",
            vec![value("attachedTo")?],
        ));
    }
    None
}
impl Store {
    pub(super) fn window(&self, kind: &str, predicate: &V, options: &V) -> Result<Option<Vec<V>>> {
        if self.hierarchy.mixin(kind) || kind.contains(":mixin:") || !options["lookup"].is_null() {
            return Ok(None);
        }
        let Some((filter, order, values)) = ordered(kind, predicate, options) else {
            return Ok(None);
        };
        let classes: Vec<_> = self.hierarchy.classes(kind).collect();
        if classes.len() > MAX_CLASSES {
            return Ok(None);
        }
        let mut args = Vec::<Value>::new();
        // These two library-defined predicates also satisfy the corresponding
        // partial indexes. User data is always bound, never interpolated.
        let source = match classes.as_slice() {
            // Additional field filters can be evaluated from the indexed body.
            ["tracker:class:Issue"]
                if order == "json_extract(body,'$.rank'),id" && predicate["status"].is_string() =>
            {
                "documents INDEXED BY board_cover WHERE class='tracker:class:Issue'".to_owned()
            }
            ["chunter:class:ChatMessage"]
                if order == "json_extract(body,'$.createdOn') DESC,id" =>
            {
                "documents INDEXED BY chat_cover WHERE class='chunter:class:ChatMessage'".to_owned()
            }
            _ => {
                args.extend(classes.iter().map(|name| Value::Text((*name).to_owned())));
                let marks = vec!["?"; classes.len()].join(",");
                format!("documents WHERE class IN ({marks})")
            }
        };
        args.extend(values);
        let count = options["limit"].as_u64().unwrap_or(i64::MAX as u64);
        let skip = options["offset"].as_u64().unwrap_or(0);
        args.push(Value::Integer(i64::try_from(count).unwrap_or(i64::MAX)));
        args.push(Value::Integer(i64::try_from(skip).unwrap_or(i64::MAX)));
        let sql =
            format!("SELECT body FROM {source} AND {filter} ORDER BY {order} LIMIT ? OFFSET ?");
        let mut stmt = self.db.prepare_cached(&sql)?;
        // Cap the reservation even for an unbounded caller.
        let mut result = Vec::with_capacity(count.min(512) as usize);
        let mut rows = stmt.query(params_from_iter(args))?;
        while let Some(row) = rows.next()? {
            result.push(serde_json::from_str::<V>(
                row.get_ref(0)?
                    .as_str()
                    .map_err(|_| super::Error::Invalid)?,
            )?)
        }
        Ok(Some(result))
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn bounded_link_windows_are_not_swallowed_by_scalar_id_lookup() {
        let kind = "tracker:class:Issue";
        let by_id = json!({"sort":{"_id":1},"limit":51});
        let query = |q: V| ordered(kind, &q, &by_id);
        let (sql, _, params) = query(json!({"_id":{"$in":["alpha","beta"]}})).unwrap();
        assert_eq!(sql, "id IN (?,?)");
        assert_eq!(params.len(), 2);
        assert!(query(json!({"_id":{"$in":["alpha",null]}})).is_none());
        assert!(query(json!({"_id":{"$in":["a"],"$ne":"a"}})).is_none());
        assert!(query(json!({"blockedBy":{"_id":"x","_class":kind}})).is_some());
        assert!(query(json!({"blockedBy":{"_id":"x","_class":kind,"extra":true}})).is_none());
        assert!(
            ordered(
                kind,
                &json!({"attachedTo":"x"}),
                &json!({"sort":{"rank":1}})
            )
            .is_some()
        );
    }
}
