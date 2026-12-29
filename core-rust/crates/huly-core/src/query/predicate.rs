// SPDX-License-Identifier: EPL-2.0
use super::*;
use regex::{Regex, RegexBuilder};
use std::borrow::Cow;

// getObjectValue reads numeric indices directly. A property on a list maps
// the remaining path across its members and concatenates list-valued results.
pub(super) fn resolve<'r>(row: &'r V, path: &str) -> Option<Cow<'r, V>> {
    let mut value = row;
    let mut rest = path;
    loop {
        let (key, tail) = rest.split_once('.').unwrap_or((rest, ""));
        value = match value {
            V::Array(items) if key == "length" => {
                return tail.is_empty().then(|| Cow::Owned(json!(items.len())));
            }
            V::Array(items) if key.bytes().all(|c| c.is_ascii_digit()) => {
                items.get(key.parse::<usize>().ok()?)?
            }
            V::Array(items) => {
                let mut values = Vec::with_capacity(items.len());
                for item in items {
                    match resolve(item, rest).map(Cow::into_owned).unwrap_or_default() {
                        V::Array(members) => values.extend(members),
                        scalar => values.push(scalar),
                    }
                }
                return Some(Cow::Owned(V::Array(values)));
            }
            _ => value.get(key)?,
        };
        if tail.is_empty() {
            return Some(Cow::Borrowed(value));
        }
        rest = tail;
    }
}

fn number(value: &V) -> Option<f64> {
    match value {
        V::Bool(b) => Some(f64::from(u8::from(*b))),
        V::Null => Some(0.),
        V::String(s) if s.trim().is_empty() => Some(0.),
        V::String(s) => s.trim().parse().ok(),
        _ => value.as_f64(),
    }
}
fn relation(a: &V, b: &V) -> Option<Ordering> {
    if a.is_string() && b.is_string() {
        return compare(a, b);
    }
    number(a)?.partial_cmp(&number(b)?)
}
fn member(value: &V, candidate: &V) -> bool {
    // MemDb uses includes on arrays, but loose scalar equality for $in/$nin.
    if let V::Array(items) = value {
        return items.contains(candidate);
    }
    if value.is_null() || candidate.is_null() || (value.is_string() && candidate.is_string()) {
        return value == candidate;
    }
    value == candidate || relation(value, candidate) == Some(Ordering::Equal)
}

