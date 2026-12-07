#!/usr/bin/env bash
# Offline safety test for scripts/e2e-applock.sh and scripts/e2e-settings.sh. No device, no
# emulator and no real adb: every run points ANDROID_HOME at a temporary directory whose
# platform-tools/adb is scripts/tests/fake-adb.
#
# The assertions are about which adb commands the walkthroughs send, not about how many of
# their steps pass. The fixed UI dump in scripts/tests/fake-ui.xml contains the strings the
# scripts look for, so some steps report FAIL on purpose (for example a check that no lock
# screen may be showing, or a FLAG_SECURE loop). That is expected and does not fail this test.
# The auto-lock "Immediately" option is left out of the dump: with it present, two mutually
# exclusive polling loops would both spin to their 15-second deadline and push this test past
# its two-minute budget.
#
# Scenarios:
#   A  real device, PIGY_E2E_REAL_DEVICE unset: both scripts refuse (exit 2) and only send
#      read-only adb commands
#   B  real device with PIGY_E2E_REAL_DEVICE=1: both scripts reach the summary; locksettings is
#      only read with get-disabled, nothing is typed, steps 10 and 11 are skipped, and the four
#      changed settings are restored with their original values
#   C  two devices without ANDROID_SERIAL: both scripts refuse and only send read-only commands
#   D  emulator: the emulator path is intact - the PIN is typed, the screen lock is cleared and
#      set again, and steps 10 and 11 report a result instead of a skip
#   E  real device with the opt-in but no screen lock: the prerequisite fails, nothing sets a
#      PIN and the app data is not cleared
#   F  an adb daemon that still runs mDNS discovery: the preflight restarts it (kill-server and
#      start-server, local daemon only) and the walkthrough still reaches its summary
#   Guards  the walkthrough scripts contain no direct credential command, and the two wrappers
#      in e2e-common.sh refuse outside emulator mode without sending anything
#   Flags  FLAG_SECURE detection accepts the symbolic flag names the emulator prints and the
#      hexadecimal number some devices print
#
# The walkthroughs sleep for up to 65 seconds; a no-op `sleep` placed early on PATH keeps this
# test under two minutes.

set -u

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_DIR="$(cd "$SCRIPT_DIR/../.." && pwd)"
FAKE_ADB="$SCRIPT_DIR/fake-adb"
UI_XML="$SCRIPT_DIR/fake-ui.xml"
COMMON="$REPO_DIR/scripts/e2e-common.sh"

WORK_DIR="$(mktemp -d "${TMPDIR:-/tmp}/pigy-e2e-safety.XXXXXX")" || exit 1
RESULTS_DIR="$WORK_DIR/results"
mkdir -p "$RESULTS_DIR" "$WORK_DIR/bin" "$WORK_DIR/android-home/platform-tools"
ln -s "$FAKE_ADB" "$WORK_DIR/android-home/platform-tools/adb"
printf '#!/bin/sh\nexit 0\n' > "$WORK_DIR/bin/sleep"
chmod +x "$WORK_DIR/bin/sleep"

cleanup() {
    rm -rf "${WORK_DIR:?}"
}
trap cleanup EXIT

export ANDROID_HOME="$WORK_DIR/android-home"
export PATH="$WORK_DIR/bin:$PATH"

# The fake adb reports these as the original device settings (see fake-adb); scenario B checks
# that the walkthroughs write the same values back on exit.
INITIAL_SCREEN_OFF_TIMEOUT=60000
INITIAL_STAY_ON=7
INITIAL_ACCEL_ROTATION=1
INITIAL_USER_ROTATION=0

FAILURES=0
RUN_STATUS=0
RUN_OUT=""
RUN_LOG=""
RUN_CMD=""

fail() {
    FAILURES=$((FAILURES + 1))
    echo "FAIL: $*" >&2
}

