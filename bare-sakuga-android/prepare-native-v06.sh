#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$ROOT"
echo "9380e78ff5f84ab842ac90d2dbbcd1aa1deb14939478557a4a0b6e37af44f4c4  native-build-source.tar.gz" | sha256sum -c
echo "ceb23e2b9e19230a5561b20a7884c66d4e4788100c10cccd7fdfe4b0d6a9230a  native-v06.patch.gz" | sha256sum -c
test ! -e src || { echo "Refusing to overwrite existing extracted source"; exit 2; }
mkdir src
tar -xzf native-build-source.tar.gz -C src
gzip -dc native-v06.patch.gz | (cd src && patch -p1 --batch --forward)
(cd src && patch -p1 --batch --forward < ../fix-shared-update-repo.patch)
cp exact-upstream-check.py src/scripts/check-exact-upstream.py
# Refresh the per-file manifest only after verifying both immutable source inputs.
(cd src && python3 - <<'PY'
from pathlib import Path
import hashlib
p = Path("SHA256SUMS-NATIVE.txt")
names = [line.split("  ", 1)[1] for line in p.read_text().splitlines()]
names.append("scripts/check-exact-upstream.py")
p.write_text("".join(hashlib.sha256(Path(name).read_bytes()).hexdigest() + "  " + name + "\n" for name in sorted(set(names))))
PY
sha256sum -c SHA256SUMS-NATIVE.txt)
