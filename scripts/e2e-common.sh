#!/usr/bin/env bash
# Shared helpers for the pigy end-to-end walkthroughs (scripts/e2e-applock.sh and
# scripts/e2e-settings.sh). This file is sourced, never run directly.
#
# Usage: bash scripts/e2e-applock.sh   or   bash scripts/e2e-settings.sh
#
# The target device is chosen with the standard ANDROID_SERIAL variable: every adb call goes
# through $ADB without -s, so adb itself applies the selection.
#
# The script decides whether the target is an emulator right at the start: ro.kernel.qemu=1,
# ro.boot.qemu=1, or ro.hardware being ranchu or goldfish. Anything else - including a property
# that cannot be read - is treated as a real device, because that is the safe direction.
#   emulator  The screen lock is PIN 1234. The script sets it when there is none, verifies it
#             when there is, types it into the system lock screen and into the app's
#             verification prompt, removes it in the invalidation step, and restores it on
#             exit.
#   real      The script never reads or writes screen-lock credentials and never types a PIN:
#             locksettings is only read with get-disabled. A device without a screen lock is a
#             failed prerequisite and is never given one. Every system verification prompt
#             waits for the owner to authenticate on the device, after the phone vibrates to
#             say it is time. The two steps that remove the screen lock are skipped. A real
#             device only runs with PIGY_E2E_REAL_DEVICE=1; otherwise the script exits with
#             status 2 before it changes anything.
#
# Environment variables:
#   ANDROID_SERIAL          target device, required when more than one device is connected
#   PIGY_E2E_REAL_DEVICE=1  allow a run on a real device
#   PIGY_E2E_AUTH_TIMEOUT   seconds to wait for a manual authentication (default 90)
#   PIGY_E2E_AUTH_CUE       optional local command run when it is time to authenticate
#
# Device settings changed temporarily and restored on exit, in both modes:
#   system screen_off_timeout, global stay_on_while_plugged_in,
#   system accelerometer_rotation, system user_rotation
# The scripts also delete /sdcard/pigy-ui.xml (their own uiautomator dump) on exit.

PIN="1234"
PKG="io.github.qzkasomaluo.pigyai"
ACTIVITY="$PKG/.MainActivity"

# adb's mDNS discovery is not needed here, and its zero-config driver has been seen aborting
# the adb daemon when it meets certain service names on the local network. Disabling it keeps
# the daemon alive for the whole walkthrough; the preflight also restarts a daemon that was
# started by another tool with mDNS on.
export ADB_MDNS=0

PROJECT_DIR="${PROJECT_DIR:-$(cd "$SCRIPT_DIR/.." && pwd)}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
ADB="$ANDROID_HOME/platform-tools/adb"
UI="$SCRIPT_DIR/emu_ui.py"
APK="$PROJECT_DIR/app/build/outputs/apk/debug/app-debug.apk"

TARGET_MODE=""
TARGET_SERIAL=""
TARGET_MODEL=""
AUTH_WAIT=25

PASS_COUNT=0
FAIL_COUNT=0
SKIP_COUNT=0
FAILED_STEPS=()

SAVED_SCREEN_TIMEOUT=""
SAVED_STAY_ON=""
SAVED_ACCEL_ROTATION=""
SAVED_USER_ROTATION=""

# The titles of the app's own system-verification UI. This is the only place that decides what
# counts as "the verification prompt is showing". A real device may render the system UI
# differently, so tune this expression here and nowhere else.
APP_PROMPT_RE='^Set up pigy lock$|^Unlock pigy$'

# ---- adb plumbing ----------------------------------------------------------

