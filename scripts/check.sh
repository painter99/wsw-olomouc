#!/bin/bash
set -euo pipefail

# Run from the repository root, no matter where the script is invoked from.
ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

# The repo has no local.properties; point Gradle at the local Android SDK instead.
if [[ -d /opt/android-sdk ]]; then
    export ANDROID_HOME="${ANDROID_HOME:-/opt/android-sdk}"
fi

echo "== check: unit tests (ANDROID_HOME=${ANDROID_HOME:-<unset>}) =="

if ./gradlew testDebugUnitTest --console=plain; then
    echo "CHECK OK"
    exit 0
else
    rc=$?
    echo "CHECK FAIL (exit $rc)"
    exit "$rc"
fi
