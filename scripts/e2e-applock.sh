#!/usr/bin/env bash
# End-to-end walkthrough for the M1-D app-lock UI (see notes/cards/m1-d-applock-ui.md).
#
# Usage: bash scripts/e2e-applock.sh   (a booted emulator must be connected; the first adb
# device is used). The script reinstalls the debug build, clears app data, drives the whole
# lock lifecycle through uiautomator text dumps, and restores the screen lock PIN to 1234 on
# exit no matter how it finishes.
#
# The device's own lock screen and the app's system-verification UI both show a PIN pad. They
# are told apart by: the system lock screen has isKeyguardShowing=true in `dumpsys window`
# (focus NotificationShade); the in-app verification UI has our prompt title ("Set up pigy
# lock" / "Unlock pigy") readable and focus on the BiometricPrompt window.

set -u

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
ADB="$ANDROID_HOME/platform-tools/adb"
UI="$SCRIPT_DIR/emu_ui.py"

PIN="1234"
PKG="io.github.qzkasomaluo.pigyai"
ACTIVITY="io.github.qzkasomaluo.pigyai/.MainActivity"
APK="$PROJECT_DIR/app/build/outputs/apk/debug/app-debug.apk"

PASS_COUNT=0
FAIL_COUNT=0
FAILED_STEPS=()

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

keyguard_showing() {
    adbw shell dumpsys window 2>/dev/null | grep -q "isKeyguardShowing=true"
}

# Wakes the device and gets past the system lock screen if it is showing. The system PIN pad
# takes the PIN via `input text` plus Enter, exactly like the in-app verification UI, but it is
# only fed when isKeyguardShowing is true, so the two PIN pads are never confused.
unlock_device() {
    adbw shell input keyevent KEYCODE_WAKEUP >/dev/null 2>&1
    adbw shell wm dismiss-keyguard >/dev/null 2>&1
    sleep 1
    if keyguard_showing; then
        adbw shell input text "$PIN" >/dev/null 2>&1
        adbw shell input keyevent 66 >/dev/null 2>&1
        sleep 2
        if keyguard_showing; then
            echo "  note: could not unlock the system keyguard"
            return 1
        fi
    fi
    return 0
}

# Makes sure the screen lock is PIN 1234: sets it when there is none, verifies it when there is.
ensure_pin() {
    local disabled
    disabled=$(adbw shell locksettings get-disabled 2>/dev/null | tr -d '\r')
    if [ "$disabled" = "true" ]; then
        adbw shell locksettings set-pin "$PIN" >/dev/null 2>&1
        return $?
    fi
    adbw shell locksettings verify --old "$PIN" >/dev/null 2>&1
}

# Types the PIN into the app's own system-verification UI (not the device lock screen).
input_pin_into_app_prompt() {
    adbw shell input text "$PIN" >/dev/null 2>&1
    adbw shell input keyevent 66 >/dev/null 2>&1
}