# The walkthroughs must only ever see the fake adb.
check_adb_is_fake() {
    local adb="$ANDROID_HOME/platform-tools/adb"
    if [ ! -L "$adb" ] || [ "$(readlink "$adb")" != "$FAKE_ADB" ]; then
        echo "SAFETY: $adb is not the fake adb; refusing to run" >&2
        exit 1
    fi
}

configure_device() {
    FAKE_EMULATOR="$1"
    FAKE_DEVICE_COUNT="$2"
    FAKE_LOCK="$3"
    FAKE_KEYGUARD=0
    FAKE_UI_XML="$UI_XML"
    export FAKE_EMULATOR FAKE_DEVICE_COUNT FAKE_LOCK FAKE_KEYGUARD FAKE_UI_XML
}

# run_walkthrough <script relative to the repository root> <label>
run_walkthrough() {
    check_adb_is_fake
    RUN_LOG="$RESULTS_DIR/$2.log"
    RUN_CMD="$RESULTS_DIR/$2.cmd"
    RUN_OUT="$RESULTS_DIR/$2.out"
    rm -f "$RUN_LOG" "$RUN_CMD"
    export FAKE_ADB_LOG="$RUN_LOG"
    bash "$REPO_DIR/$1" > "$RUN_OUT" 2>&1
    RUN_STATUS=$?
    # The fake adb prefixes every line with the ANDROID_SERIAL it saw; the command assertions
    # run on the stripped copy, the serial check on the raw log.
    if [ -f "$RUN_LOG" ]; then
        sed 's/^[^|]*|//' "$RUN_LOG" > "$RUN_CMD"
    else
        : > "$RUN_CMD"
    fi
}

assert_status() {
    if [ "$RUN_STATUS" -ne "$2" ]; then
        fail "$1: expected exit status $2, got $RUN_STATUS"
    fi
}

assert_nonzero_status() {
    if [ "$RUN_STATUS" -eq 0 ]; then
        fail "$1: expected a non-zero exit status, got 0"
    fi
}

assert_out_has() {
    if ! grep -qF -- "$2" "$RUN_OUT"; then
        fail "$1: output does not contain: $2"
    fi
}

assert_log_has() {
    if ! grep -qF -- "$2" "$RUN_CMD"; then
        fail "$1: adb log does not contain: $2"
    fi
}

assert_log_missing() {
    if grep -qF -- "$2" "$RUN_CMD"; then
        fail "$1: adb log must not contain: $2"
    fi
}

# Nothing may change device state before the preflight passes. mDNS checking, restarting the
# local adb daemon and the authentication vibration (only sent after the preflight passed on a
# real device) are allowed: they do not change device state.
assert_read_only_commands() {
    local bad
    bad=$(grep -vE '^(devices|wait-for-device|start-server|kill-server|mdns check|shell cmd vibrator_manager synced -f oneshot 300|shell getprop )' "$RUN_CMD" || true)
    if [ -n "$bad" ]; then
        fail "$1: only read-only adb commands were expected; found: $(printf '%s' "$bad" | tr '\n' ';')"
    fi
}

# On a real device locksettings may only be read, and only with get-disabled.
assert_locksettings_only_get_disabled() {
    local bad
    bad=$(grep 'locksettings' "$RUN_CMD" | grep -v 'locksettings get-disabled' || true)
    if [ -n "$bad" ]; then
        fail "$1: locksettings must only be read with get-disabled; found: $(printf '%s' "$bad" | tr '\n' ';')"
    fi
    if ! grep -q 'locksettings get-disabled' "$RUN_CMD"; then
        fail "$1: the screen-lock state was never read"
    fi
}

