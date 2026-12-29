#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/ndk-env.sh
dest="$PWD/target/android"
mkdir -p "$dest/jniLibs"
cargo ndk -P 26 -t arm64-v8a -t armeabi-v7a -t x86_64 -o "$dest/jniLibs" build --locked --lib --release -p huly-uniffi
for arch in arm64-v8a armeabi-v7a x86_64; do
  so="$dest/jniLibs/$arch/libhuly_uniffi.so"
  test -s "$so"
  llvm-readelf --dyn-syms --wide "$so" > "$dest/$arch.symbols"
  grep -q 'Java_io_huly_android_core_enginebridge_AndroidTrust_initialize' "$dest/$arch.symbols"
  grep -q 'uniffi_huly_uniffi_fn_constructor_engine_open' "$dest/$arch.symbols"
  grep -q 'uniffi_huly_uniffi_fn_method_session_refresh_cache' "$dest/$arch.symbols"
  python3 - "$arch" "$so" <<'PY'
import subprocess,sys
headers=subprocess.check_output(["llvm-readelf","-lW",sys.argv[2]],text=True)
alignments=[int(row.split()[-1],0) for row in headers.splitlines() if row.strip().startswith("LOAD")]
assert alignments and (sys.argv[1]=="armeabi-v7a" or min(alignments)>=16384),alignments
print(sys.argv[1],alignments)
PY
done
cargo metadata --locked --format-version 1 | python3 -c '
import json,sys,shutil,pathlib
root=pathlib.Path(next(p["manifest_path"] for p in json.load(sys.stdin)["packages"] if p["name"]=="rustls-platform-verifier-android")).parent
shutil.copytree(root/"maven","target/android/maven",dirs_exist_ok=True)'
if [[ ! -f "$dest/kotlin/io/huly/android/nativebridge/huly_uniffi.kt" || "${REGENERATE_BINDINGS:-1}" == 1 ]]; then scripts/generate.sh; fi
(cd "$dest" && sha256sum jniLibs/*/*.so kotlin/io/huly/android/nativebridge/huly_uniffi.kt > SHA256SUMS && sha256sum -c SHA256SUMS)