# Unlocks from either shape of the locked state: the verification UI may already be up (it
# comes up automatically once per visit to the unlock screen), or only the unlock screen is
# showing after the user cancelled the prompt; the button then brings the prompt back.
unlock_app() {
    if ui_wait "^Unlock pigy$|^pigy is locked$" 15; then
        if ui_has "^Unlock pigy$"; then
            input_pin_into_app_prompt
        else
            ui_tap "^Unlock$" || return 1
            ui_wait "^Unlock pigy$" 15 || return 1
            input_pin_into_app_prompt
        fi
        return 0
    fi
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

note() { echo "  note: $*"; }

run_step() {
    local name="$1"
    shift
    if "$@"; then
        step_pass "$name"
    else
        step_fail "$name"
    fi
}

# ---- steps -----------------------------------------------------------------

step_environment() {
    local ok=1
    local boot
    boot=$(adbw shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')
    if [ "$boot" != "1" ]; then
        note "emulator is not booted (sys.boot_completed=$boot)"
        ok=0
    fi
    # Keep the screen on for the whole walkthrough; the original values are restored on exit.
    adbw shell svc power stayon true >/dev/null 2>&1
    adbw shell settings put system screen_off_timeout 1800000 >/dev/null 2>&1
    if ! ensure_pin; then
        note "a screen lock is set but it is not PIN 1234; set the PIN to 1234 first"
        ok=0
    fi
    if ! unlock_device; then
        ok=0
    fi
    if [ ! -f "$APK" ]; then
        note "debug APK missing; building it"
        (cd "$PROJECT_DIR" && ./gradlew --console=plain assembleDebug >/dev/null 2>&1) || {
            note "assembleDebug failed"
            ok=0
        }
    fi
    if [ "$ok" = "1" ]; then
        adbw install -r -t "$APK" >/dev/null 2>&1 || { note "adb install failed"; ok=0; }
    fi
    adbw shell pm clear "$PKG" >/dev/null 2>&1
    adbw logcat -c >/dev/null 2>&1
    adbw shell am start -n "$ACTIVITY" >/dev/null 2>&1
    [ "$ok" = "1" ]
}

step_first_launch_shows_onboarding() {
    ui_wait "^Set up lock$" 30
}

step_set_up_lock_creates_the_vault() {
    ui_tap "^Set up lock$" || return 1
    ui_wait "^Set up pigy lock$" 20 || return 1
    input_pin_into_app_prompt
    ui_wait "^No documents yet$" 25
}

step_wrapped_master_key_format() {
    local hex
    hex=$(adbw exec-out run-as "$PKG" cat files/vault/master.key 2>/dev/null | xxd -p | tr -d '\n\r ')
    [ "${#hex}" = "132" ] || { note "master.key is ${#hex} hex chars, expected 132"; return 1; }
    case "$hex" in
        50474d4b010c*) ;;
        *) note "master.key hex starts with ${hex:0:12}, expected 50474d4b010c"; return 1 ;;
    esac
}

