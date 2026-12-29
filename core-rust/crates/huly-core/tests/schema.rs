// SPDX-License-Identifier: EPL-2.0
use huly_core::Schema;
use serde_json::{Value, json};

fn define(kind: &str, id: &str, fields: Value) -> Value {
    json!({"_class":"core:class:TxCreateDoc","objectClass":format!("core:class:{kind}"),
           "objectId":id,"attributes":fields})
}

#[test]
fn model_reduction_resolves_inherited_attributes_and_installed_mixin_only() {
    let log = vec![
        define("Class", "base", json!({"extends":"object"})),
        define("Class", "record", json!({"extends":"base"})),
        define("Mixin", "app:custom:Tag", json!({"extends":"base"})),
        define(
            "Attribute",
            "a",
            json!({"attributeOf":"base","name":"name","type":{"_class":"core:class:TypeString"}}),
        ),
        define(
            "Attribute",
            "b",
            json!({"attributeOf":"record","name":"name","hidden":true}),
        ),
        define(
            "Attribute",
            "c",
            json!({"attributeOf":"app:custom:Tag","name":"count","type":{"_class":"core:class:TypeNumber"}}),
        ),
        define(
            "Attribute",
            "d",
            json!({"attributeOf":"base","name":"deleted"}),
        ),
        json!({"_class":"core:class:TxUpdateDoc","objectClass":"core:class:Attribute","objectId":"c","operations":{"required":true}}),
        json!({"_class":"core:class:TxRemoveDoc","objectClass":"core:class:Attribute","objectId":"d"}),
    ];
    let (h, model) = Schema::replay(&log).unwrap();
    assert!(h.derived("record", "base"));
    let plain = model.describe("record", &[]).unwrap();
    assert_eq!(plain.as_array().unwrap().len(), 1);
    assert_eq!(plain[0]["hidden"], true);
    let with = model
        .describe(
            "record",
            &[
                "app:custom:Tag".into(),
                "app:custom:Tag".into(),
                "fake".into(),
            ],
        )
        .unwrap();
    assert_eq!(with.as_array().unwrap().len(), 2);
    assert_eq!(with[1]["mixin"], "app:custom:Tag");
    assert_eq!(with[1]["required"], true);
}

#[test]
fn a_cyclic_model_is_rejected() {
    assert!(
        Schema::replay(&[
            define("Class", "a", json!({"extends":"b"})),
            define("Class", "b", json!({"extends":"a"}))
        ])
        .is_err()
    );
}
