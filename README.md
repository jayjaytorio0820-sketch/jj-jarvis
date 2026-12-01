# JARVIS — offline voice assistant for Jay Jay's MatePad

Say **"Hey Jarvis"**, wait for the beep (or keep talking), then give a command.
Everything runs on the tablet — no internet, no Google services needed (offline Vosk speech model).

## Install
1. Open the latest **Release** on this repo from the tablet and download `JARVIS-v1.0.x.apk`.
2. Install it (allow "install unknown apps" for your browser/files app).
3. Open JARVIS → go through the **Setup** list until everything is green → tap the circle.

## Commands
| Say | Does |
|---|---|
| open YouTube / launch Calculator | Opens any installed app by name |
| set an alarm for 6 30 am / alarm in 20 minutes | Sets an alarm in the Clock app |
| set a timer for 10 minutes | Starts a timer |
| search YouTube for lofi music / play X on YouTube | YouTube search |
| search for / google X | Web search |
| volume up / down / mute / volume 50 percent | Media volume |
| brightness up / down / 50 percent | Screen brightness |
| flashlight on / off | Torch (if the device has one) |
| next song / previous song / pause / play music | Media controls |
| go home / go back / recent apps / notifications | Navigation (needs Accessibility) |
| lock the screen / take a screenshot / scroll down / split screen | Device control (needs Accessibility) |
| what time is it / what's the date / battery | Spoken answers |
| open Wi-Fi settings / Bluetooth settings / settings | Settings pages |
| stop listening | Turns JARVIS off |

You can also type commands in the app.

## Teach JARVIS (training)
Open **Teach JARVIS** in the app to train your own commands:
- **Phrases** — type them, or tap **Record my voice** and say the phrase 3 times. JARVIS saves exactly how it hears *your* voice, so it gets better at your accent.
- **Steps** — open an app, say something, open a website, wait, or run any built-in command (volume, timer, go home…). Steps run in order, so you can build routines like "Good morning".
- **Things I didn't understand** — every command JARVIS missed lands here. Tap **Teach this** to turn it into a skill.
- **Backup** — copy all skills to the clipboard and restore them later.

Taught skills are checked before the built-in commands.

## Build
Every push to `main` builds the APK with GitHub Actions and publishes it as a Release.

## Knowledge (answers from your own info)
Open **Knowledge** in the app to add information by typing, or **Import file** (.txt, .md or .json).
Format for .txt / .md: one topic per `# Heading`, optional `aliases:` line, then full sentences.
See `samples/jarvis-knowledge-sample.md`. Then ask: "Hey Jarvis, who is Albert Einstein?", "when was he born?", "tell me more".

## Strict mode
Switch on the main screen. JARVIS listens only for words it can use (commands, your apps, skills and Knowledge topics),
which is much more accurate. Turn it off for free-form searches and when training the wake word.