# Every adb command is preceded by wait-for-device; the local daemon is flaky (it drops the
# emulator to offline), so a command that fails because of that is retried after a daemon
# restart. Commands that legitimately fail (e.g. a wrong PIN) return 1 after the first try.
adbw() {
    local err_file=/tmp/pigy-adbw.err
    local tries=0
    while [ "$tries" -lt 3 ]; do
        tries=$((tries + 1))
        "$ADB" wait-for-device >/dev/null 2>&1
        if "$ADB" "$@" 2>"$err_file"; then
            return 0
        fi
        if grep -qE "offline|device not found|cannot connect to daemon" "$err_file"; then
            "$ADB" kill-server >/dev/null 2>&1
            "$ADB" start-server >/dev/null 2>&1
            sleep 1
            continue
        fi
        return 1
    done
    return 1
}

ui_texts() { python3 "$UI" texts 2>/dev/null; }
ui_has() { python3 "$UI" has "$1" >/dev/null 2>&1; }
ui_wait() { python3 "$UI" wait "$1" "${2:-25}" >/dev/null 2>&1; }
ui_tap() { python3 "$UI" tap "$1" >/dev/null 2>&1; }

# ---- credential commands ---------------------------------------------------
#
# The only two functions that may change or verify the screen lock, or type into the device.
# They refuse outside emulator mode before any adb call, so a misplaced call cannot reach a
# real device. Reading get-disabled is not a credential command and uses adbw directly.

emulator_locksettings() {
    if [ "$TARGET_MODE" != "emulator" ]; then
        echo "error: refusing to change or verify the screen lock outside emulator mode" >&2
        exit 3
    fi
    adbw shell locksettings "$@"
}

emulator_type_pin() {
    if [ "$TARGET_MODE" != "emulator" ]; then
        echo "error: refusing to type a PIN outside emulator mode" >&2
        exit 3
    fi
    adbw shell input text "$PIN"
}

# ---- target detection and the real-device gate -----------------------------

device_getprop() { "$ADB" shell getprop "$1" 2>/dev/null | tr -d '\r'; }

# The daemon may already be running with mDNS discovery on, started before this script exported
# ADB_MDNS=0. `mdns check` reports that, and only the local daemon is restarted: neither
# command touches the device or its settings.
ensure_adb_daemon_without_mdns() {
    local state
    state=$("$ADB" mdns check 2>&1 | tr -d '\r')
    case "$state" in
        *"mdns discovery disabled"*) return 0 ;;
    esac
    note "restarting the local adb daemon with mDNS discovery disabled"
    "$ADB" kill-server >/dev/null 2>&1
    "$ADB" start-server >/dev/null 2>&1
}

