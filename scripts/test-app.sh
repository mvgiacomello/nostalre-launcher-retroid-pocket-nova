#!/usr/bin/env bash
# The app's JVM tests (android/app/src/test), with the assets that a build packs: the start of the app, the worlds and
# several screens are only tested with them. Names what failed, and why, and what was skipped; with TEST_STRICT=1 a skip fails, but for
# RealServersTest, which needs servers for this machine and has its place in `make test-integration`.
# Usage: scripts/test-app.sh [Gradle options...]   (--tests '*SavesTest' runs one class)
set -euo pipefail
source "$(dirname "$0")/common.sh"
# android/app/build.gradle.kts takes them from out/build/apk, wherever OUT points
stage_assets "$ROOT/out/build/apk/assets"
results="$ROOT/android/app/build/test-results/testDebugUnitTest"
rm -rf "$results" # a build that stops before the tests must not show an earlier run's
status=0
( cd "$ROOT/android" && ./gradlew --quiet testDebugUnitTest "$@" ) || status=$?
python3 -I - "$results" <<'EOF' || [ "$status" -ne 0 ] || status=1
import glob, os, sys, xml.etree.ElementTree as xml
bad = 0
for path in sorted(glob.glob(os.path.join(sys.argv[1], "*.xml"))):
    for case in xml.parse(path).getroot().iter("testcase"):
        failed = case.find("failure")
        if failed is not None:
            print(f"FAILED  {case.get('classname').split('.')[-1]}.{case.get('name')}: {(failed.text or '')[:3000]}", file=sys.stderr)
        skipped = case.find("skipped")
        if skipped is None:
            continue
        name = case.get("classname").split(".")[-1]
        why = (skipped.get("message") or skipped.text or "").partition("\n")[0].partition("Exception: ")[2]
        print(f"SKIPPED  {name}.{case.get('name')}: {why}", file=sys.stderr)
        bad += name != "RealServersTest"
sys.exit(1 if bad and os.environ.get("TEST_STRICT") == "1" else 0)
EOF
exit "$status"
