#!/usr/bin/env bash
# Build from the project root with a user-managed signing key outside the repository.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ANDROID_HOME:?Set ANDROID_HOME to your SDK directory}"
tools="${ANDROID_HOME}/build-tools/35.0.0"
keydir="${GLYPH_SIGNING_DIR:-$HOME/.android/glyphcodex}"
[[ -r "$keydir/signing.p12" && -r "$keydir/password" ]] || {
    echo "Missing signing.p12 or password in GLYPH_SIGNING_DIR" >&2
    exit 1
}
"${GRADLE_CMD:-./gradlew}" "$@" testDebugUnitTest assembleRelease lintRelease
tmp=$(mktemp -d ./.release.XXXXXXXX)
trap 'rm -rf "$tmp"' EXIT
apk="$tmp/GLYMIT.apk"
"$tools/apksigner" sign --ks "$keydir/signing.p12" --ks-pass "file:$keydir/password" \
    --v4-signing-enabled false --out "$apk" app/build/outputs/apk/release/app-release-unsigned.apk
"$tools/apksigner" verify --verbose "$apk"
"$tools/zipalign" -c -P 16 4 "$apk"
"$tools/aapt" dump badging "$apk" > "$tmp/package"
"$tools/aapt" dump xmltree "$apk" AndroidManifest.xml >> "$tmp/package"
grep "^package: name='io.glyphcodex'" "$tmp/package"
if grep -Eq 'application-debuggable|BIND_DEVICE_ADMIN|BIND_NOTIFICATION_LISTENER_SERVICE' "$tmp/package"; then
    echo "Unexpected release manifest" >&2
    exit 1
fi
cert() {
    "$tools/apksigner" verify --print-certs "$1" | grep 'certificate SHA-256 digest:'
}
output=dist/GLYMIT.apk
for previous_apk in "$output" GLYMIT.apk dist/legacy/GlyphCodex.apk GlyphCodex.apk; do
    [[ -f "$previous_apk" ]] || continue
    old=$(cert "$previous_apk")
    new=$(cert "$apk")
    [[ "$old" = "$new" ]] || { echo "Signing certificate changed" >&2; exit 1; }
    break
done
python3 - "$apk" <<'PY'
from pathlib import Path
from sys import argv
from zipfile import ZipFile
import xml.etree.ElementTree as ET
reports = [ET.parse(p).getroot() for p in Path('app/build/test-results/testDebugUnitTest').glob('TEST-*.xml')]
if not reports or any(int(r.get(k)) for r in reports for k in ['errors', 'failures', 'skipped']):
    raise SystemExit('Missing or incomplete unit test run')
print(sum(int(r.get('tests')) for r in reports), 'unit tests passed')
with ZipFile(argv[1]) as archive:
    if archive.testzip():
        raise SystemExit('Corrupt APK')
    for name in archive.namelist():
        if name.endswith(('.p12', '.jks', 'local.properties')):
            raise SystemExit('Unexpected private file')
        if name.endswith('.dex'):
            data = archive.read(name)
            if any(marker in data for marker in [b'Try demo', b'Exit demo', b'getDemo', b'setDemo']):
                raise SystemExit('Unexpected simulation controls')
PY
mkdir -p dist
mv "$apk" "$output"
sha256sum "$output"