# Counts the ready devices, decides emulator or real, and refuses to touch a real device unless
# the owner opted in. Only read-only adb commands and local daemon commands run here, so a
# refusal changes nothing on the device.
detect_target() {
    ensure_adb_daemon_without_mdns
    local devices
    devices=$("$ADB" devices 2>/dev/null) || {
        echo "error: adb failed; check ANDROID_HOME and the connection" >&2
        return 1
    }
    local count=0 matching="" single=""
    local line serial state
    while IFS= read -r line; do
        case "$line" in
            "List of devices attached"*) continue ;;
            "") continue ;;
        esac
        serial=$(printf '%s\n' "$line" | awk '{print $1}')
        state=$(printf '%s\n' "$line" | awk '{print $2}')
        if [ "$state" != "device" ]; then
            continue
        fi
        count=$((count + 1))
        single="$serial"
        if [ -n "${ANDROID_SERIAL:-}" ] && [ "$serial" = "${ANDROID_SERIAL:-}" ]; then
            matching="$serial"
        fi
    done <<< "$devices"
    if [ "$count" -eq 0 ]; then
        echo "error: no ready device; connect one and retry" >&2
        return 1
    fi
    if [ "$count" -gt 1 ] && [ -z "${ANDROID_SERIAL:-}" ]; then
        echo "error: $count devices are connected; set ANDROID_SERIAL to choose one" >&2
        return 1
    fi
    if [ -n "${ANDROID_SERIAL:-}" ]; then
        if [ -z "$matching" ]; then
            echo "error: ANDROID_SERIAL=$ANDROID_SERIAL is not a connected device" >&2
            return 1
        fi
        TARGET_SERIAL="$matching"
    else
        TARGET_SERIAL="$single"
    fi
    # Pin the choice for the rest of the run: a different device plugged in after this point
    # must not become the target of the unqualified adb calls.
    export ANDROID_SERIAL="$TARGET_SERIAL"

    local qemu boot_qemu hardware auth
    qemu=$(device_getprop ro.kernel.qemu)
    boot_qemu=$(device_getprop ro.boot.qemu)
    hardware=$(device_getprop ro.hardware)
    TARGET_MODEL=$(device_getprop ro.product.model)
    if [ "$qemu" = "1" ] || [ "$boot_qemu" = "1" ] || [ "$hardware" = "ranchu" ] || [ "$hardware" = "goldfish" ]; then
        TARGET_MODE=emulator
    else
        # Anything that cannot be proven to be an emulator is handled as a real device.
        TARGET_MODE=real
    fi
    auth="${PIGY_E2E_AUTH_TIMEOUT:-90}"
    case "$auth" in
        ''|*[!0-9]*) auth=90 ;;
    esac
    if [ "$TARGET_MODE" = "emulator" ]; then
        AUTH_WAIT=25
    else
        AUTH_WAIT="$auth"
        if [ "${PIGY_E2E_REAL_DEVICE:-}" != "1" ]; then
            echo "error: target $TARGET_SERIAL ($TARGET_MODEL) is not an emulator." >&2
            echo "error: refusing to run on a real device before changing anything." >&2
            echo "error: set PIGY_E2E_REAL_DEVICE=1 to allow it; that mode never reads or" >&2
            echo "error: changes the screen lock and waits for a manual authentication." >&2
            return 2
        fi
    fi
    echo "target: $TARGET_SERIAL $TARGET_MODEL mode=$TARGET_MODE"
}

# ---- system lock screen and the app's verification prompt ------------------

keyguard_showing() {
    adbw shell dumpsys window 2>/dev/null | grep -q "isKeyguardShowing=true"
}

app_prompt_showing() { ui_has "$APP_PROMPT_RE"; }
app_prompt_wait() { ui_wait "$APP_PROMPT_RE" "${1:-25}"; }

# Wakes the device and gets past the system lock screen. On an emulator the PIN is typed into
# the system PIN pad, but only while isKeyguardShowing is true, so the two PIN pads are never
# confused. On a real device nothing is typed: the script waits for the owner to unlock.
unlock_device() {
    adbw shell input keyevent KEYCODE_WAKEUP >/dev/null 2>&1
    if [ "$TARGET_MODE" = "emulator" ]; then
        adbw shell wm dismiss-keyguard >/dev/null 2>&1
        sleep 1
        if keyguard_showing; then
            emulator_type_pin >/dev/null 2>&1
            adbw shell input keyevent 66 >/dev/null 2>&1
            sleep 2
            if keyguard_showing; then
                note "could not unlock the system keyguard"
                return 1
            fi
        fi
        return 0
    fi
    if keyguard_showing; then
        note "the device is showing its lock screen; unlock it on the device (waiting up to 120s)"
        local deadline=$((SECONDS + 120))
        while keyguard_showing; do
            if [ "$SECONDS" -ge "$deadline" ]; then
                note "the lock screen is still up; unlock the device and run the script again"
                return 1
            fi
            sleep 2
        done
    fi
    return 0
}

# Emulator: makes sure the screen lock is PIN 1234 (sets it when there is none, verifies it
# when there is). Real device: only reads get-disabled; a missing screen lock is a failed
# prerequisite, never something the script fixes.
ensure_screen_lock() {
    local disabled
    disabled=$(adbw shell locksettings get-disabled 2>/dev/null | tr -d '\r')
    if [ "$TARGET_MODE" = "real" ]; then
        [ "$disabled" = "false" ]
        return
    fi
    if [ "$disabled" = "true" ]; then
        emulator_locksettings set-pin "$PIN" >/dev/null 2>&1
        return $?
    fi
    emulator_locksettings verify --old "$PIN" >/dev/null 2>&1
}