step_window_has_flag_secure() {
    local flags
    flags=$(adbw shell dumpsys window windows 2>/dev/null | awk '
        /Window #[0-9]+ Window\{.*io\.github\.qzkasomaluo\.pigyai\// {found = 1}
        found && /fl=/ {print; exit}')
    echo "$flags" | grep -q "SECURE" || { note "window flags: $flags"; return 1; }
}

step_background_5s_stays_unlocked() {
    adbw shell input keyevent 3 >/dev/null 2>&1
    sleep 5
    adbw shell am start -n "$ACTIVITY" >/dev/null 2>&1
    ui_wait "^No documents yet$" 15 || return 1
    if ui_has "^pigy is locked$|^Unlock pigy$"; then
        note "the app locked itself after 5 seconds in the background"
        return 1
    fi
}

step_background_65s_locks() {
    adbw shell input keyevent 3 >/dev/null 2>&1
    note "waiting 65s for the 1-minute auto-lock"
    sleep 65
    adbw shell am start -n "$ACTIVITY" >/dev/null 2>&1
    unlock_app || return 1
    ui_wait "^No documents yet$" 25
}

step_restart_requires_unlock_and_cancel_keeps_the_lock_screen() {
    adbw shell am force-stop "$PKG" >/dev/null 2>&1
    adbw shell am start -n "$ACTIVITY" >/dev/null 2>&1
    ui_wait "^Unlock pigy$" 25 || { note "the verification UI did not come up after restart"; return 1; }
    # Backing out of the system prompt must leave the user on the unlock screen.
    adbw shell input keyevent 4 >/dev/null 2>&1
    ui_wait "^pigy is locked$" 15 || { note "the unlock screen did not return after cancelling"; return 1; }
    ui_has "^Unlock$" || { note "the Unlock button is missing"; return 1; }
    # The button brings the prompt back and the PIN unlocks.
    t0=$(date +%s)
    ui_tap "^Unlock$" || return 1
    ui_wait "^Unlock pigy$" 15 || return 1
    input_pin_into_app_prompt
    ui_wait "^No documents yet$" 25 || return 1
    t1=$(date +%s)
    note "unlock from tapping Unlock to the Documents tab took about $((t1 - t0))s"
}

step_rotation_while_unlocked() {
    adbw shell settings put system accelerometer_rotation 0 >/dev/null 2>&1
    adbw shell settings put system user_rotation 1 >/dev/null 2>&1
    sleep 3
    ui_wait "^No documents yet$" 15 || { note "tabs did not survive the rotation"; return 1; }
    if ui_has "^pigy is locked$|^Unlock pigy$"; then note "the app re-locked on rotation"; return 1; fi
    adbw shell settings put system user_rotation 0 >/dev/null 2>&1
    sleep 3
    ui_wait "^No documents yet$" 15 || { note "tabs did not survive rotating back"; return 1; }
}

step_rotation_while_locked() {
    adbw shell am force-stop "$PKG" >/dev/null 2>&1
    adbw shell am start -n "$ACTIVITY" >/dev/null 2>&1
    ui_wait "^Unlock pigy$|^pigy is locked$" 25 || return 1
    adbw shell settings put system user_rotation 1 >/dev/null 2>&1
    sleep 3
    ui_wait "^Unlock pigy$|^pigy is locked$" 15 || { note "the locked UI did not survive the rotation"; return 1; }
    # The PIN unlocks while rotated; the prompt may have been dismissed by the rotation, in
    # which case the Unlock button is used first.
    unlock_app || return 1
    ui_wait "^No documents yet$" 25 || return 1
    adbw shell settings put system user_rotation 0 >/dev/null 2>&1
    sleep 3
    ui_wait "^No documents yet$" 15
}

step_removing_the_screen_lock_invalidates() {
    adbw shell locksettings clear --old "$PIN" >/dev/null 2>&1 || { note "locksettings clear failed"; return 1; }
    if [ "$(adbw shell locksettings get-disabled 2>/dev/null | tr -d '\r')" != "true" ]; then
        note "the screen lock was not removed"
        return 1
    fi
    unlock_device
    adbw shell am force-stop "$PKG" >/dev/null 2>&1
    adbw shell am start -n "$ACTIVITY" >/dev/null 2>&1
    ui_wait "^Your data can no longer be unlocked$" 30 || return 1
    ui_tap "^Erase and start over$" || return 1
    ui_wait "^Erase all data\?$" 15 || return 1
    ui_tap "^Erase$" || return 1
    ui_wait "^Set a screen lock first$" 20 || return 1
    ui_has "^Open settings$" || { note "the Open settings button is missing"; return 1; }
    # Note: the check must go through `adb shell` (not exec-out), whose exit code carries the
    # remote command's status; exec-out always exits 0 here.
    if adbw shell run-as "$PKG" test -f files/vault/master.key; then
        note "files/vault/master.key still exists after the erase:"
        adbw exec-out run-as "$PKG" ls -la files/ 2>&1 | sed 's/^/    /'
        adbw exec-out run-as "$PKG" ls -la files/vault/ 2>&1 | sed 's/^/    /'
        return 1
    fi
}

step_re_setting_the_pin_allows_setup_again() {
    adbw shell input keyevent 3 >/dev/null 2>&1
    adbw shell locksettings set-pin "$PIN" >/dev/null 2>&1 || { note "locksettings set-pin failed"; return 1; }
    unlock_device
    adbw shell am start -n "$ACTIVITY" >/dev/null 2>&1
    ui_wait "^Set up lock$" 20 || { note "the onboarding button did not change back"; return 1; }
    ui_tap "^Set up lock$" || return 1
    ui_wait "^Set up pigy lock$" 20 || return 1
    input_pin_into_app_prompt
    ui_wait "^No documents yet$" 25
}

step_no_crashes_and_expected_permissions() {
    local fatals
    fatals=$(adbw logcat -d 2>/dev/null | grep -B1 -A3 "FATAL EXCEPTION" || true)
    if echo "$fatals" | grep -q "Process: $PKG"; then
        note "FATAL EXCEPTION in $PKG:"
        echo "$fatals" | sed 's/^/    /'
        return 1
    fi
    local requested
    requested=$(adbw shell dumpsys package "$PKG" 2>/dev/null | awk '
        /requested permissions:/ {in_block = 1; next}
        in_block && /install permissions:/ {exit}
        in_block {print}')
    local unexpected
    unexpected=$(echo "$requested" | grep -v -e "android.permission.USE_BIOMETRIC" \
        -e "io.github.qzkasomaluo.pigyai.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION" \
        -e "^[[:space:]]*$" || true)
    if [ -n "$unexpected" ]; then
        note "unexpected requested permissions: $(echo "$unexpected" | tr '\n' ' ')"
        return 1
    fi
    if ! echo "$requested" | grep -q "android.permission.USE_BIOMETRIC"; then
        note "USE_BIOMETRIC is not requested"
        return 1
    fi
    if ! echo "$requested" | grep -q "DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"; then
        note "DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION is not requested"
        return 1
    fi
    if echo "$requested" | grep -q "INTERNET"; then
        note "INTERNET is requested"
        return 1
    fi
}

# ---- cleanup and main ------------------------------------------------------

# Restore the PIN and the screen settings even when the script fails halfway through.
restore_device_state() {
    "$ADB" wait-for-device >/dev/null 2>&1 || return 0
    local disabled
    disabled=$("$ADB" shell locksettings get-disabled 2>/dev/null | tr -d '\r')
    if [ "$disabled" = "true" ]; then
        "$ADB" shell locksettings set-pin "$PIN" >/dev/null 2>&1
    elif ! "$ADB" shell locksettings verify --old "$PIN" >/dev/null 2>&1; then
        # Some other credential is set; the walkthrough never creates one, so this should not
        # happen. Report it rather than guessing.
        echo "  note: screen lock is set but not PIN $PIN; please reset it to $PIN manually"
    fi
    if [ -n "${SCREEN_TIMEOUT_BEFORE:-}" ]; then
        "$ADB" shell settings put system screen_off_timeout "$SCREEN_TIMEOUT_BEFORE" >/dev/null 2>&1
    fi
    if [ -n "${STAYON_BEFORE:-}" ]; then
        "$ADB" shell settings put global stay_on_while_plugged_in "$STAYON_BEFORE" >/dev/null 2>&1
    fi
}

main() {
    SCREEN_TIMEOUT_BEFORE=$(adbw shell settings get system screen_off_timeout 2>/dev/null | tr -d '\r')
    STAYON_BEFORE=$(adbw shell settings get global stay_on_while_plugged_in 2>/dev/null | tr -d '\r')
    trap restore_device_state EXIT

    echo "pigy M1-D app-lock walkthrough ($(date '+%F %T'))"
    run_step "environment: emulator ready, PIN 1234 set, debug build installed with cleared data" \
        step_environment || { echo "  note: prerequisites failed; stopping."; return 1; }
    run_step "step 1: first launch shows the onboarding screen with Set up lock" \
        step_first_launch_shows_onboarding
    run_step "step 2: Set up lock shows the system verification UI, PIN 1234 reaches the tabs" \
        step_set_up_lock_creates_the_vault
    run_step "step 3: files/vault/master.key is 66 bytes and starts with 50474d4b010c" \
        step_wrapped_master_key_format
    run_step "step 4: the app window carries FLAG_SECURE" \
        step_window_has_flag_secure
    run_step "step 5: 5s in the background does not lock" \
        step_background_5s_stays_unlocked
    run_step "step 6: 65s in the background locks; the PIN unlocks back to the tabs" \
        step_background_65s_locks
    run_step "step 7: restart requires unlock; cancelling keeps the lock screen; Unlock works" \
        step_restart_requires_unlock_and_cancel_keeps_the_lock_screen
    run_step "step 8: rotation while unlocked keeps the tabs without re-locking" \
        step_rotation_while_unlocked
    run_step "step 9: rotation while locked keeps the lock UI and still unlocks" \
        step_rotation_while_locked
    run_step "step 10: removing the screen lock invalidates; erase resets; master.key is gone" \
        step_removing_the_screen_lock_invalidates
    run_step "step 11: re-setting PIN 1234 allows setting the lock up again" \
        step_re_setting_the_pin_allows_setup_again
    run_step "step 12: no FATAL EXCEPTION in logcat; only the two expected permissions" \
        step_no_crashes_and_expected_permissions

    echo "----------------------------------------"
    echo "summary: $PASS_COUNT passed, $FAIL_COUNT failed"
    if [ "$FAIL_COUNT" -gt 0 ]; then
        printf '  failed: %s\n' "${FAILED_STEPS[@]}"
    fi
    [ "$FAIL_COUNT" -eq 0 ]
}

main
