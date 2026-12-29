// SPDX-License-Identifier: EPL-2.0
use super::*;
use std::{borrow::Cow, cmp::Ordering, collections::HashMap, sync::Arc};
#[derive(Clone, Debug, Default)]
pub struct Hierarchy(Arc<Index>);

#[derive(Clone, Debug, Default)]
struct Index {
    parents: BTreeMap<String, String>,
    mixins: HashSet<String>,
    ancestors: HashMap<String, HashSet<String>>,
    descendants: HashMap<String, HashSet<String>>,
}
impl Hierarchy {
    pub fn install(&mut self, class: &str, parent: &str, mixin: bool) -> Result<()> {
        if class.is_empty() || self.derived(parent, class) {
            return Err(Error::Input);
        }
        let affected: Vec<_> = self.classes(class).map(str::to_owned).collect();
        let index = Arc::make_mut(&mut self.0);
        index.parents.insert(class.into(), parent.into());
        index.reindex(affected);
        if mixin {
            index.mixins.insert(class.into());
        } else {
            index.mixins.remove(class);
        }
        Ok(())
    }
    pub fn derived(&self, child: &str, ancestor: &str) -> bool {
        child == ancestor
            || self
                .0
                .ancestors
                .get(child)
                .is_some_and(|set| set.contains(ancestor))
    }
    pub fn classes<'a>(&'a self, kind: &'a str) -> impl Iterator<Item = &'a str> {
        std::iter::once(kind).chain(
            self.0
                .descendants
                .get(kind)
                .into_iter()
                .flatten()
                .map(String::as_str),
        )
    }
    pub fn mixin(&self, kind: &str) -> bool {
        self.0.mixins.contains(kind)
    }
    pub fn accepts(&self, row: &V, class: &str) -> bool {
        self.derived(row["_class"].as_str().unwrap_or_default(), class)
            || self.0.mixins.contains(class) && row.get(class).is_some()
    }
}
impl Index {
    // New parents may arrive after their children during model replay.
    fn reindex(&mut self, affected: Vec<String>) {
        for child in affected {
            for old in self.ancestors.remove(&child).unwrap_or_default() {
                if let Some(list) = self.descendants.get_mut(&old) {
                    list.remove(&child);
                }
            }
            let mut lineage = HashSet::new();
            let mut current = child.as_str();
            while let Some(parent) = self.parents.get(current) {
                self.descendants
                    .entry(parent.clone())
                    .or_default()
                    .insert(child.clone());
                lineage.insert(parent.clone());
                current = parent;
            }
            self.ancestors.insert(child, lineage);
        }
    }
}
pub fn lookup<'a>(row: &'a V, key: &str) -> Option<&'a V> {
    key.split('.').try_fold(row, |v, k| {
        if v.is_array() {
            v.get(k.parse::<usize>().ok()?)
        } else {
            v.get(k)
        }
    })
}
fn compare(a: &V, b: &V) -> Option<Ordering> {
    match (a, b) {
        (V::Number(x), V::Number(y)) => x.as_f64()?.partial_cmp(&y.as_f64()?),
        (V::String(x), V::String(y)) => Some(x.cmp(y)),
        (V::Bool(x), V::Bool(y)) => Some(x.cmp(y)),
        _ if a == b => Some(Ordering::Equal),
        (V::Null, _) => Some(Ordering::Less),
        (_, V::Null) => Some(Ordering::Greater),
        _ => None,
    }
}

mod joins;
mod predicate;
mod projection;
use joins::Joins;
pub(super) use predicate::Filter;
use predicate::resolve;
use projection::Projection;

fn path(s: &str) -> Result<&str> {
    if s.split('.').count() > 64 || s.split('.').any(str::is_empty) {
        return Err(Error::Input);
    }
    Ok(s)
}

pub fn matches(doc: &V, q: &V) -> Result<bool> {
    Ok(Filter::compile(q, 0)?.accepts(doc))
}

