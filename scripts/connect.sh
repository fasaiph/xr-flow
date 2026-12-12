# Sourced by setup.sh and start-helper.sh. Finds the Aura over adb, walking through wireless
# pairing if needed, and sets S (its adb serial) and the function A (adb on that device).
if ! command -v adb >/dev/null; then
  echo "adb is not installed."
  if command -v brew >/dev/null; then
    read -r "yn?Install it with Homebrew now? [Y/n] "
    [[ "$yn" == [nN]* ]] && return 1
    brew install android-platform-tools || return 1
  else
    echo "Install Android platform-tools: https://developer.android.com/tools/releases/platform-tools" >&2
    return 1
  fi
fi

first_device() { adb devices | sed 1d | awk -F'\t' '$2=="device"{print $1; exit}'; }
S=$(first_device)

if [ -z "$S" ]; then
  # A paired device that is on the same Wi-Fi advertises itself; try that before asking.
  for addr in $(adb mdns services 2>/dev/null | awk '/_adb-tls-connect/{print $NF}'); do
    adb connect "$addr" >/dev/null 2>&1
  done
  sleep 1
  S=$(first_device)
fi

if [ -z "$S" ]; then
  cat <<'MSG'

Your Aura isn't connected. On the glasses:
  1. Settings → About → tap "Build number" 7 times to turn on Developer options (first time only).
  2. Settings → System → Developer options → turn on "Wireless debugging".
     Your Mac and the Aura must be on the same Wi-Fi.

MSG
  read -r "yn?Have you paired this Mac with the Aura before? [y/N] "
  if [[ "$yn" != [yY]* ]]; then
    echo "In Wireless debugging, tap \"Pair device with pairing code\"."
    read -r "pair?Pairing IP address & port (e.g. 192.168.1.42:37123): "
    read -r "code?Wi-Fi pairing code: "
    adb pair "$pair" "$code" || { echo "Pairing failed. Check the numbers and try again." >&2; return 1; }
    sleep 2
    S=$(first_device)
  fi
  if [ -z "$S" ]; then
    echo "Back on the Wireless debugging screen, find \"IP address & Port\" (not the pairing one)."
    read -r "addr?IP address & port: "
    adb connect "$addr"
    sleep 1
    S=$(first_device)
  fi
  [ -n "$S" ] || { echo "Still can't reach the Aura. Is Wireless debugging on?" >&2; return 1; }
fi

A() { adb -s "$S" "$@"; }
echo "Connected to $(A shell getprop ro.product.model | tr -d '\r') ($S)"
