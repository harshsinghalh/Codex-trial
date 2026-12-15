#!/usr/bin/env bash
# Exact dependency versions from the successful Bare native retrofit build.
set -euo pipefail
out="$1"
mkdir -p "$out"
fetch() {
  local rel="$1"; shift
  local name="${rel##*/}" base expected
  for base in "$@"; do
    if curl -fsSL --connect-timeout 15 --max-time 60 --retry 2 --retry-delay 2 "$base/$rel" -o "$out/$name.tmp" &&
       curl -fsSL --connect-timeout 15 --max-time 40 --retry 1 "$base/$rel.sha1" -o "$out/$name.sha1.tmp"; then
      expected="$(grep -Eio '[0-9a-f]{40}' "$out/$name.sha1.tmp" | head -n1 || true)"
      if [ "${#expected}" = 40 ] && printf '%s  %s\n' "$expected" "$out/$name.tmp" | sha1sum -c -; then
        mv "$out/$name.tmp" "$out/$name"
        rm -f "$out/$name.sha1.tmp"
        jar tf "$out/$name" >/dev/null
        sha256sum "$out/$name"
        return 0
      fi
    fi
    rm -f "$out/$name.tmp" "$out/$name.sha1.tmp"
  done
  echo "Dependency download or checksum failed: $rel" >&2
  return 1
}
fetch com/android/tools/smali/smali-dexlib2/3.0.9/smali-dexlib2-3.0.9.jar https://dl.google.com/dl/android/maven2
central=(https://repo.maven.apache.org/maven2 https://maven-central.storage-download.googleapis.com/maven2 https://repo1.maven.org/maven2)
for rel in \
  com/google/guava/guava/31.1-android/guava-31.1-android.jar \
  com/google/guava/failureaccess/1.0.1/failureaccess-1.0.1.jar \
  com/google/guava/listenablefuture/9999.0-empty-to-avoid-conflict-with-guava/listenablefuture-9999.0-empty-to-avoid-conflict-with-guava.jar \
  com/google/code/findbugs/jsr305/3.0.2/jsr305-3.0.2.jar \
  org/checkerframework/checker-qual/3.12.0/checker-qual-3.12.0.jar \
  com/google/errorprone/error_prone_annotations/2.11.0/error_prone_annotations-2.11.0.jar \
  com/google/j2objc/j2objc-annotations/1.3/j2objc-annotations-1.3.jar; do
  fetch "$rel" "${central[@]}"
done

manifest="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/DEX-DEPS-SHA256.txt"
(cd "$out" && sha256sum -c "$manifest")
