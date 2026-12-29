#!/usr/bin/env bash
# SPDX-License-Identifier: EPL-2.0
set -euo pipefail
cd "$(dirname "$0")/.."
destination="${CARGO_TARGET_DIR:-target}/stress"
mkdir -p "$destination"
cold="$destination/collaboration-scale.jsonl"
prefix="$destination/search-scale.jsonl"

# Keep both results for diagnosis even if one of the timing assertions fails.
rc=0
cargo run --locked --release -p huly-storage --example collaboration_scale | tee "$cold" || rc=1
cargo run --locked --release -p huly-storage --example search_scale | tee "$prefix" || rc=1
python3 - "$cold" "$prefix" <<'PY'
from pathlib import Path
import json
import sys

if not __debug__:
    raise RuntimeError("Python assertions must be enabled")

def check(file, limits):
    seed, *rows = [json.loads(line) for line in Path(file).read_text().splitlines()]
    assert seed["rows"] == 100000
    for result in rows:
        name = result["operation"]
        threshold = limits.pop(name)
        assert result["samples"] == 100
        assert 0 < result["p50_us"] <= result["p95_us"] <= result["p99_us"] <= result["max_us"]
        assert result["p99_us"] < threshold, name
        print(f"{name}: p95 {result['p95_us']/1000:.3f} ms, p99 {result['p99_us']/1000:.3f} ms")
    assert not limits, limits

check(sys.argv[1], {"issue board": 15000, "filtered issues": 15000, "projected issues": 15000, "conversation": 15000, "fts5 prefix": 25000})
check(sys.argv[2], {"workspace prefix": 25000, "issue prefix": 25000,
                    "numeric prefix": 25000, "specific prefix": 25000})
PY
exit "$rc"
