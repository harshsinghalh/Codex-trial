// SPDX-License-Identifier: EPL-2.0
use super::*;

/// LookupMiddleware.cleanQuery omits scalar fields the caller already knows.
/// Restore them after chunk assembly, including IDs on by-ID replay reads.
/// Leave lookupMap compact: expanding shared documents per row here would
/// let a small response consume unbounded memory on the phone.
pub(crate) fn restore(params: &V, result: &mut V) -> Result<()> {
    let class = params[0]
        .as_str()
        .filter(|s| !s.is_empty())
        .ok_or(Error::Protocol)?;
    let query = params[1].as_object().ok_or(Error::Protocol)?;
    let rows = if let V::Array(rows) = result {
        rows
    } else {
        result
            .get_mut("value")
            .and_then(V::as_array_mut)
            .ok_or(Error::Protocol)?
    };
    let mut fields = query
        .iter()
        .filter(|(key, v)| {
            !key.starts_with('$')
                && !key.contains('.')
                && (v.is_string() || v.is_number() || v.is_boolean())
        })
        .map(|(k, v)| (k.as_str(), v))
        .collect::<Vec<_>>();
    let fallback = V::String(class.into());
    fields.push(("_class", &fallback));
    let mut remaining = MAX;
    for row in rows {
        let doc = row.as_object_mut().ok_or(Error::Protocol)?;
        for &(key, value) in &fields {
            if doc.get(key).is_none_or(V::is_null) {
                let size =
                    key.len() + value.as_str().map_or(16, str::len) + std::mem::size_of::<V>();
                remaining = remaining.checked_sub(size).ok_or(Error::Size)?;
                doc.insert(key.into(), value.clone());
            }
        }
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn both_page_shapes_restore_only_omitted_scalar_properties() {
        let params = json!(["Issue",{"_id":"a","space":"p","open":false,"score":0,"count":{"$gte":0},"parts.name":"q","$lookup.x":"y"}]);
        let expected = json!({"_id":"a","_class":"Issue","space":"p","open":false,"score":0});
        let mut raw = json!([{"space":null}]);
        restore(&params, &mut raw).unwrap();
        assert_eq!(raw, json!([expected]));
        let mut envelope = json!({"value":[{"_id":"b","_class":"Sub","space":"s","open":true,"score":5}],"total":1});
        let before = envelope.clone();
        restore(&params, &mut envelope).unwrap();
        assert_eq!(envelope, before);
        assert!(restore(&params, &mut json!({"value":[1]})).is_err());
    }
    #[test]
    fn scalar_expansion_is_bounded() {
        let params = json!(["Issue",{"title":"x".repeat(65536)}]);
        let mut page = V::Array(vec![json!({}); 257]);
        assert!(matches!(restore(&params, &mut page), Err(Error::Size)));
    }
}
