#!/usr/bin/env bash
# End-to-end walkthrough for the M1-E settings screen (see notes/cards/m1-e-settings-docs.md).
#
# Usage: bash scripts/e2e-settings.sh   (a booted emulator must be connected; the first adb
# device is used). The script reinstalls the debug build, clears app data, sets up the app lock,
# walks the settings screen (gear entry, key protection, auto-lock choices, screenshot
# protection, Lock now) and checks the whole run for crashes. It restores the screen lock PIN to
# 1234 on exit no matter how it finishes.
#
# The device's own lock screen and the app's system-verification UI both show a PIN pad. They
# are told apart the same way as in e2e-applock.sh: the system lock screen has
# isKeyguardShowing=true in `dumpsys window`; the in-app verification UI has our prompt title
# ("Unlock pigy") readable and focus on the BiometricPrompt window.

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

# Whether the app window carries FLAG_SECURE right now.
window_has_secure_flag() {
    local flags
    flags=$(adbw shell dumpsys window windows 2>/dev/null | awk '
        /Window #[0-9]+ Window\{.*io\.github\.qzkasomaluo\.pigyai\// {found = 1}
        found && /fl=/ {print; exit}')
    echo "$flags" | grep -q "SECURE"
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

step_set_up_lock_and_reach_the_tabs() {
    ui_wait "^Set up lock$" 30 || return 1
    ui_tap "^Set up lock$" || return 1
    ui_wait "^Set up pigy lock$" 20 || return 1
    input_pin_into_app_prompt
    ui_wait "^No documents yet$" 25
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
    # The API 37 emulator has no TEE/StrongBox, so the key is software-backed.
    ui_wait "Software only" 15 || { note "the emulator showed a value other than Software only"; return 1; }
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
    ui_wait "^No documents yet$" 25 || return 1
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
    ui_wait "^Unlock pigy$" 15 || { note "tapping Unlock did not bring up the system prompt"; return 1; }
    input_pin_into_app_prompt
    ui_wait "^No documents yet$" 25 || return 1
}

step_restart_keeps_the_screenshot_protection_state() {
    adbw shell am force-stop "$PKG" >/dev/null 2>&1
    adbw shell am start -n "$ACTIVITY" >/dev/null 2>&1
    ui_wait "^Unlock pigy$" 25 || { note "the verification UI did not come up after restart"; return 1; }
    input_pin_into_app_prompt
    ui_wait "^No documents yet$" 25 || return 1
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

    echo "pigy M1-E settings walkthrough ($(date '+%F %T'))"
    run_step "environment: emulator ready, PIN 1234 set, debug build installed with cleared data" \
        step_environment || { echo "  note: prerequisites failed; stopping."; return 1; }
    run_step "step 1: Set up lock with PIN 1234 reaches the tabs" \
        step_set_up_lock_and_reach_the_tabs
    run_step "step 2: the gear opens Settings; the bottom bar is not showing" \
        step_gear_opens_settings_without_the_bottom_bar
    run_step "step 3: Key protection shows a known value (Software only on the emulator)" \
        step_key_protection_shows_a_known_value
    run_step "step 4: auto-lock Immediately locks after 3s in the background; PIN returns to the tabs" \
        step_auto_lock_immediately_locks_after_3s_in_the_background
    run_step "step 5: the auto-lock choice persisted; reset to After 1 minute" \
        step_auto_lock_choice_persists_and_reset_to_one_minute
    run_step "step 6: screenshot protection off drops FLAG_SECURE, on restores it" \
        step_screenshot_protection_toggles_the_window_flag
    run_step "step 7: Lock now shows the lock screen with no automatic prompt; Unlock + PIN returns" \
        step_lock_now_shows_the_lock_screen_without_an_automatic_prompt
    run_step "step 8: after force-stop the screenshot protection state survives" \
        step_restart_keeps_the_screenshot_protection_state
    run_step "step 9: no FATAL EXCEPTION in logcat" \
        step_no_crashes

    echo "----------------------------------------"
    echo "summary: $PASS_COUNT passed, $FAIL_COUNT failed"
    if [ "$FAIL_COUNT" -gt 0 ]; then
        printf '  failed: %s\n' "${FAILED_STEPS[@]}"
    fi
    [ "$FAIL_COUNT" -eq 0 ]
}

main
