#!/usr/bin/env bash
# hub/gate.sh — the deterministic quality gate. Exit code 0 means pass.
#
# Usage:  hub/gate.sh [project-dir]
# Change what it runs with GATE_TASKS, e.g. GATE_TASKS="assembleDebug testDebugUnitTest"
# (instrumented tests need a device or emulator, so they are not part of the default gate).

set -o pipefail
dir="${1:-.}"
cd "$dir" || exit 2
[ -x ./gradlew ] || { echo "gate: no executable ./gradlew in $PWD" >&2; exit 2; }
tasks="${GATE_TASKS:-assembleDebug testDebugUnitTest lintDebug}"
echo "gate: ./gradlew $tasks (in $PWD)"
# shellcheck disable=SC2086  # splitting the task list into words is intended
exec ./gradlew --console=plain $tasks
