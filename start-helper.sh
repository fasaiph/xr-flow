#!/bin/zsh
# (Re)starts XR Flow's volume-button helper on the Aura. Run it after every Aura restart.
# Android XR doesn't pass button presses to apps, so a small helper started over adb reads them.
# It keeps running after you disconnect.
cd ${0:A:h}
source scripts/connect.sh || exit 1

APK=$(A shell pm path com.fasai.auraflow | tr -d '\r' | sed 's/^package://')
[ -n "$APK" ] || { echo "XR Flow isn't installed yet. Run ./setup.sh" >&2; exit 1; }
A shell 'pkill -f com.fasai.auraflow.InputHelper' 2>/dev/null
A shell "CLASSPATH=$APK setsid nohup app_process /system/bin com.fasai.auraflow.InputHelper > /data/local/tmp/auraflow-helper.log 2>&1 < /dev/null &"
sleep 1
A shell 'pgrep -f com.fasai.auraflow.InputHelper' >/dev/null && echo "Volume buttons ready" || { echo "helper failed:"; A shell cat /data/local/tmp/auraflow-helper.log; exit 1; }
