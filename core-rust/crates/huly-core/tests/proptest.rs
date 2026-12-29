// SPDX-License-Identifier: EPL-2.0
use huly_core::rank_between;
use proptest::prelude::*;
use serde_json::Value;
#[test]
fn reference_ranks() {
    let data: Value = serde_json::from_str(include_str!(
        "../../../../protocol-fixtures/golden/ranks.json"
    ))
    .unwrap();
    assert_eq!(rank_between(None, None).unwrap(), data["middle"]);
    assert_eq!(
        rank_between(data["ranks"][1].as_str(), data["ranks"][2].as_str()).unwrap(),
        data["between"]
    );
    assert!(rank_between(Some("bad"), None).is_err());
}
proptest! {
 #![proptest_config(ProptestConfig::with_cases(10000))]
 #[test]fn strict_order_after_inserts(places in prop::collection::vec(0usize..100000,2..48)){
  let mut list:Vec<String>=vec![];
  for n in places{
   let i=n%(list.len()+1);
   let mid=rank_between(i.checked_sub(1).map(|k|list[k].as_str()),list.get(i).map(|s|s.as_str())).unwrap();
   list.insert(i,mid);
   prop_assert!(list.windows(2).all(|w|w[0]<w[1]))
  }
 }
}
