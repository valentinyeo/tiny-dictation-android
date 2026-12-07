#!/usr/bin/env bash
set -euo pipefail

RUN_ID="${1:-}"
REPO="${2:-valentinyeo/tiny-dictation-android}"

if [ -z "$RUN_ID" ]; then
  echo "Usage: tools/verify-apk.sh <github-actions-run-id> [owner/repo]" >&2
  exit 2
fi

WORKDIR="$(mktemp -d)"
trap 'rm -rf "$WORKDIR"' EXIT

gh run download "$RUN_ID" --repo "$REPO" -n release-apk-arm64 -D "$WORKDIR"
APK="$(find "$WORKDIR" -name '*.apk' -print -quit)"
if [ -z "$APK" ] || [ ! -f "$APK" ]; then
  echo "FAIL: no APK found in release-apk-arm64 artifact for run $RUN_ID" >&2
  exit 1
fi

SIZE_BYTES="$(stat -c%s "$APK")"
SIZE_MB="$(python3 -c "print(f'{$SIZE_BYTES / (1024*1024):.2f}')")"
echo "APK=$APK SIZE_MB=$SIZE_MB"

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
python3 "$SCRIPT_DIR/check_release_apk_signer.py" "$APK"

python3 - "$APK" <<'PY'
import sys, zipfile
apk = sys.argv[1]
with zipfile.ZipFile(apk) as z:
    names = z.namelist()
    libs = sorted(n for n in names if n.startswith("lib/"))
    has_dex = any(n.endswith(".dex") for n in names)
    has_manifest = "AndroidManifest.xml" in names
    print(f"MANIFEST={has_manifest} DEX={has_dex} NATIVE_LIBS={len(libs)}")
    for lib in libs[:20]:
        print(f"  {lib}")
    if not (has_manifest and has_dex):
        sys.exit(1)
PY

if command -v adb >/dev/null 2>&1; then
  if adb devices 2>/dev/null | awk 'NR>1 && $2=="device" {found=1} END {exit !found}'; then
    adb install -r "$APK"
    adb shell ime list -s | grep -q "com.tinydictation.android/.service.DictationKeyboardService"
    echo "ADB_DOCTOR=ok"
  else
    echo "ADB_DOCTOR=skipped (no attached device)"
  fi
fi
echo "VERIFY_APK=ok"