/// Validate the full expression independently of row count and compile its
/// regular expressions once. Storage uses the same plan on both access paths.
pub struct DocumentQuery<'a> {
    class: &'a str,
    targets: HashSet<&'a str>,
    filter: Filter<'a>,
    joins: Option<Joins<'a>>,
    sort: Vec<(&'a str, bool)>,
    projection: Option<Projection<'a>>,
    skip: usize,
    limit: usize,
}
impl<'a> DocumentQuery<'a> {
    pub fn compile(class: &'a str, q: &'a V, options: &'a V) -> Result<Self> {
        if class.is_empty() || !(options.is_null() || options.is_object()) {
            return Err(Error::Input);
        }
        let option = |key: &str| options.get(key).filter(|v| !v.is_null());
        let count = |key: &str, default: usize| -> Result<usize> {
            match option(key) {
                None => Ok(default),
                Some(v) => v
                    .as_u64()
                    .and_then(|n| usize::try_from(n).ok())
                    .ok_or(Error::Input),
            }
        };
        let mut targets = HashSet::from([class]);
        let joins = option("lookup")
            .map(|v| Joins::compile(v, 0, &mut targets))
            .transpose()?;
        let projection = option("projection").map(Projection::compile).transpose()?;
        let mut sort = vec![];
        if let Some(order) = option("sort") {
            for (key, direction) in object(order)? {
                let desc = match direction.as_i64() {
                    Some(1) => false,
                    Some(-1) => true,
                    _ => return Err(Error::Input),
                };
                sort.push((path(key)?, desc));
            }
        }
        Ok(Self {
            class,
            targets,
            filter: Filter::compile(q, 0)?,
            joins,
            sort,
            projection,
            skip: count("offset", 0)?,
            limit: count("limit", usize::MAX)?,
        })
    }
    pub fn dependencies(&self) -> impl Iterator<Item = &'a str> + '_ {
        self.targets.iter().copied()
    }
    /// A mixin may be stored on any concrete document. In that case only
    /// inspecting the body can establish membership.
    pub fn required_classes<'h>(&'h self, h: &'h Hierarchy) -> Option<HashSet<&'h str>> {
        if self
            .dependencies()
            .any(|c| h.mixin(c) || c.contains(":mixin:"))
        {
            return None;
        }
        Some(self.dependencies().flat_map(|c| h.classes(c)).collect())
    }
    /// Apply the same field selection to a page already ordered by an index.
    pub fn project(&self, mut row: V) -> V {
        if let Some(p) = &self.projection {
            p.apply(&mut row, true);
        }
        row
    }
    pub fn run(&self, db: &ModelDb) -> Result<Vec<V>> {
        if self.limit == 0 {
            return Ok(vec![]);
        }
        let joins = self.joins.as_ref().map(|j| (j, j.batch(db)));
        // If only the response needs joined fields, defer expansion until
        // after pagination. Keep borrowed rows while sorting base fields.
        let early = joins.is_some()
            && (self.filter.needs_joins()
                || self.sort.iter().any(|(key, _)| key.starts_with("$lookup.")));
        let expand = |row: &V| -> Result<V> {
            match &joins {
                Some((plan, batch)) => {
                    // Bound repeated references at every level of a single result.
                    let mut remaining = 65_536;
                    plan.attach(batch, row, &mut remaining)
                }
                None => Ok(row.clone()),
            }
        };
        let mut rows = Vec::new();
        for row in db
            .rows()
            .filter(|row| db.hierarchy.accepts(row, self.class))
        {
            let doc = if early {
                Cow::Owned(expand(row)?)
            } else {
                Cow::Borrowed(row)
            };
            if self.filter.accepts(&doc) {
                rows.push(doc);
                if self.sort.is_empty() && rows.len() >= self.skip.saturating_add(self.limit) {
                    break;
                }
            }
        }
        if !self.sort.is_empty() {
            rows.sort_by(|a, b| {
                for (key, desc) in &self.sort {
                    let left = resolve(a, key);
                    let right = resolve(b, key);
                    let cmp = sort_order(
                        left.as_deref().unwrap_or(&V::Null),
                        right.as_deref().unwrap_or(&V::Null),
                    );
                    if !cmp.is_eq() {
                        return if *desc { cmp.reverse() } else { cmp };
                    }
                }
                Ordering::Equal
            });
        }
        rows.into_iter()
            .skip(self.skip)
            .take(self.limit)
            .map(|row| {
                let doc = match row {
                    Cow::Borrowed(row) => expand(row)?,
                    Cow::Owned(doc) => doc,
                };
                Ok(self.project(doc))
            })
            .collect()
    }
}
// Mixed field types must still form a total ordering for stable pagination.
fn sort_order(a: &V, b: &V) -> Ordering {
    let rank = |v: &V| match v {
        V::Null => 0,
        V::Bool(_) => 1,
        V::Number(_) => 2,
        V::String(_) => 3,
        V::Array(_) => 4,
        V::Object(_) => 5,
    };
    compare(a, b).unwrap_or_else(|| rank(a).cmp(&rank(b)))
}
impl ModelDb {
    pub fn query(&self, class: &str, q: &V, options: &V) -> Result<Vec<V>> {
        DocumentQuery::compile(class, q, options)?.run(self)
    }
}
