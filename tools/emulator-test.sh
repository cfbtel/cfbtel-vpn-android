#!/usr/bin/env bash
# CFBTEL VPN for Android — end-to-end check on the CI emulator (run by .github/workflows/*.yml).
#
#  1. debug APK: screenshots of each tab, Diagnostics run, add the test office (tools/vpntest), connect,
#     load a web page and resolve names through the tunnel, screenshots while connected, disconnect, remove.
#  2. release APK (minified, as published): installs, starts and stays running; screenshot.
#
# Needs: the test office running (tools/vpntest writing $CONF), adb with one emulator. Output in $OUT.
set -euo pipefail
PKG=com.cfbtel.vpn
CONF=${CONF:-/tmp/office.conf}
OUT=${OUT:-ci-output}
DEBUG_APK=${DEBUG_APK:-app/build/outputs/apk/debug/app-debug.apk}
RELEASE_APK=${RELEASE_APK:-app/build/outputs/apk/release/app-release.apk}
mkdir -p "$OUT"
fail=0
pass() { echo "PASS  $*"; }
bad() { echo "FAIL  $*"; fail=1; }

shot() { sleep "${2:-3}"; adb exec-out screencap -p > "$OUT/$1.png"; echo "screenshot $1"; }
tab() { adb shell am start -n "$PKG/.MainActivity" --es tab "$1" >/dev/null; }
send() { adb shell am broadcast -n "$PKG/.TestReceiver" -a "com.cfbtel.vpn.test.$1" "${@:2}" >/dev/null; }
results() { adb shell run-as "$PKG" cat files/test.txt 2>/dev/null || true; }
last() { results | grep "^$1" | tail -1; }
alive() { adb shell pidof "$PKG" >/dev/null 2>&1; }

adb wait-for-device
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb logcat -c || true

echo "== Debug APK: end-to-end =="
adb install -r -g "$DEBUG_APK"
# Pre-approve the VPN (the dialog Android shows the first time) for the test.
adb shell appops set "$PKG" ACTIVATE_VPN allow
tab home; shot 01-home-empty 5
alive && pass "app starts" || bad "app is not running after start"
tab speed; shot 02-speed
tab diag; shot 03-diagnostics
tab home; sleep 2

send IMPORT --es conf_b64 "$(base64 -w0 "$CONF")" --es office "'CI Test Office'"
sleep 3
last IMPORTED | grep -q IMPORTED && pass "test office added ($(last IMPORTED))" || bad "test office not added: $(results | tail -2)"
shot 04-home-office 2

send DIAG
for i in $(seq 1 30); do last DIAG | grep -q "DIAG" && break; sleep 2; done
d=$(last DIAG); echo "$d"
[ -n "$d" ] && pass "diagnostics ran" || bad "diagnostics didn't finish"

send CONNECT
sleep 2; results | tail -2
on=""
for i in $(seq 1 30); do
  send PROBE --es url http://10.99.0.1/ --es name www.cloudflare.com
  sleep 2
  p=$(last PROBE)
  if echo "$p" | grep -q "phase=ON"; then on="$p"; break; fi
done
echo "${on:-$(last PROBE)}"
if [ -n "$on" ]; then pass "connected (handshake with the test office)"; else
  bad "never connected: $(last PROBE)"
  echo "---- app and WireGuard log ----"
  adb logcat -d | grep -E "CFBTEL-VPN|WireGuard|GoBackend|wg-go|AndroidRuntime|VpnService" | tail -80 || true
  echo "-------------------------------"
fi
send PROBE --es url http://10.99.0.1/ --es name www.cloudflare.com; sleep 4
p=$(last PROBE); echo "$p"
echo "$p" | grep -q "page=\[CFBTEL VPN test OK\]" && pass "web page through the tunnel" || bad "web page through the tunnel"
echo "$p" | grep -q "phase=ON" && echo "$p" | grep -qE "dns=\[[0-9]" && pass "names resolve through the office DNS" || bad "names don't resolve through the office DNS"
adb shell dumpsys connectivity | grep -qi "VPN CONNECTED\|VPN.*CONNECTED\|transports: VPN" && pass "Android shows the VPN as connected" || echo "note: couldn't confirm the VPN in dumpsys"
sleep 6
tab home; shot 05-home-connected 4
tab diag; shot 06-diagnostics-connected 2
tab home; sleep 1

send DISCONNECT
off=""
for i in $(seq 1 15); do send PROBE --es url http://10.99.0.1/; sleep 2; last PROBE | grep -q "phase=OFF" && { off=1; break; }; done
[ -n "$off" ] && pass "disconnected" || bad "still connected after Disconnect"
shot 07-home-disconnected 2
send REMOVE_ALL; sleep 2
last REMOVED | grep -q REMOVED && pass "office removed" || bad "office not removed"
alive && pass "app still running" || bad "app crashed"
results > "$OUT/test-results.txt"
adb logcat -d > "$OUT/logcat-debug.txt" || true

echo "== Release APK (as published): start =="
adb uninstall "$PKG" >/dev/null || true
adb logcat -c || true
adb install -r "$RELEASE_APK"
tab home; sleep 6
alive && pass "release app starts and stays running" || bad "release app crashed"
shot 08-release-home 1
tab diag; sleep 3
alive && pass "release app: Diagnostics tab opens" || bad "release app crashed on Diagnostics"
adb logcat -d > "$OUT/logcat-release.txt" || true
if grep -qE "FATAL EXCEPTION" "$OUT/logcat-release.txt" "$OUT/logcat-debug.txt"; then
  grep -A20 "FATAL EXCEPTION" "$OUT/logcat-release.txt" "$OUT/logcat-debug.txt" | head -60
  bad "crash in the log"
else
  pass "no crash in the log"
fi

exit $fail
