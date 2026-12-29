// SPDX-License-Identifier: EPL-2.0
use super::*;

// Each level chooses inclusion or exclusion independently, as in the
// PostgreSQL adapter's filterProjection. Mixed flags select inclusion.
#[derive(Default)]
pub(super) struct Projection<'a> {
    fields: HashMap<&'a str, Self>,
    flag: Option<bool>,
    inclusion: bool,
}
impl<'a> Projection<'a> {
    pub(super) fn compile(value: &'a V) -> Result<Self> {
        let mut root = Self::default();
        let fields = object(value)?;
        root.inclusion = fields.is_empty();
        for (name, flag) in fields {
            let include = match flag.as_u64() {
                Some(0) => false,
                Some(1) => true,
                _ => return Err(Error::Input),
            };
            let mut node = &mut root;
            for part in path(name)?.split('.') {
                node.inclusion |= include;
                node = node.fields.entry(part).or_default();
            }
            node.flag = Some(include);
        }
        Ok(root)
    }
    pub(super) fn apply(&self, row: &mut V, root: bool) {
        match row {
            V::Object(map) => map.retain(|key, value| {
                // Subscription identity and workspace/version routing survive projection.
                if root && matches!(key.as_str(), "_id" | "_class" | "space" | "modifiedOn") {
                    return true;
                }
                let Some(child) = self.fields.get(key.as_str()) else {
                    return !self.inclusion;
                };
                if !child.fields.is_empty() && (value.is_object() || value.is_array()) {
                    child.apply(value, false);
                    return true;
                }
                child.flag.unwrap_or(!self.inclusion)
            }),
            V::Array(items) => {
                for item in items {
                    if self.inclusion && !(item.is_object() || item.is_array()) {
                        *item = V::Null;
                    } else {
                        self.apply(item, false);
                    }
                }
            }
            _ => {}
        }
    }
}