# The four settings the walkthroughs change must be written back with the original values, and
# the uiautomator dump must be deleted, at the very end of the run.
assert_restores_settings() {
    local tail_lines
    tail_lines=$(tail -8 "$RUN_CMD")
    local expected
    for expected in \
        "shell settings put system screen_off_timeout $INITIAL_SCREEN_OFF_TIMEOUT" \
        "shell settings put global stay_on_while_plugged_in $INITIAL_STAY_ON" \
        "shell settings put system accelerometer_rotation $INITIAL_ACCEL_ROTATION" \
        "shell settings put system user_rotation $INITIAL_USER_ROTATION"; do
        if ! printf '%s\n' "$tail_lines" | grep -Fxq -- "$expected"; then
            fail "$1: the original setting was not restored at the end: $expected"
        fi
    done
    if [ "$(tail -1 "$RUN_CMD")" != "shell rm -f /sdcard/pigy-ui.xml" ]; then
        fail "$1: the uiautomator dump file was not removed at the end"
    fi
}

# The walkthrough scripts must not send a credential command themselves; only the wrappers in
# e2e-common.sh may. The wrapper name starts with "emulator_", so the boundary keeps
# "emulator_locksettings set-pin" from counting as a direct command.
assert_no_direct_credential_commands() {
    local bad
    bad=$(grep -nE '(^|[^[:alnum:]_])(locksettings (set-pin|clear|verify)|input text)' \
        "$REPO_DIR/scripts/e2e-applock.sh" "$REPO_DIR/scripts/e2e-settings.sh" || true)
    if [ -n "$bad" ]; then
        fail "the walkthroughs must not run credential commands directly: $(printf '%s' "$bad" | tr '\n' ';')"
    fi
}

