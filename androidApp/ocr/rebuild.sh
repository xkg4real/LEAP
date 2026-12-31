#!/usr/bin/env bash
# Linux x86_64. Use a clean tree so no object file can come from another NDK.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
ndk=$(cd "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME to Android NDK r27d}" && pwd)
grep -qx 'Pkg.Revision = 27.3.13750724' "$ndk/source.properties"
source_commit=02a95faf971e663a42f4419f3092eb9faeb33376
source_sha=8ba0dd15396e7c9827084376aeae81617cb0a998a7b25bc657007009af712005
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
if [[ $# -gt 0 ]]; then
    cp "$1" "$work/tess-two.tar.gz"
else
    curl -fsSL "https://codeload.github.com/rmtheis/tess-two/tar.gz/$source_commit" -o "$work/tess-two.tar.gz"
fi
cd "$work"
echo "$source_sha  tess-two.tar.gz" | sha256sum --check -
tar -xzf tess-two.tar.gz
cd "tess-two-$source_commit/tess-two"
"$ndk/ndk-build" -j"${JOBS:-2}" APP_PLATFORM=android-26 APP_ABI=x86_64 APP_SUPPORT_FLEXIBLE_PAGE_SIZES=true
PYTHONPATH="$here" python3 -B - <<'PY'
import pathlib
import zipfile
from verify import LIBRARIES, verify_elf

with zipfile.ZipFile("x86_64.zip", "w") as archive:
    for name in sorted(LIBRARIES):
        data = pathlib.Path("libs/x86_64", name).read_bytes()
        verify_elf(name, data)
        # Fixed filenames, order and timestamps.
        archive.writestr(zipfile.ZipInfo("jni/x86_64/" + name), data,
                         compress_type=zipfile.ZIP_DEFLATED, compresslevel=9)
PY
sha256sum x86_64.zip
mv x86_64.zip "$here/"
