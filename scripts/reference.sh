#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p ref
fetch() {
  local folder="$1" archive="$2" checksum="$3"
  if [ ! -e "ref/$folder/.reference" ]; then
    local temp
    temp=$(mktemp -d)
    curl --fail --location --silent --show-error --retry 3 "https://codeload.github.com/hcengineering/$folder/tar.gz/$archive" -o "$temp/src.tgz"
    echo "$checksum  $temp/src.tgz" | sha256sum -c -
    mkdir "ref/$folder"
    tar xzf "$temp/src.tgz" -C "ref/$folder" --strip-components=1
    echo "$checksum" >"ref/$folder/.reference"
    rm "$temp/src.tgz"
    rmdir "$temp"
  fi
  grep -Fxq "$checksum" "ref/$folder/.reference"
}
fetch platform refs/tags/v0.7.426 c898138051cb08780d29cecb81cadd8ae55c7a249c1f8b8b52856172269dd20e
fetch huly-selfhost ca3808a57c83518b971343df7d073753f38796ed f3d6d902b4484d84f86454bd0fa1cb9ca424827981ef15ce8881fa8857b37c00
