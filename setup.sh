#!/bin/zsh
# One-time setup for XR Flow on an XREAL Aura: asks for your API keys, connects to the glasses,
# installs the app, turns it on and starts the volume-button helper. Safe to re-run.
set -e
cd ${0:A:h}
ENV_FILE=.env
REPO=fasaiph/xr-flow

env_get() { grep -E "^$1=" $ENV_FILE 2>/dev/null | tail -1 | cut -d= -f2- | tr -d '"'"'"; }

# 1. API keys, saved to .env (never committed).
if [ -z "$(env_get OPENAI_API_KEY)" ]; then
  echo "XR Flow uses your own API keys. They're saved in .env on this Mac and on your glasses only."
  echo
  read -rs "openai?OpenAI API key (required, for transcription; platform.openai.com/api-keys): "; echo
  [ -n "$openai" ] || { echo "An OpenAI key is required." >&2; exit 1; }
  read -rs "anthropic?Anthropic API key (optional, for cleanup and the agent; console.anthropic.com): "; echo
  read -rs "mem0?Mem0 API key (optional, for the agent's long-term memory; app.mem0.ai): "; echo
  { echo "OPENAI_API_KEY=$openai"
    echo "ANTHROPIC_API_KEY=$anthropic"
    echo "MEM0_API_KEY=$mem0"; } > $ENV_FILE
  chmod 600 $ENV_FILE
  echo "Saved to .env"
fi
KEY=$(env_get OPENAI_API_KEY)
CLAUDE_KEY=$(env_get ANTHROPIC_API_KEY)
MEM0_KEY=$(env_get MEM0_API_KEY)
MEM0_USER=$(env_get MEM0_USER_ID)
[ -n "$KEY" ] || { echo "Put OPENAI_API_KEY=... in ${ENV_FILE:A}" >&2; exit 1; }

# 2. The glasses.
source scripts/connect.sh

# 3. The app: build it if an Android SDK is installed, otherwise download the latest release.
APK=aura-flow/aura-flow.apk
if (source scripts/android-env.sh) 2>/dev/null; then
  ./aura-flow/build.sh
else
  echo "No Android SDK found, downloading the latest XR Flow release"
  curl -fL# -o $APK https://github.com/$REPO/releases/latest/download/xr-flow.apk
fi
A install -r $APK

# 4. Permissions, the accessibility service and the keys.
A shell pm grant com.fasai.auraflow android.permission.RECORD_AUDIO
# Add XR Flow to the enabled accessibility services, keeping any others (like TalkBack) on.
SVC=com.fasai.auraflow/.FlowService
ON=$(A shell settings get secure enabled_accessibility_services | tr -d '\r')
[[ "$ON" == null || -z "$ON" ]] && ON=$SVC
[[ ":$ON:" == *":$SVC:"* ]] || ON="$ON:$SVC"
A shell settings put secure enabled_accessibility_services "$ON"
A shell settings put secure accessibility_enabled 1
sleep 2
A shell am broadcast -a com.fasai.auraflow.SET_KEY --es key "$KEY" >/dev/null
if [ -n "$CLAUDE_KEY" ]; then
  A shell am broadcast -a com.fasai.auraflow.SET_CLAUDE_KEY --es key "$CLAUDE_KEY" >/dev/null
else
  echo "No Anthropic key: dictation works, but Claude cleanup and the agent stay off"
fi
if [ -n "$MEM0_KEY" ]; then
  A shell am broadcast -a com.fasai.auraflow.SET_MEM0_KEY --es key "$MEM0_KEY" --es user "${MEM0_USER:-mem0-mcp}" >/dev/null
fi

# 5. The volume-button helper.
./start-helper.sh

cat <<'MSG'

XR Flow is ready.
  Hold both volume buttons and talk; let go to type what you said.
  Start with "Hey Claude, ..." to ask the agent instead.
  Tap both buttons to stop.
After the Aura restarts, run ./start-helper.sh to bring the volume buttons back.
MSG
