#!/usr/bin/env bash
# Builds the app (Rust .so included, via Gradle's preBuild) and installs it on a phone.
#   --release   minified build (R8), signed with the local debug key; default: debug
#   --grant     also grant every permission over adb (mic, notifications, overlay,
#               all-files access, battery whitelist): no taps in Settings while testing
#   --no-rust   skip the Rust build (reuse the last .so)
#   --run       open the app after installing (also restarts the watcher: Samsung may
#               not deliver MY_PACKAGE_REPLACED, so it does not restart by itself)
# Usage: dist/install-android.sh [adb-target] [--release] [--grant] [--no-rust] [--run]
#        (target e.g. 192.168.2.100:5555; default ADB_PHONE_IP:ADB_PHONE_PORT from .env, else the first device)
set -euo pipefail
cd "$(dirname "$0")/.."
[ -f .env ] && { set -a; . ./.env; set +a; }
PKG=io.github.hipotures.subdicta
adb_bin="${ADB_BIN:-$(command -v adb || echo "$HOME/Android/Sdk/platform-tools/adb")}"
adb=("$adb_bin")
target=""
[ -n "${ADB_PHONE_IP:-}" ] && target="$ADB_PHONE_IP:${ADB_PHONE_PORT:-5555}"
variant=debug; grant=0; rust=1; run=0
for a in "$@"; do
    case "$a" in
        --release) variant=release ;;
        --grant) grant=1 ;;
        --no-rust) rust=0 ;;
        --run) run=1 ;;
        -h|--help) sed -n '2,9p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
        -*) echo "unknown option: $a" >&2; exit 2 ;;
        *) target="$a" ;;
    esac
done
[ -z "$target" ] && target="$("${adb[@]}" devices | awk 'NR>1 && $2=="device" {print $1; exit}')"
[ -z "$target" ] && { echo "no adb device; pass a target" >&2; exit 1; }
adb+=(-s "$target")

# No configuration cache: versionName (commit count + hash) is read at configuration time.
gradle=(./gradlew --no-daemon --no-configuration-cache)
[ "$rust" = 0 ] && gradle+=(-x cargoAndroid)
task=":app:assemble${variant^}"
(cd android && "${gradle[@]}" "$task")
# An update makes Android drop the screenshot service from the accessibility
# shortcuts (nav-bar button, Samsung side key + volume up) and sometimes from
# the enabled services: remember them and put them back.
a11y_keys=(enabled_accessibility_services accessibility_button_targets accessibility_direct_access_target_service)
declare -A a11y
for k in "${a11y_keys[@]}"; do a11y[$k]="$("${adb[@]}" shell settings get secure "$k" | tr -d '\r')"; done
"${adb[@]}" install -r "android/app/build/outputs/apk/$variant/app-$variant.apk"
echo "Installed $variant on $target."
for k in "${a11y_keys[@]}"; do
    v="${a11y[$k]}"
    [[ "$v" == *"$PKG/"* ]] || continue
    now="$("${adb[@]}" shell settings get secure "$k" | tr -d '\r')"
    if [ "$now" != "$v" ]; then
        "${adb[@]}" shell settings put secure "$k" "'$v'"
        echo "Restored $k."
    fi
done

if [ "$grant" = 1 ]; then
    "${adb[@]}" shell pm grant "$PKG" android.permission.RECORD_AUDIO
    "${adb[@]}" shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS || true
    "${adb[@]}" shell appops set "$PKG" SYSTEM_ALERT_WINDOW allow
    "${adb[@]}" shell appops set "$PKG" MANAGE_EXTERNAL_STORAGE allow
    "${adb[@]}" shell dumpsys deviceidle whitelist +"$PKG" >/dev/null
    echo "Permissions granted."
fi
if [ "$run" = 1 ]; then
    "${adb[@]}" shell am start -n "$PKG/.MainActivity" >/dev/null
fi
