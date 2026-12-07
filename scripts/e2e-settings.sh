#!/usr/bin/env bash
# End-to-end walkthrough for the settings screen: reinstalls the debug build, clears app data,
# sets up the app lock, walks the settings screen (gear entry, key protection, auto-lock
# choices, screenshot protection, Lock now), checks that the state survives a restart, and
# checks the whole run for crashes.
#
# Usage: bash scripts/e2e-settings.sh
#
# The target device is chosen with ANDROID_SERIAL, and the script decides between emulator and
# real-device mode as described in scripts/e2e-common.sh. On an emulator the screen-lock PIN is
# 1234 and the script sets, types and restores it. On a real device the script never reads or
# changes the screen lock and waits for the owner to authenticate at every system verification
# prompt; it only runs with PIGY_E2E_REAL_DEVICE=1. Both modes restore the screen and rotation
# settings they change on exit.
#
# The device's own lock screen and the app's system-verification UI both show a PIN pad. They
# are told apart the same way as in e2e-applock.sh: the system lock screen has
# isKeyguardShowing=true in `dumpsys window`; the in-app verification UI has our prompt title
# readable and focus on the BiometricPrompt window.

set -u

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=scripts/e2e-common.sh
. "$SCRIPT_DIR/e2e-common.sh"

# ---- helpers ---------------------------------------------------------------