# Feeds the app's own system-verification UI. On an emulator the PIN is typed. On a real
# device nothing is typed: the instruction is printed and the caller then waits AUTH_WAIT
# seconds for the screen behind the prompt, while the owner authenticates on the device.
authenticate_app_prompt() {
    if [ "$TARGET_MODE" = "emulator" ]; then
        emulator_type_pin >/dev/null 2>&1
        adbw shell input keyevent 66 >/dev/null 2>&1
        return 0
    fi
    if ! app_prompt_showing; then
        note "could not read the verification prompt; if it is on screen, authenticate on the device"
    fi
    echo "ACTION NEEDED: authenticate on the device (fingerprint or screen lock); waiting up to ${AUTH_WAIT}s"
    # The vibration is the cue: the phone buzzes when it is time to authenticate. It is a
    # best-effort signal, so a device that cannot vibrate still gets the message above.
    adbw shell cmd vibrator_manager synced -f oneshot 300 >/dev/null 2>&1
    if [ -n "${PIGY_E2E_AUTH_CUE:-}" ]; then
        sh -c "$PIGY_E2E_AUTH_CUE" >/dev/null 2>&1 || note "PIGY_E2E_AUTH_CUE failed"
    fi
}

# Unlocks from either shape of the locked state: the verification UI may already be up (it
# comes up automatically once per visit to the unlock screen), or only the unlock screen is
# showing after the user cancelled the prompt; the button then brings the prompt back.
unlock_app() {
    if ui_wait "^Unlock pigy$|^pigy is locked$" 15; then
        if app_prompt_showing; then
            authenticate_app_prompt
            return 0
        fi
        # On a real device the owner may authenticate before the cue, which leaves the app on
        # the documents screen with neither the prompt nor the lock screen showing.
        if [ "$TARGET_MODE" = "real" ] && ! ui_has "^pigy is locked$" && ui_has "^No documents yet$"; then
            note "authenticated before the cue"
            return 0
        fi
        ui_tap "^Unlock$" || return 1
        app_prompt_wait 15 || return 1
        authenticate_app_prompt
        return 0
    fi
    return 1
}

# ---- window flags ----------------------------------------------------------

# The raw `fl=` line of the app window, or empty when the window is not in the dump.
app_window_flags() {
    adbw shell dumpsys window windows 2>/dev/null | awk '
        /Window #[0-9]+ Window\{.*io\.github\.qzkasomaluo\.pigyai\// {found = 1}
        found && /fl=/ {print; exit}'
}

# Whether an `fl=` line carries FLAG_SECURE. Emulators print the symbolic names; some devices
# print the flags as one hex number (fl=81812100), so the value after fl= is read as hex and
# the 0x2000 bit decides when there is no name to match.
window_flags_have_secure() {
    local flags="$1"
    local value
    case "$flags" in
        *SECURE*) return 0 ;;
    esac
    value=$(printf '%s\n' "$flags" | awk '{for (i = 1; i <= NF; i++) if ($i ~ /^fl=/) {sub(/^fl=/, "", $i); print $i; exit}}')
    case "$value" in
        ''|*[!0-9a-fA-F]*) return 1 ;;
    esac
    [ $(( 0x$value & 0x2000 )) -ne 0 ]
}

# Whether the app window carries FLAG_SECURE right now.
window_has_secure_flag() {
    local flags
    flags=$(app_window_flags)
    window_flags_have_secure "$flags"
}

# Fails with the raw flags line in the note when the app window does not carry FLAG_SECURE.
require_secure_flag() {
    local flags
    flags=$(app_window_flags)
    if window_flags_have_secure "$flags"; then
        return 0
    fi
    note "FLAG_SECURE is missing from the app window (fl line: $flags)"
    return 1
}

