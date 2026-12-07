#!/usr/bin/env bash
# End-to-end walkthrough for the app-lock UI: reinstalls the debug build, clears app data,
# drives the whole lock lifecycle through uiautomator text dumps, and checks the vault file,
# FLAG_SECURE, auto-lock, rotation, invalidation and the requested permissions.
#
# Usage: bash scripts/e2e-applock.sh
#
# The target device is chosen with ANDROID_SERIAL, and the script decides between emulator and
# real-device mode as described in scripts/e2e-common.sh. On an emulator the screen-lock PIN is
# 1234 and the script sets, types, removes and restores it. On a real device the script never
# reads or changes the screen lock, skips the two invalidation steps and waits for the owner to
# authenticate at every system verification prompt; it only runs with PIGY_E2E_REAL_DEVICE=1.
# Both modes restore the screen and rotation settings they change on exit.
#
# The device's own lock screen and the app's system-verification UI both show a PIN pad. They
# are told apart by: the system lock screen has isKeyguardShowing=true in `dumpsys window`
# (focus NotificationShade); the in-app verification UI has our prompt title readable and focus
# on the BiometricPrompt window.

set -u

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=scripts/e2e-common.sh
. "$SCRIPT_DIR/e2e-common.sh"

# ---- steps -----------------------------------------------------------------

step_environment() {
    local ok=1
    local boot
    boot=$(adbw shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')
    if [ "$boot" != "1" ]; then
        note "the device is not booted (sys.boot_completed=$boot)"
        ok=0
    fi
    # Keep the screen on for the whole walkthrough; the original values are restored on exit.
    adbw shell svc power stayon true >/dev/null 2>&1
    adbw shell settings put system screen_off_timeout 1800000 >/dev/null 2>&1
    if ! ensure_screen_lock; then
        if [ "$TARGET_MODE" = "real" ]; then
            note "set a screen lock on the device first"
        else
            note "a screen lock is set but it is not PIN 1234; set the PIN to 1234 first"
        fi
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
    # Clearing the app data destroys it, so it only happens once every prerequisite passed.
    if [ "$ok" = "1" ]; then
        adbw shell pm clear "$PKG" >/dev/null 2>&1
    fi
    adbw logcat -c >/dev/null 2>&1
    adbw shell am start -n "$ACTIVITY" >/dev/null 2>&1
    [ "$ok" = "1" ]
}

step_first_launch_shows_onboarding() {
    ui_wait "^Set up lock$" 30
}

step_set_up_lock_creates_the_vault() {
    ui_tap "^Set up lock$" || return 1
    app_prompt_wait 20 || return 1
    authenticate_app_prompt
    ui_wait "^No documents yet$" "$AUTH_WAIT"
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
    ui_wait "^No documents yet$" "$AUTH_WAIT"
}

step_restart_requires_unlock_and_cancel_keeps_the_lock_screen() {
    adbw shell am force-stop "$PKG" >/dev/null 2>&1
    adbw shell am start -n "$ACTIVITY" >/dev/null 2>&1
    app_prompt_wait 25 || { note "the verification UI did not come up after restart"; return 1; }
    # Backing out of the system prompt must leave the user on the unlock screen.
    adbw shell input keyevent 4 >/dev/null 2>&1
    ui_wait "^pigy is locked$" 15 || { note "the unlock screen did not return after cancelling"; return 1; }
    ui_has "^Unlock$" || { note "the Unlock button is missing"; return 1; }
    # The button brings the prompt back and the authentication unlocks.
    t0=$(date +%s)
    ui_tap "^Unlock$" || return 1
    app_prompt_wait 15 || return 1
    authenticate_app_prompt
    ui_wait "^No documents yet$" "$AUTH_WAIT" || return 1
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
    # The authentication unlocks while rotated; the prompt may have been dismissed by the
    # rotation, in which case the Unlock button is used first.
    unlock_app || return 1
    ui_wait "^No documents yet$" "$AUTH_WAIT" || return 1
    adbw shell settings put system user_rotation 0 >/dev/null 2>&1
    sleep 3
    ui_wait "^No documents yet$" 15
}

step_removing_the_screen_lock_invalidates() {
    if [ "$TARGET_MODE" != "emulator" ]; then
        note "removing the screen lock is emulator-only"
        return 1
    fi
    emulator_locksettings clear --old "$PIN" >/dev/null 2>&1 || { note "could not remove the screen lock"; return 1; }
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
    if [ "$TARGET_MODE" != "emulator" ]; then
        note "setting the screen lock PIN is emulator-only"
        return 1
    fi
    adbw shell input keyevent 3 >/dev/null 2>&1
    emulator_locksettings set-pin "$PIN" >/dev/null 2>&1 || { note "setting the screen lock PIN failed"; return 1; }
    unlock_device
    adbw shell am start -n "$ACTIVITY" >/dev/null 2>&1
    ui_wait "^Set up lock$" 20 || { note "the onboarding button did not change back"; return 1; }
    ui_tap "^Set up lock$" || return 1
    app_prompt_wait 20 || return 1
    authenticate_app_prompt
    ui_wait "^No documents yet$" "$AUTH_WAIT"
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

# ---- main ------------------------------------------------------------------

main() {
    detect_target || exit $?
    save_device_state
    trap restore_device_state EXIT

    echo "pigy app-lock walkthrough ($(date '+%F %T'))"
    run_step "environment: device ready, screen lock present, debug build installed with cleared data" \
        step_environment || { echo "  note: prerequisites failed; stopping."; return 1; }
    run_step "step 1: first launch shows the onboarding screen with Set up lock" \
        step_first_launch_shows_onboarding
    run_step "step 2: Set up lock shows the system verification UI and authenticating reaches the tabs" \
        step_set_up_lock_creates_the_vault
    run_step "step 3: files/vault/master.key is 66 bytes and starts with 50474d4b010c" \
        step_wrapped_master_key_format
    run_step "step 4: the app window carries FLAG_SECURE" \
        step_window_has_flag_secure
    run_step "step 5: 5s in the background does not lock" \
        step_background_5s_stays_unlocked
    run_step "step 6: 65s in the background locks; authenticating unlocks back to the tabs" \
        step_background_65s_locks
    run_step "step 7: restart requires unlock; cancelling keeps the lock screen; Unlock works" \
        step_restart_requires_unlock_and_cancel_keeps_the_lock_screen
    run_step "step 8: rotation while unlocked keeps the tabs without re-locking" \
        step_rotation_while_unlocked
    run_step "step 9: rotation while locked keeps the lock UI and still unlocks" \
        step_rotation_while_locked
    run_step_emulator_only "step 10: removing the screen lock invalidates; erase resets; master.key is gone" \
        step_removing_the_screen_lock_invalidates
    run_step_emulator_only "step 11: re-setting PIN 1234 allows setting the lock up again" \
        step_re_setting_the_pin_allows_setup_again
    run_step "step 12: no FATAL EXCEPTION in logcat; only the two expected permissions" \
        step_no_crashes_and_expected_permissions

    finish_run
}

main