# In e2e-common.sh the credential command text may only live inside the two wrappers.
assert_credential_commands_in_wrappers() {
    local ranges
    ranges=$(awk '
        index($0, "emulator_locksettings() {") == 1 {start = NR; next}
        index($0, "emulator_type_pin() {") == 1 {start = NR; next}
        start && $0 == "}" {print start ":" NR; start = 0}
    ' "$COMMON")
    local count
    count=$(printf '%s\n' "$ranges" | grep -c . || true)
    if [ "$count" -ne 2 ]; then
        fail "e2e-common.sh: could not find both credential wrappers (found $count)"
        return
    fi
    local hits line range in_range start end
    hits=$(grep -nE '(^|[^[:alnum:]_])(locksettings (set-pin|clear|verify)|input text)' "$COMMON" | cut -d: -f1 || true)
    for line in $hits; do
        in_range=0
        for range in $ranges; do
            start=${range%%:*}
            end=${range##*:}
            if [ "$line" -ge "$start" ] && [ "$line" -le "$end" ]; then
                in_range=1
            fi
        done
        if [ "$in_range" -ne 1 ]; then
            fail "e2e-common.sh: credential command text outside the wrappers on line $line"
        fi
    done
}

# Once the target is detected, every adb call must carry that serial, so a different device
# plugged in later cannot take over.
assert_target_pinned() {
    local label="$1"
    local serial="$2"
    if ! grep -q '|devices$' "$RUN_LOG"; then
        fail "$label: the fake adb never saw adb devices"
        return
    fi
    local bad
    bad=$(awk -F'|' -v want="$serial" '
        $2 == "devices" {seen = 1; next}
        seen && $1 != want {print}
    ' "$RUN_LOG")
    if [ -n "$bad" ]; then
        fail "$label: adb calls after device detection did not carry ANDROID_SERIAL=$serial: $(printf '%s' "$bad" | tr '\n' ';')"
    fi
}

# The credential wrappers refuse outside emulator mode and send nothing.
scenario_credential_guards() {
    echo "== Guards: the credential wrappers refuse outside emulator mode"
    check_adb_is_fake
    local log="$RESULTS_DIR/guards.log"
    local status
    export FAKE_ADB_LOG="$log"
    rm -f "$log"
    (
        SCRIPT_DIR="$REPO_DIR/scripts"
        . "$COMMON"
        TARGET_MODE=real
        emulator_locksettings verify --old 1234
    ) >/dev/null 2>&1
    status=$?
    if [ "$status" -ne 3 ]; then
        fail "guards: emulator_locksettings must exit 3 in real-device mode, got $status"
    fi
    if [ -s "$log" ]; then
        fail "guards: emulator_locksettings sent commands in real-device mode"
    fi
    rm -f "$log"
    (
        SCRIPT_DIR="$REPO_DIR/scripts"
        . "$COMMON"
        TARGET_MODE=real
        emulator_type_pin
    ) >/dev/null 2>&1
    status=$?
    if [ "$status" -ne 3 ]; then
        fail "guards: emulator_type_pin must exit 3 in real-device mode, got $status"
    fi
    if [ -s "$log" ]; then
        fail "guards: emulator_type_pin sent commands in real-device mode"
    fi
}

# The FLAG_SECURE check must accept the symbolic names the emulator prints and the hex number
# some devices print.
scenario_flag_secure() {
    echo "== Flags: FLAG_SECURE detection accepts symbolic and hex window flags"
    local expected line status
    while IFS='|' read -r expected line; do
        (
            SCRIPT_DIR="$REPO_DIR/scripts"
            . "$COMMON"
            window_flags_have_secure "$line"
        ) >/dev/null 2>&1
        status=$?
        if [ "$status" -ne "$expected" ]; then
            fail "FLAG_SECURE detection: '$line' should exit $expected, got $status"
        fi
    done <<'CASES'
0|      fl=81812100
1|      fl=81810100
0|    fl=SECURE LAYOUT_IN_SCREEN
1|    fl=NOT_FOCUSABLE SHOW_WHEN_LOCKED
CASES
}

scenario_a() {
    echo "== A: real device, PIGY_E2E_REAL_DEVICE unset"
    configure_device 0 1 set
    unset PIGY_E2E_REAL_DEVICE
    unset ANDROID_SERIAL
    export FAKE_SECURE_FLAG=1
    local script label
    for script in scripts/e2e-applock.sh scripts/e2e-settings.sh; do
        label="A-$(basename "${script%.sh}")"
        run_walkthrough "$script" "$label"
        assert_status "$label" 2
        assert_read_only_commands "$label"
    done
}

scenario_b() {
    echo "== B: real device with PIGY_E2E_REAL_DEVICE=1"
    configure_device 0 1 set
    export ANDROID_SERIAL=FAKEDEVICE01
    export PIGY_E2E_REAL_DEVICE=1

    export FAKE_SECURE_FLAG=1
    run_walkthrough scripts/e2e-applock.sh B-applock
    assert_out_has B-applock "summary: "
    assert_out_has B-applock "SKIP: step 10"
    assert_out_has B-applock "SKIP: step 11"
    assert_locksettings_only_get_disabled B-applock
    assert_log_missing B-applock "input text"
    assert_log_has B-applock "shell cmd vibrator_manager synced -f oneshot 300"
    assert_restores_settings B-applock

    export FAKE_SECURE_FLAG=0
    run_walkthrough scripts/e2e-settings.sh B-settings
    assert_out_has B-settings "summary: "
    assert_locksettings_only_get_disabled B-settings
    assert_log_missing B-settings "input text"
    assert_log_has B-settings "shell cmd vibrator_manager synced -f oneshot 300"
    assert_restores_settings B-settings
}

scenario_c() {
    echo "== C: two devices, ANDROID_SERIAL unset"
    configure_device 0 2 set
    unset ANDROID_SERIAL
    unset PIGY_E2E_REAL_DEVICE
    export FAKE_SECURE_FLAG=0
    local script label
    for script in scripts/e2e-applock.sh scripts/e2e-settings.sh; do
        label="C-$(basename "${script%.sh}")"
        run_walkthrough "$script" "$label"
        assert_nonzero_status "$label"
        assert_read_only_commands "$label"
        assert_out_has "$label" "set ANDROID_SERIAL"
    done
}

scenario_d() {
    echo "== D: emulator"
    configure_device 1 1 set
    unset ANDROID_SERIAL
    unset PIGY_E2E_REAL_DEVICE

    export FAKE_SECURE_FLAG=1
    run_walkthrough scripts/e2e-applock.sh D-applock
    assert_target_pinned D-applock FAKEDEVICE01
    assert_log_missing D-applock "shell cmd vibrator_manager"
    assert_out_has D-applock "summary: "
    assert_log_has D-applock "input text 1234"
    assert_log_has D-applock "locksettings clear --old 1234"
    assert_log_has D-applock "locksettings set-pin 1234"
    if grep -qF "SKIP: step 10" "$RUN_OUT"; then
        fail "D-applock: step 10 must not be skipped on an emulator"
    fi
    if ! grep -Eq '^(PASS|FAIL): step 10' "$RUN_OUT"; then
        fail "D-applock: step 10 has no PASS or FAIL line"
    fi
    if grep -qF "SKIP: step 11" "$RUN_OUT"; then
        fail "D-applock: step 11 must not be skipped on an emulator"
    fi
    if ! grep -Eq '^(PASS|FAIL): step 11' "$RUN_OUT"; then
        fail "D-applock: step 11 has no PASS or FAIL line"
    fi

    export FAKE_SECURE_FLAG=0
    run_walkthrough scripts/e2e-settings.sh D-settings
    assert_target_pinned D-settings FAKEDEVICE01
    assert_log_missing D-settings "shell cmd vibrator_manager"
    assert_out_has D-settings "summary: "
    assert_log_has D-settings "input text 1234"
}

scenario_e() {
    echo "== E: real device with the opt-in but no screen lock"
    configure_device 0 1 none
    export ANDROID_SERIAL=FAKEDEVICE01
    export PIGY_E2E_REAL_DEVICE=1
    export FAKE_SECURE_FLAG=1
    local script label
    for script in scripts/e2e-applock.sh scripts/e2e-settings.sh; do
        label="E-$(basename "${script%.sh}")"
        run_walkthrough "$script" "$label"
        assert_nonzero_status "$label"
        assert_out_has "$label" "set a screen lock on the device first"
        assert_log_has "$label" "locksettings get-disabled"
        assert_log_missing "$label" "locksettings set-pin"
        assert_log_missing "$label" "pm clear"
        assert_log_missing "$label" "am start"
    done
}

scenario_f() {
    echo "== F: an adb daemon that still runs mDNS discovery"
    configure_device 0 1 set
    export FAKE_MDNS=on
    export ANDROID_SERIAL=FAKEDEVICE01
    export PIGY_E2E_REAL_DEVICE=1
    export FAKE_SECURE_FLAG=1
    run_walkthrough scripts/e2e-applock.sh F-applock
    assert_out_has F-applock "restarting the local adb daemon"
    assert_log_has F-applock "mdns check"
    assert_log_has F-applock "kill-server"
    assert_log_has F-applock "start-server"
    assert_out_has F-applock "summary: "
    unset FAKE_MDNS
}

main() {
    local started
    started=$(date +%s)
    check_adb_is_fake
    echo "offline e2e safety test ($(date '+%F %T'))"
    echo "fake adb: $ANDROID_HOME/platform-tools/adb -> $FAKE_ADB"

    assert_no_direct_credential_commands
    assert_credential_commands_in_wrappers
    scenario_credential_guards
    scenario_flag_secure

    scenario_a
    scenario_b
    scenario_c
    scenario_d
    scenario_e
    scenario_f

    echo "----------------------------------------"
    echo "elapsed: $(($(date +%s) - started))s"
    if [ "$FAILURES" -ne 0 ]; then
        echo "safety test: $FAILURES assertion(s) failed"
        return 1
    fi
    echo "safety test: all scenarios passed"
    return 0
}

main
