#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
sdk_dir=app/libs
mkdir -p "$sdk_dir"
download=$(mktemp "$sdk_dir/.glyph-sdk.XXXXXXXX")
trap 'rm -f "$download"' EXIT
curl --fail --silent --show-error --location \
    'https://raw.githubusercontent.com/Nothing-Developer-Programme/Glyph-Developer-Kit/8ee807a9312a640b0d43051450924e3446bc1d78/sdk/glyph-matrix-sdk-2.0.aar' \
    --output "$download"
printf '%s  %s\n' '329393019db5f0f987c6245855d13fa273d06756c68829ca0f6ae686ba336da1' "$download" | sha256sum --check
mv "$download" "$sdk_dir/glyph-matrix-sdk-2.0.aar"
