# Harness Control: channel service

Server part of the Harness Control app. English first, Deutsch weiter unten. License: Apache-2.0.
Python 3.9+, **standard library only** (no third-party packages, so there is nothing to license-check).

## English

### What it does

* **MCP channel for Claude Code** (`hc-mcp`): messages from the phone app reach the running Claude session; replies,
  questions with options and "done" go back to the app. Follows the official channels contract
  (`experimental["claude/channel"]`, `notifications/claude/channel`, reply tool) from
  <https://code.claude.com/docs/en/channels-reference>. Channels are a **research preview**: custom channels only
  load with `--dangerously-load-development-channels`, and the syntax may change.
* **Daemon** (`hc-channeld`): small HTTP service on `127.0.0.1` (and a 0600 Unix socket). The app reaches it through
  an SSH tunnel, so no port is open to the outside. JSON over one long-lived event stream (SSE) plus short POSTs.
  Wire format: [PROTOKOLL.md](PROTOKOLL.md).
* **Choice cards, structured first.** Claude Code: allow/deny of tool use through the documented **permission relay**
  of the channel (Claude Code >= 2.1.234, `source: "permission"`), `AskUserQuestion` and `ExitPlanMode` through a
  `PermissionRequest` **hook of type http** (`source: "hook"`, answered with `updatedInput`). Only what is no tool (5-hour limit,
  `/model`, login) is **read from the terminal** as a fallback (`tmux capture-pane`, `source: "terminal"`, "detected from
  terminal"): a **display-only card** ("Claude is waiting in the terminal for your choice", `actionable: false`). The service never
  sends keys because of what is on screen; `choose` on such a card is 409 `terminal_only`, a tap opens the terminal view, where `key`
  (with `terminal_view: true`) is the user's own typing. For Claude tool approvals, questions and plans **no key is ever simulated**:
  the kind of a screen menu (limit, model, login) comes only from the exact option names (fixed list in code), never from words in a
  command or description, and a screen with approval structure is closed for the screen path. Text typed in the app (when no channel is connected) goes into the
  terminal for Claude only when the **hooks** say it is ready (Stop / idle_prompt, no approval or prompt open since; no hook seen = `no_hook_state`), and then only if the screen agrees (second lock); other tools: screen check only. The app shows "approvals at the terminal only" while a session reports
  `approvals: "terminal"`: it turns `"relay"` only after Claude Code really sent a relay request (not by version) and goes back at once
  when the shim disconnects. Screen cards are not pushed. Tools without recorded real screens (codex, gemini, aider, default) show **no
  cards**; you see the terminal. A tool gets cards only after real recorded screens exist and its menus are added to `KNOWN_MENUS` in `menus.py` (a profile flag alone cannot open the lock).
* **Push**: ntfy / UnifiedPush endpoint with a configurable URL. Only "reply", "done" and "choice waiting" notify,
  never terminal output.
* **Hooks** for Claude Code, Codex CLI, Gemini CLI and Qwen Code, and a notification command for aider: they report "done" to the same daemon.

### Install (no root)

```
./install.sh                # copies to ~/.local, creates the token (0600), starts the systemd user service
./install.sh --no-service   # without systemd: run `hc-channeld run` yourself
hc-channeld token           # print the app token ONCE, on a private screen; enter it in the app
loginctl enable-linger $USER   # optional: keep the service running after logout
```
Needs `python3` and `tmux`. `./install.sh --uninstall` removes program and service, keeps `~/.config/harness-control`.

**Working folders.** The unit keeps `/home` read-only (`ProtectHome=read-only`), but the diff chip and "undo" of a turn write into the
repository of the working folder. `install.sh` therefore opens exactly the folders in `~/.config/harness-control/workdirs`
(one per line; default `$HOME`) through a drop-in `~/.config/systemd/user/hc-channeld.service.d/workdirs.conf`.
Narrower is safer, wider is simpler: `./install.sh --workdirs ~/src:/srv/work` (colon-separated, absolute, no spaces; a re-install keeps the list).
Even where `$HOME` is open, `~/.ssh`, `~/.gnupg`, `~/.aws` stay unreachable for the service and `~/.config/systemd`, `~/.local/bin`, the installed
library and the shell start-up files stay read-only (a hijacked service cannot plant a start-up command there). A session started with `hc-run`
outside the list gets a hint; without the right the log says `turn_snapshot_failed why=OSError` and the app shows no chip.

### Connect Claude Code

1. Start the harness with **`hc-run`**, never by hand: `hc-run work -- claude --dangerously-load-development-channels
   server:harness-control`. It creates the tmux session `hc-work` on its **own tmux server** (`tmux -L hc`), puts a fresh
   secret into that session's environment (`HC_SESSION`, `HC_SECRET`) and enrolls the session with `hc-channeld`.
   Only enrolled sessions are ever read or typed into. See "Security notes".
   If the command is a launcher (`npx`, `node`, `bunx`, `python3` ...) pass the tool: `hc-run work --tool claude -- npx ...`; `hc-run` refuses to guess.
   Options go **before** the name (`hc-run -d work -- claude`); after the name everything belongs to the command, and `hc-run work -d -- claude` is refused with a hint.
   The secret never appears in a process argument (`ps` shows those to every user of the server): it goes through a private file (mode 600, deleted at once) and the tmux session environment.
   For test runs, `hc-run --isolated test -- claude` gives the session its own `CLAUDE_CONFIG_DIR` (`~/.config/harness-control/isolated/<name>`, empty `settings.json`, login linked from `~/.claude`), so the hooks and permissions of your own `~/.claude/settings.json` do not run in it.
2. Add `examples/mcp.json` to the project `.mcp.json` (or `~/.claude.json`). It passes `HC_SESSION`/`HC_SECRET` on to `hc-mcp`.
3. Merge `examples/claude-settings.json` into `~/.claude/settings.json`. It adds the hooks (working / waiting /
   done) and allows the three tools so that replies do not ask for permission each time.
   The `PreToolUse` hook (0.9.2) tells the app what the agent does right now (tool name plus a harmless target: a file name, the program of a command or the description Claude gave it; never file contents or command
   arguments, PROTOKOLL.md 7l, `hook.tool_target`); without it the app simply shows no tool line. Each call costs one short `hc-hook` start (timeout 2 s).
4. Accept the prompts in the attached session (detach: `Ctrl-b d`; re-attach: `tmux -L hc attach -t =hc-work`).
   Needs a claude.ai or Console login; Team/Enterprise orgs must enable channels.
5. Permission relay is on by default (`HC_PERMISSION_RELAY=0` turns it off): the terminal dialog stays open, the first
   answer (terminal or app) wins. AskUserQuestion and ExitPlanMode are answered by the http hook from `examples/claude-settings.json`
   (it posts to `http://127.0.0.1:7437/v1/hook/claude` with the session secret `$HC_SECRET`; change the port if you did; with the
   Bash sandbox on add `127.0.0.1` to `sandbox.network.allowedDomains`; hook timeout 120 s; no answer in time = the normal dialog stays).

### Other tools

`hc-hook install codex|gemini|qwen` writes the hook entries into the tool's own settings file (`~/.codex/hooks.json`, `~/.gemini/settings.json`,
`~/.qwen/settings.json`): once per event, everything else stays, the old file is copied to `<file>.hc-bak`, a file that is not the expected JSON is refused.
Examples as files: `examples/codex-hooks.json`, `examples/gemini-settings.json`, `examples/qwen-settings.json`, `examples/aider.conf.yml`
(`notifications_command`), the old `examples/codex-config.toml` (`notify`, only the end of a turn). Start those tools with
`hc-run <name> -- codex|gemini|qwen|aider ...` as well so that hooks, menus and the text fallback work. Hooks only report when `HC_SECRET` is set, i.e. inside a session made by `hc-run`.
**Claude limits in the app (5 h and week):** Claude Code gives `rate_limits` only to the status line command (docs: Customize your status line). For a session started with `hc-run` put
`"statusLine": {"type": "command", "command": "hc-statusline"}` into its settings (the user's own line stays: `hc-statusline -- /path/to/old-statusline.sh`). `hc-statusline` keeps the JSON in
`~/.config/harness-control/usage/<session>.json` (only with `HC_SESSION`, i.e. inside `hc-run`) and prints what the old command prints. Without it the app shows "Limit: no data yet".
**Codex:** the lifecycle hooks give working / ready / done with the whole answer (the app shows it as a bubble), subagents, and the **approval card**:
the `PermissionRequest` hook waits for the app (Codex asks in the terminal as usual if nobody answers). Codex asks once to review the new hooks:
run `/hooks` in Codex and trust them. Text from the app goes into the terminal only when the hooks say "ready" and no dialog is on the screen.
opencode, goose, Amp and Crush have a profile (abort key) but no documented hook interface; their text route stays closed without an `idle` line.
Their menu profiles and screens are **synthetic**, see the honesty note in PROTOKOLL.md section 6.

### Subagents, first-start dialogs, `request_secret`

* The service counts running subagents per session by `agent_id` (`SubagentStart`/`SubagentStop` hooks of Claude Code, Codex, Qwen Code) and reports
  `subagents` in `session` and `state` events: the app shows "waiting for subagents" (PROTOKOLL.md 7e).
* First-start dialogs of the tool (development channels, autocompact notice, Code Mode, folder trust) show up as **display-only cards** ("waiting in the terminal"): no key is ever sent for them (PROTOKOLL.md 7f).
* `request_secret(name, reason, target)` (Claude Code, channel): the user approves in the app, the **app** writes the value into a `.env` file of the working folder over its own SSH channel and
  reports only the outcome; the service and the AI never see the value (PROTOKOLL.md 7g). Once the value is on the server an AI with shell access can read it: that is the limit of this design.

### Pictures and files (both ways)

The app uploads with `POST /v1/upload` (Bearer, streamed, `files.max_bytes` 100 MiB, quota per session, kept 7 days); Claude gets
`attachment_id` and, for pictures, `image_path` in the channel message (the same meta keys the official Telegram channel plugin uses) and `download_attachment`.
Claude sends files with `reply(text, files:[...])`: **only** files that resolve into the session's working folder or its inbox, never
secrets (`.env`, keys, `.ssh`, `.config`, ... by name, hard links, and by **content**: key blocks, tokens, `PASSWORD=` lines); the service copies from the opened file (no swap between check and copy) and tells Claude that file content is untrusted; the app fetches them with `GET /v1/files/<id>?session=`. Details and the locks:
[PROTOKOLL.md](PROTOKOLL.md) section 7c.

Text looks in replies: the app draws **bold**, *italic*, `~~strikethrough~~`, `++underline++`, `` `code` ``, lists, tables, headings, `> quotes` and links, and
colour from a fixed palette only: `{rot}`, `{gruen}`, `{gelb}` (orange-yellow), `{blau}`, `{gold}`, written `{rot}text{/rot}` (any other name stays plain text; the shade
follows the light or dark theme). Marks inside code stay literal, an unclosed mark stays text. The shim tells Claude this in its instructions and in the `reply` tool.

### Configuration

`~/.config/harness-control/channel.json`, see `examples/channel.json`. Without a file the defaults are:
TCP `127.0.0.1:7437`, tmux server `hc` (`tmux_socket`, must match `hc-run --socket`), no push. The host must be loopback, anything else is refused at start.
Push: `notify.url` = your own ntfy topic or UnifiedPush endpoint. `include_text` is off by default so that
reply text never leaves your server unless you ask for it.
`forget_after` (seconds, default 86400 = 24 h): a session that has ended and whose tmux session is gone is dropped from the service's tables after this time
(the app can also drop it at once with the command `forget`; a running session is never touched).
`update_dir` (default empty = off): a folder with `harness-control-<version>.apk` and `harness-control-<version>.apk.sha256` (`<hex>  <file>`), e.g. `/srv/harness-control/dist`.
The service offers the highest version to the app (in `GET /v1/hello` and as the download `GET /v1/update/apk`, token needed, up to 256 MiB); debug builds and
files without a matching checksum file are ignored. The service only reads the folder: `ProtectHome=read-only` of the unit is enough (PROTOKOLL.md 7k).

### Security notes

* Loopback only, bearer token (at least 32 characters; an empty or short token file stops the service instead of
  switching login off), `Origin`/`Host` checks against browser pages on the same machine, 15 s timeout per connection,
  checked `Content-Length` and JSON depth.
* The Unix socket is 0600 in a directory that must be private and ours (checked, also for the `/tmp/hc-<uid>` fallback).
  It carries only enroll, hook and agent stream without a token; the app API needs the token there too. The agent
  stream is not reachable over TCP.
* Screen-read menus: none above the user's input (box or line with text), no cards at all for tools without recorded
  screens; they are display only (no key is sent because of the screen; `key` only from the terminal view). Pasted text loses
  control characters (no `ESC [201~` paste-jacking).
* Push goes to `https` (or `http` on localhost) only and never follows redirects (the token would travel along).
* The installed commands start with `python3 -I`: a `json.py` in the current directory is not imported.
* The systemd unit is hardened (`UMask=0077`, no capabilities, syscall filter, kernel/proc/home protection);
  `systemd-analyze security --offline=true systemd/hc-channeld.service` (systemd 255) rates the unit file 1.9 (measured again on 19.12.2026; the drop-in `workdirs.conf` is not part of that figure).
* **Targets are registered, never inferred (fix for the 13.12.2026 incident).** The daemon talks to tmux only through
  one function that requires `-L hc*` (an own tmux server, never the default one) and `hc-*` targets. A session becomes
  a target only through `hc-run`, which enrolls it (`POST /v1/enroll`, Unix socket only): the daemon checks that the
  session carries the same secret in its tmux environment. Hooks and `hc-mcp` identify themselves with that secret
  (`HC_SECRET`), not with `TMUX`, `TMUX_PANE` or the working directory; without it they send nothing. Before, any
  process in any tmux session (for example an agent's shell) that called the hook steered that session. After a daemon
  restart the `hc-*` sessions on the own server are enrolled again from their tmux environment. The secret protects
  against mix-ups through inherited environment, not against a hostile process of the same user (it can run tmux itself).
* The app may only press a fixed set of keys (`Up Down Left Right Enter Escape Tab BTab Space BSpace C-c 0-9 y n`).
* Before sending keys to a menu the daemon re-reads the screen and refuses if the menu changed (no Enter into the wrong prompt).
* The app's vault does not send secrets through this service (the app writes `.env` over its own SSH channel); the MCP instructions tell the model not to send secrets.
* No chat text goes into the journal: its one writer (`Hub.log`, `daemon.py`) takes event names and short values cut to plain characters, and the HTTP access log is switched off (`log_message`).

### Tests

```
python3 -m unittest discover -s tests -t .     # unit, MCP over stdio, HTTP, real tmux (hc-test-* sessions), end-to-end
python3 tests/mutation.py                     # mutation probe (copies the tree, original untouched)
```
Real tmux tests run on their own tmux server (`-L hc-test-<pid>`), only create sessions named `hc-test-*` running a fake
menu program and kill exactly those. All test tmux calls go through `tests/helpers.py`, which aborts on any other socket
or target; `TMUX` and `TMUX_PANE` are removed from the environment of every test process.
`tests/test_incident.py` replays the incident (a caller with a foreign `TMUX_PANE`; nothing may be typed there).

**Not run, described only: integration test with a real Claude Code.** Needs an empty working directory with an `.mcp.json`
from `examples/mcp.json`, `hc-channeld run`, then there `hc-run --socket hc-test test-claude -- claude
--dangerously-load-development-channels server:harness-control` (own tmux server `hc-test`, so no other session is touched). Check: (1) `POST /v1/send {"type":"message","text":"say hi with the reply tool"}` produces an
assistant `message` event; (2) trigger a permission prompt with `ask Claude to run: ls` and confirm the `choice` card and
that `choose` closes it; (3) `/model` and the limit screen should be recorded with `tmux capture-pane -p -J` and added to
`tests/fixtures/screens` to replace the re-created Claude fixtures.

---

## Deutsch

### Was es tut

* **MCP-Channel für Claude Code** (`hc-mcp`): Nachrichten der Handy-App gelangen in die laufende Claude-Sitzung;
  Antworten, Fragen mit Optionen und „fertig“ gehen an die App zurück. Hält sich an den offiziellen Channels-Vertrag
  (<https://code.claude.com/docs/en/channels-reference>). Channels sind eine **Forschungsvorschau**: eigene Channels
  laden nur mit `--dangerously-load-development-channels`, die Syntax kann sich ändern.
* **Dienst** (`hc-channeld`): kleiner HTTP-Dienst auf `127.0.0.1` (und einem Unix-Socket, 0600). Die App erreicht ihn per
  SSH-Tunnel, es ist kein Port nach außen offen. JSON über einen langlebigen Ereignisstrom (SSE) plus kurze POSTs.
  Format: [PROTOKOLL.md](PROTOKOLL.md).
* **Auswahlkarten, zuerst strukturiert.** Claude Code: Erlauben/Ablehnen von Werkzeugen über das dokumentierte
  **Permission-Relay** des Channels (ab Claude Code 2.1.234, `source: "permission"`), `AskUserQuestion` und `ExitPlanMode` über einen
  `PermissionRequest`-**Hook vom Typ http** (`source: "hook"`, Antwort per `updatedInput`). Nur was kein Werkzeug ist
  (5-Stunden-Limit, `/model`, Login) wird als Ersatzweg **aus dem Terminal gelesen** (`tmux capture-pane`, `source: "terminal"`,
  „aus Terminal erkannt“): eine **reine Anzeige-Karte** („Claude wartet im Terminal auf deine Wahl“, `actionable: false`). Der Dienst sendet nie Tasten
  aufgrund des Bildschirms; `choose` darauf ist 409 `terminal_only`, ein Tipp öffnet die Terminal-Ansicht, in der `key` (mit
  `terminal_view: true`) das eigene Tippen des Nutzers ist. Bei Claude wird für Werkzeug-Freigaben, Fragen und Pläne **nie eine Taste
  simuliert**. Werkzeuge ohne aufgenommene echte
  Bildschirme (codex, gemini, aider, default) zeigen **keine Karten**; man sieht das Terminal. Dafür braucht es zuerst
  echte aufgenommene Bildschirme und einen Eintrag in `KNOWN_MENUS` (`menus.py`); ein Profil-Schalter allein öffnet die Sperre nicht.
  Die Art eines Bildschirm-Menüs (Limit, Modell, Login) ergibt sich nur aus den exakten Optionsnamen (feste Liste im Code), nie aus
  Wörtern in Befehl oder Beschreibung; ein Bildschirm mit Freigabe-Struktur ist gesperrt. Text aus der App geht nur an einem leeren
  Prompt ins Terminal (Profil `idle`); bei Claude entscheidet zuerst der Hook-Zustand (Stop/idle_prompt = bereit, seitdem keine Freigabe offen; ohne Hook-Ereignis `no_hook_state`), der Bildschirm ist nur die zweite Sperre. Solange eine Sitzung `approvals: "terminal"` meldet, zeigt die App „Freigaben nur im Terminal“;
  es wird erst `"relay"`, wenn Claude Code wirklich eine Relay-Anfrage geschickt hat (nicht nach Version), und fällt bei Trennung des Shims sofort zurück. Bildschirm-Karten lösen keine Benachrichtigung aus.
* **Benachrichtigung**: ntfy-/UnifiedPush-Adresse frei einstellbar. Nur „Antwort“, „fertig“ und „Auswahl wartet“
  lösen aus, nie Terminal-Ausgaben.
* **Hooks** für Claude Code, Codex CLI, Gemini CLI und Qwen Code sowie ein Benachrichtigungsbefehl für aider melden „fertig“ an denselben Dienst.

### Installation (ohne root)

```
./install.sh                # kopiert nach ~/.local, legt das Token an (0600), startet den systemd-User-Dienst
./install.sh --no-service   # ohne systemd: `hc-channeld run` selbst starten
hc-channeld token           # Token EINMAL anzeigen, auf einem privaten Bildschirm, in die App eintragen
loginctl enable-linger $USER   # optional: Dienst läuft nach dem Abmelden weiter
```
Braucht `python3` und `tmux`. `./install.sh --uninstall` entfernt Programm und Dienst, `~/.config/harness-control` bleibt.

**Arbeitsordner.** Die Unit hält `/home` schreibgeschützt (`ProtectHome=read-only`), aber der Änderungs-Chip und „Zurücksetzen“ eines Zuges
schreiben in das Repository des Arbeitsordners. `install.sh` öffnet deshalb genau die Ordner aus `~/.config/harness-control/workdirs`
(einer je Zeile; ab Werk `$HOME`) über ein Drop-in `~/.config/systemd/user/hc-channeld.service.d/workdirs.conf`.
Enger ist sicherer, weiter ist bequemer: `./install.sh --workdirs ~/src:/srv/work` (durch Doppelpunkt getrennt, absolut, ohne Leerzeichen;
eine Neuinstallation behält die Liste). Auch wo `$HOME` offen ist, bleiben `~/.ssh`, `~/.gnupg`, `~/.aws` für den Dienst unerreichbar und
`~/.config/systemd`, `~/.local/bin`, die installierte Bibliothek und die Start-Dateien der Shell schreibgeschützt (ein gekaperter Dienst kann
dort keinen Startbefehl ablegen). Eine mit `hc-run` außerhalb der Liste gestartete Sitzung bekommt einen Hinweis; ohne das Recht steht im Journal
`turn_snapshot_failed why=OSError` und die App zeigt keinen Chip.

### Claude Code anbinden

1. Den Harness **mit `hc-run`** starten, nie von Hand: `hc-run work -- claude --dangerously-load-development-channels
   server:harness-control`. Das legt die tmux-Sitzung `hc-work` auf einem **eigenen tmux-Server** an (`tmux -L hc`), schreibt
   ein frisches Geheimnis in deren Umgebung (`HC_SESSION`, `HC_SECRET`) und meldet die Sitzung bei `hc-channeld` an.
   Nur angemeldete Sitzungen werden gelesen oder bekommen Tasten. Siehe „Sicherheit“.
   Ist der Befehl ein Starter (`npx`, `node`, `bunx`, `python3` ...), das Werkzeug angeben: `hc-run work --tool claude -- npx ...`; `hc-run rät nicht`.
   Optionen stehen **vor** dem Namen (`hc-run -d work -- claude`); hinter dem Namen gehört alles zum Befehl, `hc-run work -d -- claude` wird mit einem Hinweis abgelehnt.
   Das Geheimnis steht nie in einem Prozess-Argument (`ps` zeigt die jedem Benutzer des Servers): es geht über eine private Datei (Rechte 600, sofort gelöscht) und die tmux-Sitzungsumgebung.
   Für Testläufe gibt `hc-run --isolated test -- claude` der Sitzung ein eigenes `CLAUDE_CONFIG_DIR` (`~/.config/harness-control/isolated/<Name>`, leere `settings.json`, Anmeldung aus `~/.claude` verlinkt): Hooks und Rechte der eigenen `~/.claude/settings.json` laufen dort nicht.
2. `examples/mcp.json` in die `.mcp.json` des Projekts (oder `~/.claude.json`) übernehmen. Sie reicht `HC_SESSION`/`HC_SECRET` an `hc-mcp` weiter.
3. `examples/claude-settings.json` in `~/.claude/settings.json` einmischen: Hooks (arbeitet / wartet / fertig) und die
   Freigabe der drei Werkzeuge, damit Antworten nicht jedes Mal nachfragen.
4. Abfragen in der verbundenen Sitzung bestätigen (lösen: `Strg-b d`; wieder verbinden: `tmux -L hc attach -t =hc-work`).
   Braucht Anmeldung über claude.ai oder Console; Team-/Enterprise-Organisationen müssen Channels freischalten.
5. Das Permission-Relay ist standardmäßig an (`HC_PERMISSION_RELAY=0` schaltet es ab): der Terminal-Dialog bleibt offen, die
   erste Antwort (Terminal oder App) gilt. AskUserQuestion und ExitPlanMode beantwortet der HTTP-Hook aus `examples/claude-settings.json`
   (er postet an `http://127.0.0.1:7437/v1/hook/claude` mit dem Sitzungsgeheimnis `$HC_SECRET`; Port anpassen, falls geändert; bei
   eingeschaltetem Bash-Sandbox `127.0.0.1` in `sandbox.network.allowedDomains` eintragen; Hook-Timeout 120 s; keine Antwort rechtzeitig = der normale Dialog bleibt).

### Andere Werkzeuge

`hc-hook install codex|gemini|qwen` trägt die Hook-Einträge in die Einstellungsdatei des Werkzeugs ein (`~/.codex/hooks.json`, `~/.gemini/settings.json`,
`~/.qwen/settings.json`): je Ereignis einmal, alles andere bleibt, die alte Datei wird als `<datei>.hc-bak` gesichert, eine Datei ohne die erwartete Form wird abgelehnt.
Beispiele als Dateien: `examples/codex-hooks.json`, `examples/gemini-settings.json`, `examples/qwen-settings.json`, `examples/aider.conf.yml`
(`notifications_command`), das alte `examples/codex-config.toml` (`notify`, nur das Ende eines Zuges). Auch diese Werkzeuge mit
`hc-run <name> -- codex|gemini|qwen|aider ...` starten, sonst gehen Hooks, Menüs und Text-Rückfall nicht. Hooks melden nur, wenn `HC_SECRET` gesetzt ist, also innerhalb einer Sitzung von `hc-run`.
**Claude-Limits in der App (5 h und Woche):** Claude Code gibt `rate_limits` nur an den Statuszeilen-Befehl (Doku: Customize your status line). Für eine Sitzung von `hc-run` in deren Einstellungen
`"statusLine": {"type": "command", "command": "hc-statusline"}` eintragen (die eigene Zeile bleibt: `hc-statusline -- /pfad/zur/alten-statusline.sh`). `hc-statusline` legt das JSON nach
`~/.config/harness-control/usage/<sitzung>.json` (nur mit `HC_SESSION`, also in `hc-run`) und gibt aus, was der alte Befehl ausgibt. Ohne das zeigt die App „Limit: noch keine Daten“.
**Codex:** die Lebenszyklus-Hooks liefern arbeitet / bereit / fertig mit der ganzen Antwort (die App zeigt sie als Blase), Subagenten und die **Freigabe-Karte**:
der `PermissionRequest`-Hook wartet auf die App (antwortet niemand, fragt Codex wie gewohnt im Terminal). Codex verlangt, neue Hooks einmal zu prüfen:
`/hooks` im Codex öffnen und vertrauen. Text aus der App geht nur ins Terminal, wenn die Hooks „bereit“ sagen und kein Dialog auf dem Bildschirm steht.
opencode, goose, Amp und Crush haben ein Profil (Abbruchtaste), aber keine dokumentierte Hook-Schnittstelle; ihr Textweg bleibt ohne `idle`-Zeile zu.
Deren Menü-Profile und Bildschirme sind **synthetisch** (Hinweis in PROTOKOLL.md Abschnitt 6).

### Subagenten, Erststart-Dialoge, `request_secret`

* Der Dienst zählt laufende Subagenten je Sitzung nach `agent_id` (Hooks `SubagentStart`/`SubagentStop` von Claude Code, Codex, Qwen Code) und meldet `subagents` in `session`- und `state`-Ereignissen:
  die App zeigt „wartet auf Subagenten“ (PROTOKOLL.md 7e).
* Erststart-Dialoge des Werkzeugs (Development Channels, Autocompact-Hinweis, Code Mode, Ordner-Vertrauen) erscheinen als **reine Anzeige-Karte** („wartet im Terminal“): dafür wird nie eine Taste gesendet (PROTOKOLL.md 7f).
* `request_secret(name, reason, target)` (Claude Code, Kanal): der Nutzer gibt in der App frei, die **App** schreibt den Wert über ihren eigenen SSH-Kanal in eine `.env`-Datei im Arbeitsordner und
  meldet nur den Ausgang; Dienst und KI sehen den Wert nie (PROTOKOLL.md 7g). Steht der Wert auf dem Server, kann eine KI mit Shell ihn lesen: das ist die Grenze dieses Entwurfs.

### Bilder und Dateien (in beide Richtungen)

Die App lädt mit `POST /v1/upload` hoch (Bearer, gestreamt, `files.max_bytes` 100 MiB, Quote je Sitzung, 7 Tage Lebensdauer); Claude bekommt
`attachment_id` und bei Bildern `image_path` in der Channel-Nachricht (dieselben Meta-Schlüssel wie im offiziellen Telegram-Channel-Plugin) sowie `download_attachment`.
Claude sendet Dateien mit `reply(text, files:[...])`: **nur** Dateien, die in den Arbeitsordner der Sitzung oder ihre Inbox auflösen, nie
Geheimnisse (`.env`, Schlüssel, `.ssh`, `.config`, ... nach Name, harten Links und **Inhalt**: Schlüsselblöcke, Token, `PASSWORD=`-Zeilen); der Dienst kopiert aus der geöffneten Datei (kein Austausch zwischen Prüfung und Kopie) und sagt Claude, dass Dateiinhalt nicht vertrauenswürdig ist; die App holt sie mit `GET /v1/files/<id>?session=`. Einzelheiten und Sperren:
[PROTOKOLL.md](PROTOKOLL.md) Abschnitt 7c.

Textformate in Antworten: die App stellt **fett**, *kursiv*, `~~durchgestrichen~~`, `++unterstrichen++`, `` `Code` ``, Listen, Tabellen, Überschriften, `> Zitate` und Links dar,
dazu Farbe nur aus einer festen Palette: `{rot}`, `{gruen}`, `{gelb}` (orange-gelb), `{blau}`, `{gold}`, geschrieben `{rot}Text{/rot}` (jeder andere Name bleibt Text; der Farbton
folgt dem hellen oder dunklen Thema). Zeichen in Code bleiben wörtlich, eine nicht geschlossene Marke bleibt Text. Der Shim sagt das Claude in seinen Anweisungen und im Werkzeug `reply`.

### Einstellungen

`~/.config/harness-control/channel.json`, Vorlage `examples/channel.json`. Ohne Datei: TCP `127.0.0.1:7437`, tmux-Server `hc` (`tmux_socket`, muss zu `hc-run --socket` passen), kein Push.
Die Adresse muss Loopback sein, alles andere verweigert der Start. Push: `notify.url` = eigenes ntfy-Topic oder
UnifiedPush-Endpunkt. `include_text` ist aus, damit Antworttext den Server nur auf ausdrücklichen Wunsch verlässt.
`forget_after` (Sekunden, Standard 86400 = 24 h): eine beendete Sitzung ohne tmux-Sitzung verschwindet nach dieser Zeit aus den Tabellen des Dienstes
(die App kann sie mit dem Befehl `forget` auch sofort entfernen; eine laufende Sitzung wird nie berührt).
`update_dir` (Standard leer = aus): Ordner mit `harness-control-<version>.apk` und `harness-control-<version>.apk.sha256` (`<hex>  <datei>`), z. B. `/srv/harness-control/dist`.
Der Dienst bietet der App die höchste Version an (in `GET /v1/hello` und als Download `GET /v1/update/apk`, Token nötig, bis 256 MiB); Debug-Dateien und
Dateien ohne passende Prüfsummen-Datei werden übergangen. Der Dienst liest den Ordner nur: `ProtectHome=read-only` der Einheit genügt (PROTOKOLL.md 7k).

### Sicherheit

* Nur Loopback, Bearer-Token (mindestens 32 Zeichen; eine leere oder zu kurze Token-Datei stoppt den Dienst, statt die
  Anmeldung abzuschalten), `Origin`-/`Host`-Prüfung gegen Webseiten auf demselben Rechner, 15 s Zeitlimit je Verbindung,
  geprüfte `Content-Length` und JSON-Tiefe.
* Unix-Socket 0600 in einem Ordner, der privat sein und dir gehören muss (geprüft, auch für den Rückfall `/tmp/hc-<uid>`).
  Er trägt ohne Token nur Anmeldung, Hook und Agent-Stream; die App-Schnittstelle braucht auch dort das Token. Der
  Agent-Stream ist über TCP nicht erreichbar.
* Aus dem Bildschirm gelesene Menüs: keines über der Eingabe des Nutzers (Box oder Zeile mit Text), gar keine Karten für
  Werkzeuge ohne aufgenommene Bildschirme; sie sind nur Anzeige (aufgrund des Bildschirms wird keine Taste gesendet, `key` nur
  aus der Terminal-Ansicht). Eingefügter Text verliert Steuerzeichen (kein Paste-Jacking mit `ESC [201~`).
* Push nur an `https` (oder `http` auf localhost), Weiterleitungen werden nicht verfolgt (das Token würde mitreisen).
* Die installierten Befehle starten mit `python3 -I`: eine `json.py` im aktuellen Ordner wird nicht importiert.
* Die systemd-Unit ist gehärtet (`UMask=0077`, keine Capabilities, Systemaufruf-Filter, Schutz für Kernel/Proc/Home);
  `systemd-analyze security --offline=true systemd/hc-channeld.service` (systemd 255) bewertet die Unit-Datei mit 1,9 (am 19.12.2026 erneut gemessen; das Drop-in `workdirs.conf` ist in dieser Zahl nicht enthalten).
* **Ziele werden angemeldet, nie abgeleitet (Korrektur eines früheren Sicherheitsvorfalls).** Der Dienst spricht nur über eine
  Funktion mit tmux, die `-L hc*` (eigener tmux-Server, nie der Standard-Server) und `hc-*`-Ziele verlangt. Eine Sitzung
  wird erst durch `hc-run` zum Ziel, das sie anmeldet (`POST /v1/enroll`, nur Unix-Socket): der Dienst prüft, dass die
  Sitzung dasselbe Geheimnis in ihrer tmux-Umgebung trägt. Hooks und `hc-mcp` weisen sich mit diesem Geheimnis aus
  (`HC_SECRET`), nicht mit `TMUX`, `TMUX_PANE` oder dem Arbeitsordner; ohne Geheimnis senden sie nichts. Vorher steuerte
  jeder Prozess in irgendeiner tmux-Sitzung (z. B. die Shell eines Agenten), der den Hook aufrief, diese Sitzung. Nach einem
  Neustart des Dienstes werden die `hc-*`-Sitzungen des eigenen Servers aus ihrer tmux-Umgebung wieder angemeldet. Das
  Geheimnis schützt vor Verwechslung durch geerbte Umgebung, nicht vor einem feindlichen Prozess desselben Benutzers (der kann tmux selbst aufrufen).
* Die App darf nur feste Tasten senden (`Up Down Left Right Enter Escape Tab BTab Space BSpace C-c 0-9 y n`).
* Vor dem Senden liest der Dienst den Bildschirm neu und bricht ab, wenn das Menü anders ist (kein Enter in die falsche Abfrage).
* Der Tresor der App schickt Geheimnisse nicht über diesen Dienst (die App schreibt die `.env` über eine eigene SSH-Verbindung); die MCP-Anweisung sagt dem Modell, keine Geheimnisse zu senden.
* Chat-Text kommt nicht ins Journal: dessen einziger Schreiber (`Hub.log`, `daemon.py`) nimmt Ereignisnamen und kurze, auf einfache Zeichen gekürzte Werte, und das HTTP-Zugriffsprotokoll ist abgeschaltet (`log_message`).

### Tests

```
python3 -m unittest discover -s tests -t .     # Unit, MCP über stdio, HTTP, echtes tmux (hc-test-*), Ende-zu-Ende
python3 tests/mutation.py                     # Mutationsprobe (arbeitet auf einer Kopie, Original unberührt)
```
Die echten tmux-Tests laufen auf einem eigenen tmux-Server (`-L hc-test-<pid>`), legen nur Sitzungen `hc-test-*` mit einem
Menü-Attrappenprogramm an und löschen genau diese. Alle tmux-Aufrufe der Tests gehen durch `tests/helpers.py`; der bricht bei
jedem anderen Socket oder Ziel ab. `TMUX` und `TMUX_PANE` fehlen in der Umgebung jedes Testprozesses.
`tests/test_incident.py` spielt den Vorfall nach (Aufrufer mit fremdem `TMUX_PANE`; dort darf nichts ankommen).

**Nicht ausgeführt, nur beschrieben: Integrationstest mit echtem Claude Code.** Nötig: leerer Arbeitsordner mit einer `.mcp.json`
aus `examples/mcp.json`, `hc-channeld run`, dort `hc-run --socket hc-test test-claude -- claude
--dangerously-load-development-channels server:harness-control` (eigener tmux-Server `hc-test`, keine andere Sitzung wird berührt). Prüfen: (1) `POST /v1/send {"type":"message","text":"antworte mit dem reply-Werkzeug: hallo"}`
erzeugt ein `message`-Ereignis mit `role:"assistant"`; (2) eine Rechte-Abfrage auslösen („führe `ls` aus“), `choice`-Karte
prüfen und mit `choose` schließen; (3) `/model` und den Limit-Bildschirm mit `tmux capture-pane -p -J` aufnehmen und als
Fixture in `tests/fixtures/screens` ablegen, um die nachgebildeten Claude-Bildschirme zu ersetzen.