#[derive(Clone, Copy)]
enum Bound {
    Eq,
    Gt,
    Ge,
    Lt,
    Le,
}
impl Bound {
    fn parse(s: &str) -> Result<Self> {
        Ok(match s {
            "$gt" => Self::Gt,
            "$gte" => Self::Ge,
            "$lt" => Self::Lt,
            "$lte" => Self::Le,
            _ => return Err(Error::Unsupported),
        })
    }
    fn accepts(self, ord: Ordering) -> bool {
        match self {
            Self::Eq => ord.is_eq(),
            Self::Gt => ord.is_gt(),
            Self::Ge => ord.is_ge(),
            Self::Lt => ord.is_lt(),
            Self::Le => ord.is_le(),
        }
    }
}
enum Test<'a> {
    Equal(&'a V),
    NotEqual(&'a V),
    Compare(Bound, &'a V),
    Size(Bound, u64),
    In(&'a [V], bool),
    All(&'a [V]),
    Exists(bool),
    Match(Regex),
}

fn pattern(arg: &V, options: Option<&V>, like: bool) -> Result<Regex> {
    let (expr, flags) = match arg.as_object() {
        Some(fields)
            if !like
                && options.is_none()
                && fields
                    .keys()
                    .all(|k| matches!(k.as_str(), "$regex" | "$options")) =>
        {
            (&arg["$regex"], arg.get("$options"))
        }
        None => (arg, options),
        _ => return Err(Error::Input),
    };
    let flags = match flags {
        None => "",
        Some(v) => v.as_str().ok_or(Error::Input)?,
    };
    if flags
        .chars()
        .enumerate()
        .any(|(i, c)| !matches!(c, 'i' | 'm' | 's' | 'u') || flags[..i].contains(c))
    {
        return Err(Error::Input);
    }
    let raw = expr
        .as_str()
        .filter(|s| s.len() <= 4096)
        .ok_or(Error::Input)?;
    let expression = if like {
        format!(
            "^{}$",
            regex::escape(raw).replace('%', ".*").replace('_', ".")
        )
    } else {
        raw.to_owned()
    };
    RegexBuilder::new(&expression)
        .case_insensitive(like || flags.contains('i'))
        .multi_line(flags.contains('m'))
        .dot_matches_new_line(flags.contains('s'))
        .size_limit(1 << 20)
        .build()
        .map_err(|_| Error::Input)
}
impl<'a> Test<'a> {
    fn compile(query: &'a V) -> Result<Vec<Self>> {
        let Some(ops) = query
            .as_object()
            .filter(|m| m.keys().any(|k| k.starts_with('$')))
        else {
            return Ok(vec![Self::Equal(query)]);
        };
        let mut tests = Vec::with_capacity(ops.len());
        for (op, arg) in ops {
            let list = || arg.as_array().ok_or(Error::Input);
            tests.push(match op.as_str() {
                "$eq" => Self::Equal(arg),
                "$ne" => Self::NotEqual(arg),
                "$gt" | "$gte" | "$lt" | "$lte" if !arg.is_array() && !arg.is_object() => {
                    Self::Compare(Bound::parse(op)?, arg)
                }
                "$size" => {
                    let (bound, n) = if let Some(fields) = arg.as_object() {
                        if fields.len() != 1 {
                            return Err(Error::Input);
                        }
                        let (name, n) = fields.iter().next().ok_or(Error::Input)?;
                        (Bound::parse(name)?, n)
                    } else {
                        (Bound::Eq, arg)
                    };
                    Self::Size(bound, n.as_u64().ok_or(Error::Input)?)
                }
                "$in" | "$nin" => Self::In(list()?, op == "$in"),
                "$all" => Self::All(list()?),
                "$exists" => Self::Exists(arg.as_bool().ok_or(Error::Input)?),
                "$like" => Self::Match(pattern(arg, None, true)?),
                "$regex" => Self::Match(pattern(arg, ops.get("$options"), false)?),
                "$options" if ops.contains_key("$regex") => continue,
                _ => return Err(Error::Unsupported),
            })
        }
        Ok(tests)
    }
    fn accepts(&self, value: Option<&V>) -> bool {
        let a = value.unwrap_or(&V::Null);
        match self {
            Self::Equal(b) => {
                a == *b || (!b.is_array() && a.as_array().is_some_and(|xs| xs.contains(b)))
            }
            Self::NotEqual(b) => a != *b,
            Self::Compare(op, b) => value
                .and_then(|v| relation(v, b))
                .is_some_and(|o| op.accepts(o)),
            Self::Size(op, n) => a
                .as_array()
                .is_some_and(|xs| op.accepts((xs.len() as u64).cmp(n))),
            Self::Exists(present) => value.is_some() == *present,
            Self::In(list, want) => list.iter().any(|v| member(a, v)) == *want,
            Self::All(list) => a
                .as_array()
                .is_some_and(|xs| list.iter().all(|v| xs.contains(v))),
            Self::Match(re) => a.as_str().is_some_and(|s| re.is_match(s)),
        }
    }
}

enum Clause<'a> {
    Field(String, Vec<Test<'a>>),
    Group(bool, Vec<Filter<'a>>),
}
pub(crate) struct Filter<'a>(Vec<Clause<'a>>);
impl<'a> Filter<'a> {
    pub(crate) fn compile(query: &'a V, depth: usize) -> Result<Self> {
        if depth > 32 {
            return Err(Error::Input);
        }
        let mut clauses = vec![];
        for (key, value) in object(query)? {
            clauses.push(match key.as_str() {
                "$or" | "$and" => {
                    let sub = value
                        .as_array()
                        .ok_or(Error::Input)?
                        .iter()
                        .map(|q| Self::compile(q, depth + 1))
                        .collect::<Result<_>>()?;
                    Clause::Group(key == "$or", sub)
                }
                _ if key.starts_with('$') && !key.starts_with("$lookup.") => {
                    return Err(Error::Unsupported);
                }
                _ => Clause::Field(path(key)?.replace("\\$", "$"), Test::compile(value)?),
            })
        }
        Ok(Self(clauses))
    }
    pub(super) fn needs_joins(&self) -> bool {
        self.0.iter().any(|c| match c {
            Clause::Field(key, _) => key.starts_with("$lookup."),
            Clause::Group(_, sub) => sub.iter().any(Self::needs_joins),
        })
    }
    pub(crate) fn accepts(&self, doc: &V) -> bool {
        self.0.iter().all(|clause| match clause {
            Clause::Field(key, tests) => {
                let value = resolve(doc, key);
                tests.iter().all(|test| test.accepts(value.as_deref()))
            }
            Clause::Group(true, filters) => filters.iter().any(|f| f.accepts(doc)),
            Clause::Group(false, filters) => filters.iter().all(|f| f.accepts(doc)),
        })
    }
}
