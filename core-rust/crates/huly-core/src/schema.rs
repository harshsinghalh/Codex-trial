// SPDX-License-Identifier: EPL-2.0
//! Reduce the model log separately from workspace data. Emit only properties
//! belonging to the inspected document class and its installed mixins.
use super::{BTreeMap, Error, HashSet, Hierarchy, Result, V, field, json, patch};

const CLASS: &str = "core:class:Class";
const MIXIN: &str = "core:class:Mixin";
const ATTRIBUTE: &str = "core:class:Attribute";

#[derive(Default)]
pub struct Schema {
    parents: BTreeMap<String, String>,
    mixins: HashSet<String>,
    attributes: BTreeMap<String, BTreeMap<String, V>>,
}

impl Schema {
    pub fn replay(items: &[V]) -> Result<(Hierarchy, Self)> {
        let mut definitions: BTreeMap<String, (String, V)> = BTreeMap::new();
        for item in items {
            let Some(kind @ (CLASS | MIXIN | ATTRIBUTE)) = item["objectClass"].as_str() else {
                continue;
            };
            let id = field(item, "objectId")?;
            match item["_class"].as_str() {
                Some("core:class:TxRemoveDoc") => {
                    definitions.remove(id);
                }
                Some("core:class:TxUpdateDoc") => {
                    if let Some((_, definition)) = definitions.get_mut(id) {
                        patch(definition, &item["operations"])?;
                    }
                }
                Some("core:class:TxCreateDoc") | None if item["attributes"].is_object() => {
                    definitions
                        .insert(id.to_owned(), (kind.to_owned(), item["attributes"].clone()));
                }
                _ => {}
            }
        }
        let mut hierarchy = Hierarchy::default();
        let mut schema = Self::default();
        for (id, (kind, value)) in definitions {
            if kind == ATTRIBUTE {
                if let (Ok(owner), Ok(name)) = (field(&value, "attributeOf"), field(&value, "name"))
                {
                    schema
                        .attributes
                        .entry(owner.to_owned())
                        .or_default()
                        .insert(name.to_owned(), value);
                }
            } else if let Ok(base) = field(&value, "extends")
                && id != base
            {
                hierarchy.install(&id, base, kind == MIXIN)?;
                schema.parents.insert(id.clone(), base.to_owned());
                if kind == MIXIN {
                    schema.mixins.insert(id);
                }
            }
        }
        Ok((hierarchy, schema))
    }

    pub fn class_count(&self) -> u64 {
        self.parents.len() as u64
    }

    pub fn describe(&self, kind: &str, fields: &[String]) -> Result<V> {
        if kind.is_empty() || fields.len() > 4096 {
            return Err(Error::Input);
        }
        let mut output = Vec::new();
        self.collect(kind, None, &mut output);
        let mut seen = HashSet::new();
        for key in fields {
            if self.mixins.contains(key) && seen.insert(key) {
                self.collect(key, Some(key), &mut output);
            }
        }
        Ok(V::Array(output))
    }

    fn collect(&self, kind: &str, mixin: Option<&str>, output: &mut Vec<V>) {
        let mut current = Some(kind);
        let mut names = HashSet::new();
        while let Some(owner) = current {
            if mixin.is_some() && !self.mixins.contains(owner) {
                break;
            }
            if let Some(attrs) = self.attributes.get(owner) {
                for (name, attr) in attrs {
                    // A hidden override must also shadow a visible base property.
                    if !names.insert(name) {
                        continue;
                    }
                    let mut descriptor = json!({"name":name,"owner":owner,"mixin":mixin});
                    for key in [
                        "type",
                        "label",
                        "isCustom",
                        "rank",
                        "readonly",
                        "required",
                        "hidden",
                        "automationOnly",
                    ] {
                        if let Some(v) = attr.get(key) {
                            descriptor[key] = v.clone();
                        }
                    }
                    output.push(descriptor);
                }
            }
            current = self.parents.get(owner).map(String::as_str);
        }
    }
}