# ---- step runner -----------------------------------------------------------

step_pass() {
    PASS_COUNT=$((PASS_COUNT + 1))
    echo "PASS: $1"
}

step_fail() {
    FAIL_COUNT=$((FAIL_COUNT + 1))
    FAILED_STEPS+=("$1")
    echo "FAIL: $1"
}

step_skip() {
    SKIP_COUNT=$((SKIP_COUNT + 1))
    echo "SKIP: $1"
}

note() { echo "  note: $*"; }

run_step() {
    local name="$1"
    shift
    if "$@"; then
        step_pass "$name"
        return 0
    fi
    step_fail "$name"
    return 1
}

# Runs a step only on an emulator. On a real device the step is skipped and counted as such;
# a skip is not a failure.
run_step_emulator_only() {
    local name="$1"
    shift
    if [ "$TARGET_MODE" = "emulator" ]; then
        run_step "$name" "$@"
    else
        step_skip "$name (emulator only)"
    fi
}

# Prints the summary. The exit status is non-zero only when a step failed; skips are fine.
finish_run() {
    echo "----------------------------------------"
    echo "summary: $PASS_COUNT passed, $FAIL_COUNT failed, $SKIP_COUNT skipped"
    if [ "$FAIL_COUNT" -gt 0 ]; then
        printf '  failed: %s\n' "${FAILED_STEPS[@]}"
    fi
    [ "$FAIL_COUNT" -eq 0 ]
}

# ---- device state ----------------------------------------------------------

# Reads the settings the walkthrough changes. Called right after the target passes the
# preflight, before any step modifies them.
save_device_state() {
    SAVED_SCREEN_TIMEOUT=$(adbw shell settings get system screen_off_timeout 2>/dev/null | tr -d '\r')
    SAVED_STAY_ON=$(adbw shell settings get global stay_on_while_plugged_in 2>/dev/null | tr -d '\r')
    SAVED_ACCEL_ROTATION=$(adbw shell settings get system accelerometer_rotation 2>/dev/null | tr -d '\r')
    SAVED_USER_ROTATION=$(adbw shell settings get system user_rotation 2>/dev/null | tr -d '\r')
}

restore_setting() {
    local namespace="$1"
    local key="$2"
    local value="$3"
    if [ -n "$value" ] && [ "$value" != "null" ]; then
        "$ADB" shell settings put "$namespace" "$key" "$value" >/dev/null 2>&1
    fi
}

# Puts the device back the way it was found, even when the script failed halfway through.
# On a real device the screen lock is left alone: the PIN is only restored on an emulator.
restore_device_state() {
    "$ADB" wait-for-device >/dev/null 2>&1 || return 0
    if [ "$TARGET_MODE" = "emulator" ]; then
        local disabled
        disabled=$("$ADB" shell locksettings get-disabled 2>/dev/null | tr -d '\r')
        if [ "$disabled" = "true" ]; then
            emulator_locksettings set-pin "$PIN" >/dev/null 2>&1
        elif ! emulator_locksettings verify --old "$PIN" >/dev/null 2>&1; then
            # Some other credential is set; the walkthrough never creates one, so this should
            # not happen. Report it rather than guessing.
            echo "  note: screen lock is set but not PIN $PIN; please reset it to $PIN manually"
        fi
    fi
    restore_setting system screen_off_timeout "$SAVED_SCREEN_TIMEOUT"
    restore_setting global stay_on_while_plugged_in "$SAVED_STAY_ON"
    restore_setting system accelerometer_rotation "$SAVED_ACCEL_ROTATION"
    restore_setting system user_rotation "$SAVED_USER_ROTATION"
    "$ADB" shell rm -f /sdcard/pigy-ui.xml >/dev/null 2>&1
}
