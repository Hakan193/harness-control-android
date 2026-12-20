# Harness Control

**Claude Code on your phone, and Codex, OpenCode, Gemini CLI and more: an Android app plus a small self-hosted service for working with AI coding agents from anywhere.**
Start an agent on your own server, read its answers like in a messenger, approve its tool calls with one tap, and drop into a real SSH terminal with tmux when the chat is not enough.
No account and no relay server of ours: the phone talks to your machines over SSH. (Optional parts that use other networks are listed under "Privacy and security".)

[![License: Apache-2.0](https://img.shields.io/badge/license-Apache--2.0-blue)](LICENSE)
[![Version 0.9.5](https://img.shields.io/badge/version-0.9.5-informational)](https://github.com/Hakan193/harness-control-android/releases)
![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84)
![Languages: English, German](https://img.shields.io/badge/UI-English%20%7C%20Deutsch-lightgrey)

<p align="center">
  <img src="docs/images/chats.png" width="23%" alt="Chat list: every agent of every server, with its state (working, waiting for you)">
  <img src="docs/images/chat-empty.png" width="23%" alt="A fresh chat with an agent">
  <img src="docs/images/image-preview.png" width="23%" alt="Sending pictures to an agent, with a caption per picture">
  <img src="docs/images/media.png" width="23%" alt="All pictures of a chat in one grid">
</p>
<p align="center"><sub>The screenshots show the German interface with test data. The app has English and German resources and follows the language of the phone (English by default).</sub></p>

## Works with

The app starts these agents from a dialog (folder, model, options), finds them on the server and shows their state.
How much the chat can do depends on what the agent itself offers. The table says what the code does today, not what might be possible (start profiles: `sessions/Harness.kt`; hooks and cards: `server/hcchannel/`). Antigravity CLI, Grok Build and GitHub Copilot CLI have a start profile in the app (model, effort, continue and "allow everything" switches) but no hooks and no recorded screens in the service.

| Agent | Start from the app | Chat with replies | Allow/deny cards | State in the chat list |
|---|---|---|---|---|
| **Claude Code** | yes | yes, through the channel (`hc-mcp`) | yes, structured: permission relay, questions, plans | from hooks |
| **Codex** (Codex CLI) | yes | the whole answer shows as a bubble; text from the app goes in when the hooks say "ready" | yes, through the `PermissionRequest` hook | from hooks |
| **OpenCode** (Open Code) | yes | terminal only | no | from the screen |
| **Gemini CLI** | yes | the answer shows as a bubble; text goes in when the hooks say "ready" | no, terminal | from hooks |
| **Qwen Code** | yes | the answer shows as a bubble; text goes in when the hooks say "ready" (not yet checked against a real run) | no, terminal | from hooks |
| **Aider** | yes | partly: text goes in at an empty prompt; "done" is reported through a notification command | no, terminal | from the screen and a notification command |
| **Goose** | yes | terminal only | no | from the screen |
| **Amp** | yes | terminal only | no | from the screen |
| **Crush** | yes | terminal only | no | from the screen |
| **Antigravity CLI** (`agy`) | yes | terminal only | no | from the screen; the service also reads its limits with `agy usage --json` |
| **Grok Build** | yes | terminal only | no | from the screen |
| **GitHub Copilot CLI** | yes | terminal only | no | from the screen |

"Terminal only" means: you start the agent from the app, then see and use it in the app's terminal while tmux keeps it alive.
Every other agent that runs in a terminal works the same way through the "Other agent" entry of the start dialog.
The agents themselves must be installed and signed in on your server; Harness Control neither includes nor provides them.

## Highlights

AI coding agents run for minutes at a time and keep stopping to ask something. On a phone, a plain terminal is a poor place to answer them.
Harness Control keeps your agents where they run, on your own servers inside tmux, and gives you one list of all of them with their state (*working*, *waiting for you*, *ready*),
a chat with answer buttons where the agent supports it, and the full SSH terminal where it does not.

- **One list for all agents** on all your servers, with a line that says what each one is doing.
- **Chat, not terminal.** Replies, questions with options and allow/deny cards arrive as bubbles you tap. Pictures and files go both ways.
- **A real terminal when you need it.** SSH with extra key rows (ESC, TAB, arrows, CTRL), tmux attach, automatic reconnect.
- **Self-hosted and private.** Access keys made in the app live in the Android Keystore (not exportable, optionally behind fingerprint or face); imported keys are stored encrypted with a Keystore key. No account, no analytics or crash-reporting library, no ads.
- **Pictures lose their metadata** (EXIF, GPS, device data) before they leave the phone (every picture you add is decoded and written anew), and blacked-out areas are real black pixels.
- **Voice.** Dictate to the agent and have replies read aloud, with the services of your phone or, if you choose, a speech provider with your own key.

## Quick start

You need an Android phone (8.0 or newer) and a Linux server you can reach by SSH, with `python3` (3.9+) and `tmux`. The service needs no root and no packages beyond the Python standard library.

**1. Server** (the service in [`server/`](server/)):

```sh
git clone https://github.com/Hakan193/harness-control-android.git
cd harness-control-android/server
./install.sh                    # copies to ~/.local, creates the token, starts a systemd user service
hc-channeld token               # prints the app token: show it once, on a private screen, and copy it
loginctl enable-linger $USER    # optional: keep the service running after logout
```

Without systemd: `./install.sh --no-service`, then run `hc-channeld run` yourself.

**2. Phone.** Download `harness-control-0.9.5.apk` and its `.sha256` file from the [release page](https://github.com/Hakan193/harness-control-android/releases) and check them:

```sh
sha256sum -c harness-control-0.9.5.apk.sha256
apksigner verify --print-certs harness-control-0.9.5.apk
adb install harness-control-0.9.5.apk      # or open the file on the phone
```

**3. Connect.** In the app, add your server (paste `me@server:2222` or a whole `ssh me@server -p 2222` line), create or import an access key,
enter the token from step 1, then tap **New chat**, pick an agent and a folder. Done.

Start every agent through the app, or on the server with `hc-run`, never by hand: `hc-run work -- claude`. The service reads and types only into sessions started this way (`daemon.py`: enrolled sessions are the only tmux targets).

## What it can do

- **Servers and terminal.** One tap connects. Extra key rows, automatic reconnect, a foreground service keeps the connection while the app is in the background, tmux attach.
- **Access keys.** Created inside the Android Keystore (ECDSA P-256, not exportable) or imported (stored encrypted). Every use can ask for fingerprint or face.
  The server's fingerprint is shown on first contact; a changed one is refused unless you accept it explicitly.
- **Chat with agents.** Replies, questions with options and allow/deny cards appear as chat bubbles. Long texts go to the server as a file and the agent gets the path.
- **Files and pictures, both ways.** Send a file, a gallery picture or a camera photo into the agent's folder; the agent can send files back
  (only files from its working folder or the inbox; the service refuses key files, `.env` files and files whose content looks like a secret).
- **Picture editor.** Crop, mark (arrow, frame, freehand), black out areas. The picture is decoded and written anew, so EXIF, GPS, device data,
  comments and embedded previews do not leave the phone, also when you edit nothing. Pictures are scaled to at most 2560 pixels on the long side.
- **Sessions.** See which agents run on a server, start a new one in a folder you pick (with model and options), open its screen or attach it to the chat.
- **Changes.** The files an agent changed since the last commit, the difference per file, commit the ticked files. After a confirmation dialog that shows branch, target and commits, the app can also push the branch (`git push --set-upstream`, never forced, repository hooks off unless you switch them on) and open a pull request with `gh` on the server. Nothing of this runs without that confirmation.
- **Preview.** The page your agent is building, shown inside the app through the SSH connection; the app publishes nothing.
- **Voice.** Dictation, reading aloud and a hands-free mode. See "Voice" below.
- **Backup.** A `.hcbak` file with servers, trusted fingerprints, pinned chats, backgrounds, speech-provider settings and app settings. Imported key files, chat history, quick buttons and start choices with free text go in only with a backup password (the whole file is then encrypted with Argon2id and AES-256-GCM). Vault entries and the API keys of speech providers are included only inside a separate sealed block with its own password, and only if you set one. Keys created in the Android Keystore never leave the phone.
- **Push (optional).** When the app is closed, your own ntfy or UnifiedPush address can announce "reply", "done" and "choice waiting". Reply text is not sent unless you switch that on.
- **Updates from your server (optional).** If you put an APK and its `.sha256` file into a folder on the server, the app can offer it; the installation is done by the system installer after your tap.
- English and German, with help texts on the main screens.

Permissions (as shown by `aapt2 dump permissions` on the release APK): `INTERNET`, `ACCESS_NETWORK_STATE` (only to know whether the speech engine of the phone may use online voices),
`FOREGROUND_SERVICE` with `FOREGROUND_SERVICE_SPECIAL_USE` and `FOREGROUND_SERVICE_MICROPHONE` (keeps the connection, and the microphone in the hands-free mode), `POST_NOTIFICATIONS` and `POST_PROMOTED_NOTIFICATIONS` (the live display of a working chat),
`CAMERA` (scanning an invitation QR code only; optional; photos for chats are taken by the phone's camera app), `RECORD_AUDIO` (dictation, asked when you first tap the microphone button),
`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` (system dialog, on request), `REQUEST_INSTALL_PACKAGES` (only to hand an APK you tapped, an update from your server or a file an agent sent, to the system installer).
Three more come in through libraries and are not in this repository's manifest: `USE_BIOMETRIC` and `USE_FINGERPRINT` (fingerprint or face for keys and the vault) and `WAKE_LOCK`.

## Voice

- **Dictation and reading aloud with the phone's own services** work out of the box. Dictation uses the phone's speech recognizer and reading aloud the system speech engine, so any engine you choose in the Android settings works, with its voices.
  Those services are part of your phone, not of this app: depending on the phone and its provider they may send the sound or text to their provider's servers. Dictation can ask for on-device recognition (Android 12 and newer, where the phone offers it).
- **Offline voices with Piper:** install a system TTS app that runs Piper voices, for example SherpaTTS (free software, on F-Droid), download a voice there and choose it
  in the Android text-to-speech settings. Harness Control then reads aloud with it; Piper voices run on the phone. Check the licence of the voice you choose.
- **Provider voices with your own key:** dictation can use an OpenAI-compatible speech service you choose (presets for OpenAI and Groq, or a server of your own), reading aloud also ElevenLabs.
  You enter your own API key; it is stored encrypted with a key of the Android Keystore and is sent to the service you set. It is not part of an ordinary backup; it is included only inside the sealed vault block if you set a vault password.
  Without such a key the app itself sends no sound or text to any speech provider (the phone's own services above are separate). With one, the sound or text goes to that provider and is subject to its terms.
- **Wake word (optional):** a small speech model (Vosk) is downloaded only when you ask for it, and checked against a checksum.
- Automatic mode: speak, say the send word (or stay silent for a moment), the reply is read to you; "stop" interrupts. A dangerous approval by voice asks once more before it is confirmed.

## Server in detail

The terminal needs only an SSH server. For the chat, the server runs the channel service in [`server/`](server/): a small Python program
(3.9 or newer, **standard library only**, needs `tmux`). Details, wire format and tests are in [`server/README.md`](server/README.md) and [`server/PROTOKOLL.md`](server/PROTOKOLL.md) (the protocol document is in German).

- `hc-channeld` listens on a loopback address only (`127.0.0.1` by default; it refuses to start on any other address) and on a private Unix socket. The app reaches it through the SSH tunnel it already has; the service opens no port to the outside.
- `./install.sh --no-service` installs without systemd; then run `hc-channeld run` yourself. `./install.sh --uninstall` removes program and service.
- `hc-run work -- claude` creates the tmux session `hc-work` on its own tmux server (`tmux -L hc`), puts a fresh secret into its environment and enrolls it with the service.
  If the command is a launcher (`npx`, `node`, `python3` ...), name the tool: `hc-run work --tool claude -- npx ...`.
- Hooks: for Claude Code the app writes `.mcp.json` and `.claude/settings.json` into the working folder when they are missing; for Codex, Gemini CLI and Qwen Code it runs `hc-hook install codex|gemini|qwen` before the start (you can do the same by hand; the old settings file is kept as `.hc-bak`).
  Codex asks once to review new hooks: run `/hooks` in Codex and trust them. For aider, copy `server/examples/aider.conf.yml`.
  More examples are in `server/examples/`.
- Pictures and files: up to 100 MiB per file, quota per session, kept 7 days.

## Known limitations

This is a 0.9 release; the list is what we know, not a promise that nothing else is missing.

- **Inviting a second phone has no counterpart in the service yet.** The app has the screens for sharing a chat with another phone by one-time code, but the channel service in `server/` does not provide the other end. Do not rely on it.
- **One app test fails on this snapshot.** `./gradlew testDebugUnitTest` ends with `2026 tests completed, 1 failed, 79 skipped` and `BUILD FAILED` (about two minutes with a warm cache): 1946 tests pass, 79 integration tests are skipped without `HC_TEST_*`, and `FsStringsTest.everySwitchOfThePageHasAnEnglishAndAGermanLabel` fails.
  The reason is a real fault: the switch "Reduce effects" (`b_effekte_reduzieren`) has no label in `strings_fn.xml`, neither English nor German, so the English interface shows the German title for that one switch. The 0.9.5 APK has the same fault.
  The 731 tests of the service pass (`Ran 731 tests ... OK`). The release APK was built before comments and texts of the source were cleaned up for publication; the program code in `app/src/main` is the same outside comments (see the release notes).
- **The service tests are not hermetic** when a real tmux server named `hc` runs on the same machine: some tests then find its sessions and stop at their own safety check.
  Run them with their own `HOME`, `XDG_CONFIG_HOME` and `TMUX_TMPDIR` and with `TMUX`, `TMUX_PANE`, `HC_SESSION` and `HC_SECRET` unset (see [CONTRIBUTING.md](CONTRIBUTING.md)).
- **The quick start was only partly played through for this release.** `./install.sh --no-service` and `hc-channeld token` ran in an empty home directory (exit 0); the systemd path, the phone steps and a first chat on a fresh machine were not. The service was run on Python 3.12 only; its source is syntax-checked for 3.9 but was not run there.
  The setup of hooks (`hc-hook install`) for Codex, Gemini CLI and Qwen Code was not re-checked against the real programs.
- **Claude Code channels are a research preview** of Anthropic's. The app starts Claude Code with `--dangerously-load-development-channels` for the channel; that may change with Claude Code.
- **Only Claude Code and Codex give approval cards.** A card for another agent needs real recorded screens of that agent first; until then you see the terminal. Antigravity CLI, Grok Build and GitHub Copilot CLI only start from the app and show their state from the screen.
- **Screen profiles are partly synthetic.** OpenCode, Goose, Amp and Crush have a profile (name, start options, abort key) but no documented hook interface, and their screen profiles are not checked against a real run. Antigravity CLI, Grok Build and GitHub Copilot CLI have no service profile at all (the default one applies).
  Qwen Code, Gemini CLI and Aider are likewise unchecked against long real sessions; Qwen Code was not checked against a real run at all.
- **The service is built for one user per server.** Anyone with shell access on that server can read what the service can read. By default it may write below your home directory (`~/.ssh`, `~/.gnupg` and `~/.aws` stay out of reach); narrow it with `./install.sh --workdirs`.
- **The protocol document is in German** (`server/PROTOKOLL.md`); the service README is bilingual.
- **Voice model licences:** the wake-word model is downloaded from its provider on request; its licence was not independently checked here.
- **Some help texts in the app are older than the code.** The help of the Changes screen says "nothing is ever pushed" (`app/src/main/res/values/strings.xml:386`), but the app can push after a confirmation (see above). The help of the vault says it is "not in the backup" (`strings_d.xml:5`) and the hints of the speech-provider keys say "never in a backup" (`strings_c.xml:33-34`), but both can be included in a `.hcbak` inside the sealed vault block if you set a vault password. The German texts say the same. They were left as shipped so that the APK and this source stay the same; this README describes what the code does.
- **Not on Google Play.** Updates are signed with the same key; an APK signed with a different key will not install over an existing one. No iOS version.

## Privacy and security

- The app contains no analytics, crash-reporting or advertising library. Its own network use: SSH to the servers you add, the speech provider you set up (optional), the wake-word model download if you ask for it, and the ntfy or UnifiedPush address you configure for push (optional; pushes arrive through a UnifiedPush app on your phone).
  Not under the app's control: the speech recognizer and speech engine of the phone (see "Voice"). Cleartext traffic is allowed only to the phone itself (`localhost`, `127.0.0.1`: the preview and a speech provider you run on the phone), see `network_security_config.xml` and `RulesTest`.
- No Android backup (`allowBackup=false`, and the data extraction rules exclude everything). SSH login passwords are asked for each time and not stored. The app code contains no logging calls (`RulesTest.noLoggingAnywhere` checks `app/src/main`); the channel service writes a journal of event names without chat text (see `server/README.md`).
- SSH host keys are checked on first contact; a changed key is refused unless you accept it explicitly. The key, backup and vault pages cannot be screenshotted (`FLAG_SECURE`).
- The chat channel is loopback-only on the server, behind the SSH tunnel, with a bearer token of at least 32 characters. Hooks and the channel identify themselves with a per-session secret;
  the service types into enrolled sessions only and presses only a fixed set of keys (`protocol.py`). See "Security notes" in [`server/README.md`](server/README.md).
- Release builds are shrunk and obfuscated with R8 and come with a SHA-256 file. The repository contains no signing key, and `.gitignore` lists key files.
- Found a vulnerability? Please use GitHub's **Report a vulnerability** (Security tab of this repository), see [SECURITY.md](SECURITY.md).

## Build

Needs JDK 17 (the build was run with JDK 17; newer JDKs were not tried) and the Android SDK: platform 37.1 (`platforms;android-37.1`, from `compileSdk = 37` with `compileSdkMinor = 1`), build-tools 36.1.0 and accepted SDK licences (`sdkmanager --licenses`). Gradle and the Kotlin daemon need about 8 GB of free memory.

```sh
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew assembleDebug          # app/build/outputs/apk/debug/, signed with the debug key the Android Gradle Plugin creates on your machine (~/.android/debug.keystore): do not distribute
./gradlew testDebugUnitTest      # ends with BUILD FAILED on this snapshot, see "Known limitations"
```

Release APK:

```sh
./gradlew assembleRelease        # with a key: app/build/outputs/apk/release/app-release.apk; without: app-release-unsigned.apk
```

The signing key is read from the environment (`HC_KEYSTORE`, `HC_KEYSTORE_PASSWORD`, `HC_KEY_ALIAS`, `HC_KEY_PASSWORD`) or from a `keystore.properties` in the project root
(`storeFile`, `storePassword`, `keyAlias`, `keyPassword`). That file and the usual key file types (`*.jks`, `*.keystore`, `*.p12`, `*.pfx`, `*.pem`, `*.key`, `id_*`) are in `.gitignore`.
Create a key once with `keytool -genkeypair -keystore release.jks -alias hc-release -keyalg RSA -keysize 4096 -validity 9125`
and keep it and its password outside the repository and backed up: without it no update can be published.
Without key data `assembleRelease` makes an unsigned APK, `app-release-unsigned.apk`, and Gradle prints no hint. With only some of the four values set it does the same (read from `app/build.gradle.kts`, not tried).
Check a signed APK with `apksigner verify --print-certs app-release.apk` (needs `JAVA_HOME`); on `app-release-unsigned.apk` it reports `DOES NOT VERIFY`, as expected.

`SshLinkIntegrationTest` and the other integration tests need a throwaway SSH server and are skipped unless `HC_TEST_HOST`, `HC_TEST_PORT`, `HC_TEST_USER`, `HC_TEST_PW` and `HC_TEST_KEYDIR` are set.
Never point them at a real server. The service tests are in `server/tests/` (Python, `unittest`, they start their own throwaway tmux server).

## Contributing and licence

See [CONTRIBUTING.md](CONTRIBUTING.md) and [CHANGELOG.md](CHANGELOG.md). Apache License 2.0, see [LICENSE](LICENSE). Third-party components and their licences: [NOTICE](NOTICE), [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md) (licence texts and copyright lines) and the About screen in the app.

## Trademarks

Harness Control is an independent community project. It is not affiliated with, endorsed by or sponsored by Harness Inc., Anthropic, OpenAI, Google or any other vendor named here.
Claude Code, Codex, OpenCode, Gemini CLI, Qwen Code, Aider, Goose, Amp, Crush, Antigravity CLI, Grok Build, GitHub Copilot CLI and all other product and company names belong to their owners and are used only to describe which tools the app works with.

---

## Auf Deutsch

**Steuere deine KI-Coding-Agenten vom Handy: schreibe ihnen wie in einem Messenger, gib ihre Werkzeugaufrufe mit einem Fingertipp frei und öffne bei Bedarf ein echtes SSH-Terminal. Alles läuft auf deinen eigenen Servern.**

- **Funktionen:** Serverliste mit Terminal, Zugangsschlüssel im Android-Keystore, Chat mit Agenten (Antworten, Fragen, Freigabekarten),
  Dateien und Bilder in beide Richtungen, Bildeditor (zuschneiden, Pfeil, Rahmen, Freihand, schwärzen), Sitzungen, Änderungen mit Commit (nach einer Bestätigung auch Push des Zweigs und Pull Request mit `gh`, nie erzwungen), Vorschau,
  Sprache, Sicherung (`.hcbak`). Deutsch und Englisch.
- **Funktioniert mit:** Claude Code, Codex (Codex CLI), OpenCode, Gemini CLI, Aider, Goose, Amp, Qwen Code, Crush, Antigravity CLI, Grok Build und GitHub Copilot CLI: Start aus der App, Zustand in der Chatliste.
  Chat mit Antworten gibt es bei Claude Code und Codex über den Kanal beziehungsweise Hooks, bei Gemini CLI, Qwen Code und Aider eingeschränkt (Tabelle oben);
  Freigabekarten nur bei Claude Code und Codex. Bei allen anderen (auch Antigravity CLI, Grok Build und GitHub Copilot CLI) siehst du das Terminal. Jeder weitere Agent im Terminal läuft über das Terminal.
- **Schnellstart:** Auf dem Server `git clone`, dann `cd harness-control-android/server && ./install.sh`, `hc-channeld token` einmal anzeigen und in die App eintragen
  (Python 3.9+, nur Standardbibliothek, `tmux` nötig, kein Root). Auf dem Handy `harness-control-0.9.5.apk` und die `.sha256`-Datei laden, mit `sha256sum -c` und
  `apksigner verify --print-certs` prüfen, installieren (ab Android 8.0). In der App Server hinzufügen, Schlüssel anlegen, Token eintragen, "Neuer Chat".
  Agenten immer über die App oder mit `hc-run` starten (`hc-run work -- claude`), nie von Hand: der Dienst liest nur angemeldete Sitzungen und tippt nur in diese.
- **Berechtigungen:** zusätzlich zur Liste im englischen Teil: Fingerabdruck/Gesicht (`USE_BIOMETRIC`, `USE_FINGERPRINT`) und `WAKE_LOCK` kommen über Bibliotheken dazu.
- **Bildeditor:** Schwärzen überschreibt die Bildpunkte, es ist keine Ebene darüber. EXIF, GPS, Gerätedaten, Kommentare und eingebettete Vorschaubilder
  verlassen das Handy nicht, auch wenn nichts bearbeitet wurde. Bilder werden auf höchstens 2560 Pixel Kantenlänge verkleinert.
- **Sprache:** Diktat und Vorlesen mit den Diensten des Handys (Spracherkennung und Sprachausgabe gehören zum Handy, nicht zur App; je nach Handy und Anbieter können sie Ton oder Text an dessen Server senden). Offline-Stimmen mit Piper über eine System-TTS-App wie SherpaTTS. Anbieter-Stimmen nur mit **eigenem Schlüssel**:
  Er liegt verschlüsselt auf dem Handy und geht an den eingestellten Dienst. In eine normale Sicherung kommt er nicht; er ist nur im versiegelten Tresor-Block enthalten, wenn du ein Tresor-Kennwort vergibst. Ohne solchen Schlüssel sendet die App selbst keinen Ton und keinen Text an einen Sprachanbieter.
  Das Aufweckwort lädt ein kleines Sprachmodell nur auf deinen Wunsch herunter.
- **Sicherheit:** keine Analyse-Bibliothek, kein Android-Backup, SSH-Passwörter werden nicht gespeichert, Host-Schlüssel geprüft, Kanal nur auf Loopback hinter dem SSH-Tunnel,
  Bilder ohne Metadaten, Release mit R8 verkleinert, SHA-256 zum Prüfen. Der Signaturschlüssel gehört nie ins Repository. Sicherheitslücken bitte über GitHub „Report a vulnerability“ melden, siehe [SECURITY.md](SECURITY.md).
- **Grenzen, ehrlich:** Kanäle von Claude Code sind eine Forschungsvorschau von Anthropic. Die Einladung eines zweiten Handys per Einmalcode hat in der App Bildschirme,
  aber der Dienst in `server/` liefert die Gegenseite noch nicht. Der Dienst ist für eine Person je Server gedacht. Einige Hilfetexte in der App (Änderungen: „es wird nie etwas hochgeladen“; Tresor: nicht in der Sicherung; Anbieter-Schlüssel: „nie in einer Sicherung“) sind älter als der Code und stimmen in diesen Einzelheiten nicht mehr; maßgeblich ist dieser Text. Die Testreihe der App (`./gradlew testDebugUnitTest`) endet für diesen Stand mit `BUILD FAILED`: 2026 Tests, 1946 grün, 79 übersprungen (Integrationstests ohne `HC_TEST_*`), 1 rot: `FsStringsTest.everySwitchOfThePageHasAnEnglishAndAGermanLabel`, weil für den Schalter „Effekte reduzieren“ in `strings_fn.xml` kein Bezeichnungstext steht (die englische Oberfläche zeigt dafür den deutschen Titel; dasselbe gilt für die APK 0.9.5); die 731 Tests des Dienstes laufen grün, der Schnellstart wurde nicht auf einem frischen Rechner durchgespielt. Keine iOS-Version, nicht bei Google Play.
- **Bauen:** `./gradlew assembleRelease`; Schlüssel aus `HC_KEYSTORE`, `HC_KEYSTORE_PASSWORD`, `HC_KEY_ALIAS`, `HC_KEY_PASSWORD` oder aus `keystore.properties` (nicht in git).
- **Lizenz und Unabhängigkeit:** Apache-2.0, siehe `LICENSE`, `NOTICE` und `THIRD_PARTY_LICENSES.md`. Das Projekt ist ein unabhängiges Gemeinschaftsprojekt und gehört nicht zu Harness Inc., Anthropic, OpenAI, Google oder anderen genannten Anbietern, wird von ihnen weder unterstützt noch gefördert; die genannten Namen gehören ihren Inhabern und dienen nur der Beschreibung.
