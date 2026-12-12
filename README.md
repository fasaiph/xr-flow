# XR Flow

**Talk to your XREAL Aura. It types what you say, or does what you ask.**

A push-to-talk transcriber with a built-in agent. Hold both volume buttons and speak:

- **Typing?** Select a text box and your words are typed into it.
- **Asking?** Start with "Hey Claude…" (or whatever you name it), and the agent
  does it for you in any app, like opening YouTube or replying to a message.
- **Smart Mode** decides for you: with no text box selected, or when what you
  said sounds like a command, it acts instead of typing.

[![Watch the XR Flow video](https://img.youtube.com/vi/1Ii_R46pIVI/hqdefault.jpg)](https://youtu.be/1Ii_R46pIVI)

The agent reads the screen, taps, types, scrolls and opens apps, and answers out loud. It asks before anything that sends, deletes or buys.

Built in public as part of *Fasai Builds XR*.

> **Developer project.** Setup needs a Mac and a couple of minutes on the command line. It's early and rough around the edges.

## What you need

- An XREAL Aura
- A Mac on the same Wi-Fi as the Aura (Linux should work too, with zsh installed)
- Your own API keys. Each person uses their own accounts and pays for their own usage:

| Key | | What it's for |
|---|---|---|
| [OpenAI](https://platform.openai.com/api-keys) | **Required** | Live transcription |
| [Anthropic](https://console.anthropic.com/settings/keys) | Optional | Cleans up your dictation, and runs the agent |
| [Mem0](https://app.mem0.ai) | Optional | The agent's long-term memory |

Without an Anthropic key, dictation still works, but there's no cleanup and no agent.

## Setup

```sh
git clone https://github.com/fasaiph/xr-flow.git
cd xr-flow
./setup.sh
```

`setup.sh` walks you through everything:

1. **Asks for your API keys** and saves them to `.env` (never committed).
2. **Connects to your Aura.** If it isn't connected, it tells you what to tap on the glasses and asks for the pairing code. You need to turn on Developer options and Wireless debugging once:
   - Settings → About → tap **Build number** 7 times.
   - Settings → System → Developer options → **Wireless debugging** on.
3. **Installs XR Flow.** If you have an Android SDK (Android Studio or Unity's Android module), it builds from source. Otherwise it downloads the latest release.
4. **Turns it on:** grants the microphone, enables the accessibility service, and sends your keys to the glasses.
5. **Starts the volume-button helper.**

It's safe to run again at any time, for example to update.

### After the Aura restarts

```sh
./start-helper.sh
```

Android XR doesn't let apps see the volume buttons, so XR Flow uses a small helper that has to be started over adb. It keeps running after you disconnect, but not after a restart. If dictation stops responding to the buttons, run this. The XR Flow app also shows **Needs setup** when the helper isn't running.

## Using it

| Do this | To |
|---|---|
| Hold both volume buttons, talk, let go | Dictate into the selected text box |
| Start with "Hey Claude, …" (or the name you give it) | Ask the agent instead |
| Tap both volume buttons | Stop whatever is happening |
| Tap within 3 seconds of a dictation | Take the text back and send it to the agent |
| When the agent asks to confirm: hold and say "yes" | Approve (a tap says no) |

Open the **XR Flow** app on the glasses to rename the agent, pick its voice, set dictation languages, and add words it should spell correctly.

## Changing your keys

Edit `.env`, then run `./setup.sh` again.

Your keys are stored in `.env` on your Mac and in XR Flow's private storage on the glasses. Anyone with adb access to your glasses could read them, so turn Wireless debugging off when you lend them out.

## Troubleshooting

- **See what it's doing:** `adb logcat -s AuraFlow`
- **"Sorry, something went wrong":** check the log. Usually the API key is wrong or out of credits.
- **Can't connect:** Wireless debugging turns off when the glasses sleep, and the port changes each time. Turn it back on and run the script again.

## How it's built

Plain Java with no Gradle. `aura-flow/build.sh` calls the Android SDK tools directly.

| | |
|---|---|
| `aura-flow/src/.../FlowService.java` | The accessibility service: buttons, recording, the pill, typing |
| `.../InputHelper.java` | Reads the volume buttons from `/dev/input`, runs over adb |
| `.../RealtimeTranscriber.java` | Streams audio to OpenAI's realtime transcription |
| `.../Agent.java` | The Claude agent and its tools |
| `.../Mem0.java` | Long-term memory (never stores PINs, passwords or codes) |
| `aura-probe/` | A small test tool that logs which inputs reach an accessibility service |

## License

[MIT](LICENSE)
