// SPDX-License-Identifier: EPL-2.0
use super::*;
use predicate::resolve;

type Reverse<'a> = (&'a str, &'a str);
type IndexByParent<'r> = HashMap<String, Vec<&'r V>>;
pub(super) struct Batch<'a, 'r> {
    db: &'r ModelDb,
    reverse: HashMap<Reverse<'a>, IndexByParent<'r>>,
}
enum Target<'a> {
    Forward(&'a str, Option<Joins<'a>>),
    Reverse(Reverse<'a>),
}
pub(super) struct Joins<'a>(Vec<(&'a str, Target<'a>)>);

fn kind(arg: &V) -> Result<&str> {
    arg.as_str().filter(|s| !s.is_empty()).ok_or(Error::Input)
}
impl<'a> Joins<'a> {
    pub(super) fn compile(
        raw: &'a V,
        depth: usize,
        classes: &mut HashSet<&'a str>,
    ) -> Result<Self> {
        if depth > 16 {
            return Err(Error::Input);
        }
        let mut joins = vec![];
        let mut aliases = HashSet::new();
        for (name, v) in object(raw)? {
            if name == "_id" {
                for (alias, link) in object(v)? {
                    if !aliases.insert(path(alias)?) {
                        return Err(Error::Input);
                    }
                    let (class, field) = match link.as_array().map(Vec::as_slice) {
                        None => (kind(link)?, "attachedTo"),
                        Some([target, key]) => (kind(target)?, path(kind(key)?)?),
                        _ => return Err(Error::Input),
                    };
                    classes.insert(class);
                    joins.push((alias.as_str(), Target::Reverse((class, field))));
                }
                continue;
            }
            if !aliases.insert(path(name)?) {
                return Err(Error::Input);
            }
            let (class, nested) = match v.as_array().map(Vec::as_slice) {
                None => (kind(v)?, None),
                Some([target]) => (kind(target)?, None),
                Some([target, nested]) => (
                    kind(target)?,
                    Some(Self::compile(nested, depth + 1, classes)?),
                ),
                _ => return Err(Error::Input),
            };
            classes.insert(class);
            joins.push((name.as_str(), Target::Forward(class, nested)));
        }
        Ok(Self(joins))
    }

    // Build one index per distinct reverse edge. Child order is stable because
    // ModelDb iterates by ID. Repeated links from one child contribute one row.
    fn index<'r>(&self, batch: &mut Batch<'a, 'r>) {
        for (_, target) in &self.0 {
            match target {
                Target::Forward(_, Some(nested)) => nested.index(batch),
                Target::Forward(_, None) => {}
                Target::Reverse(edge @ (class, key)) => {
                    batch.reverse.entry(*edge).or_insert_with(|| {
                        let mut index = IndexByParent::new();
                        for row in batch
                            .db
                            .rows()
                            .filter(|d| batch.db.hierarchy.accepts(d, class))
                        {
                            let mut record = |id: &V| {
                                if let Some(id) = id.as_str() {
                                    let list = index.entry(id.to_owned()).or_default();
                                    if list.last().is_none_or(|last| !std::ptr::eq(*last, row)) {
                                        list.push(row);
                                    }
                                }
                            };
                            match resolve(row, key).as_deref() {
                                Some(V::Array(ids)) => ids.iter().for_each(record),
                                Some(id) => record(id),
                                None => {}
                            }
                        }
                        index
                    });
                }
            }
        }
    }
    pub(super) fn batch<'r>(&self, db: &'r ModelDb) -> Batch<'a, 'r> {
        let mut batch = Batch {
            db,
            reverse: HashMap::new(),
        };
        self.index(&mut batch);
        batch
    }
    pub(super) fn attach(
        &self,
        batch: &Batch<'a, '_>,
        row: &V,
        remaining: &mut usize,
    ) -> Result<V> {
        *remaining = remaining.checked_sub(1).ok_or(Error::Input)?;
        let mut found = Obj::new();
        for (name, target) in &self.0 {
            let value = match target {
                Target::Reverse(edge) => {
                    let children = batch.reverse[edge]
                        .get(field(row, "_id")?)
                        .map_or(&[][..], Vec::as_slice);
                    *remaining = remaining.checked_sub(children.len()).ok_or(Error::Input)?;
                    V::Array(children.iter().map(|v| (*v).clone()).collect())
                }
                Target::Forward(class, nested) => {
                    let mut fetch = |id: &V| -> Result<Option<V>> {
                        let Some(doc) = id
                            .as_str()
                            .and_then(|id| batch.db.get(id))
                            .filter(|d| batch.db.hierarchy.accepts(d, class))
                        else {
                            return Ok(None);
                        };
                        if let Some(next) = nested {
                            return next.attach(batch, doc, remaining).map(Some);
                        }
                        *remaining = remaining.checked_sub(1).ok_or(Error::Input)?;
                        Ok(Some(doc.clone()))
                    };
                    match resolve(row, name).as_deref() {
                        Some(V::Array(ids)) => {
                            let mut docs = Vec::new();
                            for id in ids {
                                if let Some(doc) = fetch(id)? {
                                    docs.push(doc);
                                }
                            }
                            V::Array(docs)
                        }
                        Some(id) => match fetch(id)? {
                            Some(doc) => doc,
                            None => continue,
                        },
                        None => continue,
                    }
                }
            };
            found.insert((*name).into(), value);
        }
        let mut doc = row.clone();
        doc["$lookup"] = V::Object(found);
        Ok(doc)
    }
}
