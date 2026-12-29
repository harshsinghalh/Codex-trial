#!/usr/bin/env python3
# SPDX-License-Identifier: EPL-2.0
"""Validate local inventories against hash-pinned CycloneDX schemas. No remote schema resolution."""
import hashlib
import json
from pathlib import Path
import sys
from urllib.request import urlopen

from jsonschema import Draft7Validator
from referencing import Registry, Resource

SCHEMAS = {
    "bom-1.6.schema.json": "3e92dddbc30cf7f6a02b80f0942b1a4cfd4fb1c26f1dfc4310afa9d613cafb93",
    "spdx.schema.json": "baa9d3bd1ed57b6751b0887edead6b5063ff53ff7429cf85d476c6c94af0166e",
    "jsf-0.82.schema.json": "8bae002c25e723db7ee1f26afde680ae1a2b1a8f6b4b4b0fd65dc3becb090aae",
}


def validator():
    directory = Path(__file__).resolve().parents[1] / "target/inventory/schemas"
    directory.mkdir(exist_ok=True, parents=True)
    registry = Registry()
    for name, digest in SCHEMAS.items():
        path = directory / name
        if not path.exists():
            url = "https://raw.githubusercontent.com/CycloneDX/specification/1.6/schema/" + name
            with urlopen(url, timeout=60) as response:
                path.write_bytes(response.read())
        if hashlib.sha256(path.read_bytes()).hexdigest() != digest:
            raise ValueError(f"Unexpected schema for {name}")
        schema = json.loads(path.read_text())
        registry = registry.with_resource(schema["$id"], Resource.from_contents(schema))
    return Draft7Validator(json.loads((directory / "bom-1.6.schema.json").read_text()), registry=registry)


if __name__ == "__main__":
    if not sys.argv[1:]:
        raise SystemExit("Supply one or more inventory paths")
    check = validator()
    for file in map(Path, sys.argv[1:]):
        check.validate(json.loads(file.read_text()))
        print(file.name, "passed CycloneDX 1.6 schema validation")