# Whether the app window carries FLAG_SECURE right now.
window_has_secure_flag() {
    local flags
    flags=$(adbw shell dumpsys window windows 2>/dev/null | awk '
        /Window #[0-9]+ Window\{.*io\.github\.qzkasomaluo\.pigyai\// {found = 1}
        found && /fl=/ {print; exit}')
    echo "$flags" | grep -q "SECURE"
}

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

step_set_up_lock_and_reach_the_tabs() {
    ui_wait "^Set up lock$" 30 || return 1
    ui_tap "^Set up lock$" || return 1
    app_prompt_wait 20 || return 1
    authenticate_app_prompt
    ui_wait "^No documents yet$" "$AUTH_WAIT"
}

step_gear_opens_settings_without_the_bottom_bar() {
    ui_tap "Open settings" || return 1
    ui_wait "Auto-lock" 15 || return 1
    ui_has "^Settings$" || { note "the settings title is missing"; return 1; }
    if ui_has "^Documents$|^Reminders$|^Notes$"; then
        note "the bottom bar is still showing on the settings screen"
        return 1
    fi
}

step_key_protection_shows_a_known_value() {
    ui_wait "Key protection" 10 || return 1
    if [ "$TARGET_MODE" = "emulator" ]; then
        # The API 37 emulator has no TEE or StrongBox, so the key is software-backed.
        ui_wait "Software only" 15 || { note "the emulator showed a value other than Software only"; return 1; }
        return 0
    fi
    # On a real device the row must be backed by a secure chip; Software only or Unknown is a
    # failure, and the actual value is printed either way.
    local texts
    texts=$(ui_texts)
    if printf '%s\n' "$texts" | grep -Fxq "StrongBox (dedicated secure chip)"; then
        note "Key protection: StrongBox (dedicated secure chip)"
        return 0
    fi
    if printf '%s\n' "$texts" | grep -Fxq "Trusted execution environment"; then
        note "Key protection: Trusted execution environment"
        return 0
    fi
    if printf '%s\n' "$texts" | grep -Fxq "Software only"; then
        note "Key protection: Software only (a real device must use StrongBox or the TEE)"
        return 1
    fi
    if printf '%s\n' "$texts" | grep -Fxq "Unknown"; then
        note "Key protection: Unknown"
        return 1
    fi
    note "the Key protection row does not show one of the known values"
    return 1
}

step_auto_lock_immediately_locks_after_3s_in_the_background() {
    ui_tap "Auto-lock" || return 1
    ui_wait "Immediately" 10 || { note "the auto-lock dialog did not open"; return 1; }
    ui_tap "Immediately" || return 1
    # Wait until the dialog is gone and the row shows the new value (the dialog options would
    # match the same text, so the check also requires the other options to be absent).
    local deadline=$((SECONDS + 15))
    while ! { ui_has "Immediately" && ! ui_has "After 5 minutes"; }; do
        if [ "$SECONDS" -ge "$deadline" ]; then
            note "the auto-lock row does not show Immediately"
            return 1
        fi
        sleep 1
    done
    # Let the auto-lock collector pick the new timeout up before backgrounding the app.
    sleep 2
    adbw shell input keyevent 3 >/dev/null 2>&1
    sleep 3
    adbw shell am start -n "$ACTIVITY" >/dev/null 2>&1
    ui_wait "^Unlock pigy$|^pigy is locked$" 15 || {
        note "the app did not lock after 3s in the background with Immediately"
        return 1
    }
    unlock_app || return 1
    ui_wait "^No documents yet$" "$AUTH_WAIT" || return 1
}

step_auto_lock_choice_persists_and_reset_to_one_minute() {
    ui_tap "Open settings" || return 1
    ui_wait "Auto-lock" 15 || return 1
    ui_has "Immediately" || { note "the auto-lock choice did not persist"; return 1; }
    ui_tap "Auto-lock" || return 1
    ui_wait "After 1 minute" 10 || { note "the auto-lock dialog did not open"; return 1; }
    ui_tap "After 1 minute" || return 1
    local deadline=$((SECONDS + 15))
    while ! { ui_has "After 1 minute" && ! ui_has "Immediately"; }; do
        if [ "$SECONDS" -ge "$deadline" ]; then
            note "the auto-lock row does not show After 1 minute"
            return 1
        fi
        sleep 1
    done
}

step_screenshot_protection_toggles_the_window_flag() {
    ui_tap "Screenshot protection" || return 1
    local deadline=$((SECONDS + 15))
    while window_has_secure_flag; do
        if [ "$SECONDS" -ge "$deadline" ]; then
            note "FLAG_SECURE is still set after turning the protection off"
            return 1
        fi
        sleep 1
    done
    # Let the screen settle before the next tap: a tap landing while the UI still shows the old
    # state would re-send the old value and the toggle would be lost.
    sleep 2
    ui_tap "Screenshot protection" || return 1
    deadline=$((SECONDS + 15))
    while ! window_has_secure_flag; do
        if [ "$SECONDS" -ge "$deadline" ]; then
            note "FLAG_SECURE is missing after turning the protection back on"
            return 1
        fi
        sleep 1
    done
}

step_lock_now_shows_the_lock_screen_without_an_automatic_prompt() {
    ui_tap "Lock now" || return 1
    ui_wait "^pigy is locked$" 10 || { note "Lock now did not show the lock screen"; return 1; }
    ui_has "^Unlock$" || { note "the Unlock button is missing"; return 1; }
    # The mark from the user-requested lock must suppress the automatic system prompt.
    sleep 3
    if ui_has "^Unlock pigy$"; then
        note "the system prompt popped up by itself after Lock now"
        return 1
    fi
    ui_tap "^Unlock$" || return 1
    app_prompt_wait 15 || { note "tapping Unlock did not bring up the system prompt"; return 1; }
    authenticate_app_prompt
    ui_wait "^No documents yet$" "$AUTH_WAIT" || return 1
}

step_restart_keeps_the_screenshot_protection_state() {
    adbw shell am force-stop "$PKG" >/dev/null 2>&1
    adbw shell am start -n "$ACTIVITY" >/dev/null 2>&1
    app_prompt_wait 25 || { note "the verification UI did not come up after restart"; return 1; }
    authenticate_app_prompt
    ui_wait "^No documents yet$" "$AUTH_WAIT" || return 1
    ui_tap "Open settings" || return 1
    ui_wait "Auto-lock" 15 || return 1
    # Step 6 left the protection ON, so the window must carry FLAG_SECURE again.
    window_has_secure_flag || { note "FLAG_SECURE is missing after the restart"; return 1; }
    # The switch state itself is not readable through uiautomator, so prove the row really reads
    # ON by its effect: toggling it off must drop the flag. Restore it afterwards.
    ui_tap "Screenshot protection" || return 1
    local deadline=$((SECONDS + 15))
    while window_has_secure_flag; do
        if [ "$SECONDS" -ge "$deadline" ]; then
            note "toggling the switch off did not drop FLAG_SECURE: the switch was not ON"
            return 1
        fi
        sleep 1
    done
    # Settle before the next tap (see step 6): a tap while the UI still shows the old state
    # would re-send the old value.
    sleep 2
    ui_tap "Screenshot protection" || return 1
    deadline=$((SECONDS + 15))
    while ! window_has_secure_flag; do
        if [ "$SECONDS" -ge "$deadline" ]; then
            note "toggling the switch back on did not restore FLAG_SECURE"
            return 1
        fi
        sleep 1
    done
}

step_no_crashes() {
    local fatals
    fatals=$(adbw logcat -d 2>/dev/null | grep -B1 -A3 "FATAL EXCEPTION" || true)
    if echo "$fatals" | grep -q "Process: $PKG"; then
        note "FATAL EXCEPTION in $PKG:"
        echo "$fatals" | sed 's/^/    /'
        return 1
    fi
}

# ---- main ------------------------------------------------------------------

main() {
    detect_target || exit $?
    save_device_state
    trap restore_device_state EXIT

    echo "pigy settings walkthrough ($(date '+%F %T'))"
    run_step "environment: device ready, screen lock present, debug build installed with cleared data" \
        step_environment || { echo "  note: prerequisites failed; stopping."; return 1; }
    run_step "step 1: Set up lock completes the system verification and reaches the tabs" \
        step_set_up_lock_and_reach_the_tabs
    run_step "step 2: the gear opens Settings; the bottom bar is not showing" \
        step_gear_opens_settings_without_the_bottom_bar
    run_step "step 3: Key protection shows a known value (Software only on an emulator, StrongBox or TEE on a real device)" \
        step_key_protection_shows_a_known_value
    run_step "step 4: auto-lock Immediately locks after 3s in the background; authenticating returns to the tabs" \
        step_auto_lock_immediately_locks_after_3s_in_the_background
    run_step "step 5: the auto-lock choice persisted; reset to After 1 minute" \
        step_auto_lock_choice_persists_and_reset_to_one_minute
    run_step "step 6: screenshot protection off drops FLAG_SECURE, on restores it" \
        step_screenshot_protection_toggles_the_window_flag
    run_step "step 7: Lock now shows the lock screen with no automatic prompt; Unlock + authentication returns" \
        step_lock_now_shows_the_lock_screen_without_an_automatic_prompt
    run_step "step 8: after force-stop the screenshot protection state survives" \
        step_restart_keeps_the_screenshot_protection_state
    run_step "step 9: no FATAL EXCEPTION in logcat" \
        step_no_crashes

    finish_run
}

main
