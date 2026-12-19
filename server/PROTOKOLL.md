# Protokoll v1: App <-> Kanal-Dienst (`hc-channeld`)

Für den App-Agenten. Alles hier ist gegen den laufenden Dienst ausgeführt worden (Beispiele sind echte
Ausgaben, gekürzt nur bei `ts`). Protokollversion **1**.

## 1. Überblick

```
App --SSH-Tunnel--> 127.0.0.1:7437  hc-channeld  <--Unix-Socket-- hc-mcp (von Claude Code gestartet)
                                      |    |                      hc-hook (Claude/Codex/Gemini/aider)
                                      |    +-- tmux -L hc ... capture-pane / send-keys (Terminal-Menüs, Rückfall-Text),
                                      |        nur an angemeldete Sitzungen hc-<name> (Abschnitt 1a)
                                      +------- ntfy / UnifiedPush (nur Antwort, fertig, Auswahl wartet)
```

* Der Dienst lauscht **nur** auf einer Loopback-Adresse (Standard `127.0.0.1`, Port 7437; jede andere Adresse wird abgelehnt: erlaubt sind `127.0.0.1`, `localhost`, `::1`) und auf einem
  Unix-Socket (`$XDG_RUNTIME_DIR/harness-control/channel.sock`, 0600). Es gibt keinen offenen Port nach außen.
* Die App benutzt nur den **TCP-Port über den SSH-Tunnel**. Der Unix-Socket ist für `hc-mcp` und die Hooks.
* Zwei Richtungen mit je einer Art Verbindung: **ein Ereignisstrom** (SSE, langlebig) vom Dienst zur App und
  **kurze POSTs** von der App zum Dienst. Alles JSON, UTF-8, jedes Objekt trägt `"v": 1`.

### 1a. Ziele: Anmeldung statt Ableitung (Sicherheitskorrektur)

Der Dienst richtet tmux-Befehle **nur** an ausdrücklich angemeldete Sitzungen. Nichts davon wird aus der Umgebung des
Aufrufers abgeleitet (`TMUX`, `TMUX_PANE`, Arbeitsordner, `HOME`, `PWD` zählen nicht).

* **Start:** `hc-run <name> -- <befehl…>` legt die Sitzung `hc-<name>` auf dem **eigenen tmux-Server** an (`tmux -L hc`, Name
  per `--socket`, muss `hc` oder `hc-…` heißen), setzt in deren Umgebung `HC_SESSION=<name>`, `HC_SECRET=<geheim>`,
  `HC_TOOL=<werkzeug>` und meldet sie an.
* **Anmeldung:** `POST /v1/enroll` (nur Unix-Socket, TCP: 403) mit `{"type":"enroll","session":"<name>","tool":"claude","sock":"hc","secret":"<geheim>"}`.
  Der Dienst fragt tmux (`show-environment -t =hc-<name> HC_SECRET`) und meldet an, **nur wenn dieselbe Zeichenfolge dort steht**.
  Fehler: `bad_field` (Name, Socket, Geheimnis ungültig; `default` ist als Socket verboten), `not_a_harness_session`, `tmux_error`.
  Eine neue Anmeldung unter demselben Namen ersetzt das alte Geheimnis.
* **Wiederanmeldung:** Beim Start des Dienstes werden alle `hc-*`-Sitzungen des Servers `tmux_socket` (Standard `hc`) mit
  gesetztem `HC_SECRET` automatisch wieder angemeldet.
* **Hooks und `hc-mcp`** senden das Geheimnis als Feld `"reg"` (Pflicht) in `/v1/hook` und `/v1/agent/out` und als Abfrage
  `reg=` bei `/v1/agent/stream`. Der Dienst bestimmt die Sitzung **aus dem Geheimnis**; ein Name, der nicht dazu passt, wird
  mit `not_registered` abgelehnt. Fehlt `HC_SECRET`, senden Hook und Shim nichts.
* **tmux-Aufrufe:** nur `-L hc*`, nur Befehle `capture-pane send-keys load-buffer paste-buffer has-session show-environment list-sessions`,
  nur Ziele `=hc-<name>:`, genau **ein** `-t` je Aufruf (außer `load-buffer`, `list-sessions`).
  Dieselbe Sitzung unter demselben Namen auf einem anderen tmux-Server ersetzt ein lebendes Ziel nicht (`already_enrolled`).
  Der Ordner des Unix-Sockets muss ein echter Ordner sein, dem Benutzer gehören und 0700 haben (sonst bricht der Dienst ab,
  und Client/Hooks sprechen nicht mit einem Socket dort); gilt besonders für den Rückfall `/tmp/hc-<uid>`. `TMUX` und `TMUX_PANE` werden aus der Umgebung von tmux entfernt. Alles andere:
  `tmux_error` (Ablehnung vor dem Start von tmux).

### Tunnel (App erzeugt ihn mit der vorhandenen SSH-Bibliothek)

```
ssh -N -L 127.0.0.1:<lokalerPort>:127.0.0.1:7437 benutzer@server        # lokale Weiterleitung auf den TCP-Port
```
Der Host-Header lautet dann `127.0.0.1:<lokalerPort>` oder `localhost:<lokalerPort>`; beides ist erlaubt (jeder Port).
Jeder andere Host-Header und jeder Request mit `Origin`-Header wird mit 403 abgelehnt (Schutz gegen Webseiten im
Handy-Browser und DNS-Rebinding).

### Anmeldung

`Authorization: Bearer <Token>` bei **jedem** Request. Token: `hc-channeld token` auf dem Server (Datei
`~/.config/harness-control/token`, 0600). Die App speichert es wie ein Server-Passwort (Keystore). Falsch/fehlt: 401.
Das Token hat mindestens 32 Zeichen. Eine leere oder zu kurze Token-Datei ist ein Fehler: der Dienst startet nicht (und
ein Server ohne gültiges Token antwortet auf alles mit 503 `no_token`), nie „ohne Anmeldung“.
Das Token ist nur für den Besitzer lesbar: hat die Datei andere Rechte, setzt der Dienst 0600 und meldet es. Der Host-Header
`[::1]` (mit oder ohne Port) ist wie `localhost` erlaubt.
Ausnahme: `POST /v1/hook/claude` (Claude-HTTP-Hook, Abschnitt 7a) braucht kein App-Token, sondern das Sitzungsgeheimnis im Kopf `X-HC-Secret`.
Die App-Pfade (`/v1/hello`, `/v1/events`, `/v1/screen`, `/v1/send`) verlangen das Token auch auf dem Unix-Socket.
Auf dem Unix-Socket ohne Token laufen nur `/v1/enroll`, `/v1/hook`, `/v1/agent/out`, `/v1/agent/stream`; über TCP sind
diese vier gesperrt (403 `unix_socket_only`, auch der Agent-Stream).
Jede Verbindung hat 15 s Zeitlimit je Lese-/Schreibvorgang. `Content-Length` muss eine Zahl (0 bis 1 000 000) sein, sonst
400 `bad_field`; JSON tiefer als 32 Ebenen ist 400 `bad_json`.

## 2. Endpunkte (TCP, für die App)

| Methode, Pfad | Zweck |
|---|---|
| `GET /v1/hello` | `{"ok": true, "protocol": 1, "server": "0.1.0", "caps": ["cid"]}`. Verbindungs- und Versionsprobe. `caps` (seit 0.9.5, nur zusätzlich, fehlt bei alten Diensten): Fähigkeiten über Protokoll 1 hinaus. `"cid"` = der Dienst erkennt Wiederholungen (Abschnitt 4a). Die App verlässt sich auf das Wiederholungs-Gedächtnis nur, wenn `cid` dort steht. Mit gesetztem `update_dir` und einer brauchbaren Datei zusätzlich `"update": {"version", "size", "sha256"}` (7k) |
| `GET /v1/update/apk[?version=x.y.z]` | die App-Datei aus `update_dir` (7k), mit Token |
| `GET /v1/events[?since=<seq>]` | Ereignisstrom (SSE). Header `Last-Event-ID: <seq>` gilt wie `since` |
| `POST /v1/send` | Befehle der App (Abschnitt 4). Antwort 200 `{"ok": true, ...}` oder 400 `{"ok": false, "error": "<code>", "detail": "..."}` |
| `GET /v1/screen?session=<name>&lines=60` | aktueller Terminal-Ausschnitt (nur Lesen). Für unerkannte Menüs |

Über TCP sind **nur** diese Pfade erlaubt (`/v1/agent/*`, `/v1/hook`, `/v1/enroll` geben 403 `unix_socket_only`).

## 3. Ereignisstrom (`GET /v1/events`)

SSE: Zeilen `id: <seq>` und `data: <json>`, Leerzeile als Trenner, alle 15 s `: keepalive`. Immer zuerst ein
`snapshot`, danach (wenn `since` gegeben) alle gepufferten Ereignisse mit `seq > since` (Puffer: letzte 500).
Nach Verbindungsabbruch: neu verbinden mit `Last-Event-ID` = letzte gesehene `seq`; Karten **nach `card` entduplizieren**
(der Snapshot enthält alle offenen Karten, das Replay kann sie nochmal liefern).

Gemeinsame Felder: `v`, `seq` (Zähler, steigt), `ts` (Unix-Sekunden), `type`.

Echte Ausgabe (Sitzung `work`, Claude-Rechteabfrage in tmux, App tippt Option 1, danach Nachricht):

```json
{"v": 1, "seq": 0, "type": "snapshot", "server": "0.1.0", "sessions": [], "cards": []}
{"v": 1, "seq": 1, "ts": 1797153600.765, "type": "session", "session": "work", "tool": "claude", "tmux": "%195", "cwd": null, "state": "idle", "channel": false}
{"v": 1, "seq": 2, "ts": 1797153601.136, "type": "choice", "card": "002b0871bc", "session": "work", "source": "terminal", "kind": "permission", "title": "Do you want to proceed?", "context": ["Bash command", "rm -rf /tmp/build-cache", "Remove the build cache directory"], "options": [{"id": "1", "label": "Yes", "role": "allow", "checked": false}, {"id": "2", "label": "Yes, and don't ask again for rm commands in /home/dev/app", "role": "allow", "checked": false}, {"id": "3", "label": "No, and tell Claude what to do differently (esc)", "role": "deny", "checked": false}], "multi": false, "allow_custom": true, "custom_option": "3"}
{"v": 1, "seq": 3, "ts": 1797153601.136, "type": "state", "session": "work", "state": "waiting"}
{"v": 1, "seq": 4, "ts": 1797153602.228, "type": "choice_resolved", "card": "002b0871bc", "session": "work", "by": "app", "selected": ["1"], "custom": null}
{"v": 1, "seq": 5, "ts": 1797153602.445, "type": "message", "session": "work", "id": "934b7112", "role": "user", "text": "hallo"}
{"v": 1, "seq": 6, "ts": 1797153602.445, "type": "state", "session": "work", "state": "working"}
```
(Seit dieser Aufnahme setzt auch eine beantwortete Karte den Zustand sofort auf `working`.)
(Ebenso zeigte `tmux` in dieser Aufnahme noch die Pane-Kennung `%195`; seit der Sicherheitskorrektur (Abschnitt 1a) steht dort `"hc-<name>"`, siehe 1a.)

| `type` | Felder | Bedeutung |
|---|---|---|
| `snapshot` | `sessions[]`, `cards[]` (offene `choice`-Ereignisse), `server`, `seq` | Zustand beim Verbinden |
| `session` | `session`, `tool`, `tmux`, `cwd`, `state`, `channel`, `approvals` | Sitzung neu/geändert. `approvals`: `"relay"` = Claude Code hat über den **offenen Shim-Stream dieser Sitzung** **tatsächlich** eine Relay-Anfrage (`permission_request`) geschickt (ohne offenen Stream lehnt der Dienst die Anfrage mit `no_stream` ab: das Geheimnis allein beweist kein Relay), also geht Erlauben/Ablehnen vom Handy; `"terminal"` = bisher kein Relay-Austausch (altes Claude Code, `--channels` fehlt, `HC_PERMISSION_RELAY=0`, kein Channel, neue Verbindung): die App zeigt **„Freigaben nur im Terminal“**. Nicht die Version entscheidet. Bricht die Shim-Verbindung ab, steht es binnen etwa einer halben Sekunde wieder auf `"terminal"`. `channel:true` = Claude-Channel verbunden; `tmux` = `"hc-<name>"` (angemeldete tmux-Sitzung), `null` = kein Terminal bekannt |
| `state` | `session`, `state` = `working` \| `waiting` \| `done` \| `idle` \| `ended`, `subagents` (Ganzzahl, Paket B: Zahl der laufenden Subagenten, auch in `session` und `snapshot.sessions`; siehe 7e) | Status **arbeitet / wartet / fertig** (`idle` = Ruhe, nichts gelaufen). **`ended` = Sitzung beendet** (SessionEnd-Hook, tmux-Sitzung verschwunden, oder seit 0.9.5: die Channel-Verbindung der Sitzung ist weg, siehe 4b): die App zeigt rot „Sitzung beendet“; Texte dorthin gehen nicht (`session_ended`); eine neue Anmeldung unter demselben Namen oder ein neues `UserPromptSubmit` setzt den Zustand zurück |
| `file_refused` | `session`, `code` = `file_refused` \| `workdir_refused` \| `quota`, `reason` | Claude wollte eine Datei senden und der Dienst hat abgelehnt: **nur Codes, nie ein Pfad oder Inhalt**; die App zeigt ihre eigene Meldung. `reason`: `secret_name`, `secret_content`, `outside_workdir`, `service_state`, `not_found`, `not_absolute`, `not_regular`, `hardlink`, `empty`, `too_large`, `changed`, `grew`, `scan_timeout`, `unreadable`, `workdir_secret_folder`, `workdir_service_folder`, `quota` |
| `message` | `session`, `id`, `role` = `assistant` \| `user`, `text` | `assistant`: Antwort der KI (Tool `reply`). `text` darf diese Formate enthalten, die die App darstellt: `**fett**`, `*kursiv*`, `~~durchgestrichen~~`, `++unterstrichen++`, `` `Code` ``, Listen, Tabellen, Überschriften, `> Zitate`, Links und Farbe nur aus der Palette `{rot}` `{gruen}` `{gelb}` `{blau}` `{gold}` (`{rot}Text{/rot}`; anderer Name bleibt Text). `user`: Echo der eigenen Nachricht (auch von einem zweiten Gerät) |
| `choice` | siehe 3.1 | Auswahlkarte |
| `choice_resolved` | `card`, `session`, `by` = `app` \| `terminal` \| `timeout`, `selected[]`, `custom` | Karte erledigt. `terminal`: am Rechner beantwortet oder Menü verschwunden. `timeout`: Channel-Verbindung weg |
| `session_removed` | `session` | Der Dienst hat die Sitzung vergessen (Befehl `forget` von irgendeinem Gerät, oder die Frist `forget_after`): die App entfernt die Zeile aus der Sitzungsliste. Den Chat-Verlauf auf dem Handy berührt das nicht |
| `done` | `session`, `summary` | „fertig“ (Hook `Stop`/Codex/Gemini/aider oder Tool `done`); doppelte innerhalb 5 s werden verworfen |

### 3.1 Auswahlkarte (`choice`)

* `card`: Kennung. `source`: `permission` (Claude-Permission-Relay, Hauptweg für Erlauben/Ablehnen, siehe 7a), `hook`
  (Claude-HTTP-Hook: `AskUserQuestion`, `ExitPlanMode`, siehe 7a), `channel` (KI hat `ask` gerufen), `terminal` (**„aus Terminal erkannt“**:
  Ersatzweg per Bildschirm-Erkennung, nur für Menüs, die kein Werkzeug sind: 5-Stunden-Limit, `/model`, Login. Die App darf das so kennzeichnen).
* `kind`: `permission` · `limit` · `model` · `plan` · `login` · `choice` · `ask` · `first_start` (Erststart-Dialog des Werkzeugs, nur Anzeige, 7f) · `secret` (Zugangsdaten-Anfrage der KI, 7g) (Profil je Werkzeug, Daten, siehe 6).
* `source:"secret"` (Paket B): Anfrage `request_secret` der KI (7g). Das Ereignis trägt zusätzlich `secret` = `{request, name, target}` (`target` = echter absoluter Pfad der `.env`-Datei). `actionable:true`, Optionen `allow`/`deny`.
* `title`, `context[]` (Zeilen über der Frage, z. B. der Befehl; **nur in der Karte, nie in der Benachrichtigung**).
* `options[]`: `{id, label, role: "allow"|"deny"|"", checked}`. `id` ist das, was die App zurückschickt.
* `multi`: Mehrfachauswahl (Häkchen statt Knöpfe + „Senden“), dann `selected` mit mehreren ids.
* `actionable`: `true` bei `permission`, `hook`, `channel`; **`false` bei `source:"terminal"`**. Eine Karte mit `actionable:false` ist
  nur Anzeige: „Claude wartet im Terminal auf deine Wahl“, mit Text und Optionen. Ein `choose` darauf ist **409 `terminal_only`**; die App öffnet
  stattdessen die Terminal-Ansicht an dieser Stelle (dort der Befehl `key`, Abschnitt 4). Der Dienst sendet nie Tasten aufgrund des Bildschirms.
  Die Karte endet mit `choice_resolved` `by:"terminal"`, sobald das Menü vom Bildschirm verschwindet.
* `allow_custom`: „Eigene Antwort“ ist erlaubt (Channel-, Hook-Fragen). Bei `source:"terminal"` immer `false`.
  Nach `choice_resolved` bleibt die Karte in der App sichtbar mit markierter Antwort (Wunsch Auswahl-Karte).

## 4. Befehle (`POST /v1/send`, Body mit `"v":1`)

| `type` | Felder | Wirkung / Antwort |
|---|---|---|
| `ping` | – | `{"ok": true, "seq": N}` |
| `attach` | – | **Entfernt** (Sicherheitskorrektur, Abschnitt 1a): ein Ziel lässt sich nicht mehr per Befehl benennen. Antwort `unknown_type`. Sitzungen entstehen nur durch `hc-run` (Abschnitt 1a) |
| `message` | `text` (≤ 20000), optional `session`, `id`, `dev` (Wiederholung erkennen: Abschnitt 4a) | Mit Channel: als `<channel kind="message">` in die Claude-Sitzung. Ohne Channel: unverändert in tmux einfügen (Umlaute, Zeilenumbrüche, lange Zeilen) + Enter, **aber nur wenn das Terminal bereit ist, fail-closed**. Bei `tool=claude` entscheidet zuerst der **Hook-Zustand** (siehe 7b): nur „bereit“ lässt Text durch, unbekannt ist `no_hook_state`, „arbeitet“/„Freigabe offen“ ist `busy`. Erst danach kommt der Bildschirm-Check als **zweite Sperre**: die letzte Zeile ist die `idle`-Zeile des Profils, die Eingabezeile in der Box ist leer, und auf dem sichtbaren Bildschirm steht keine erkennbare Freigabe-, Menü- oder Auswahl-Struktur. Sonst `busy`, nichts wird gesendet. Bei anderen Werkzeugen gilt nur der Bildschirm-Check. **`channel` im Session-Event ist nur wahr, wenn der Shim verbunden ist UND Claude den Channel-Schalter hat** (der Shim liest die Kommandozeile seines Elternprozesses und meldet beim `register` das optionale Feld `channels: true|false`; Umgebung `HC_CHANNELS=0|1` überstimmt; ohne Angabe gilt „mit Channel“). Ohne Schalter geht der Text den tmux-Weg, ohne tmux-Weg gibt es `no_route` (nie still verloren). **Zug ohne `reply`:** kam der Text über den Channel und der Zug endet (Stop-Hook mit Text), ohne dass Claude `reply`/`ask`/`request_secret` aufrief (z. B. nach `--continue`), wird der Stop-Text als `message` (role `assistant`) veröffentlicht, einmal. Antwort `{"ok":true,"id":"...","route":"channel"\|"tmux"}`. `session` darf fehlen, wenn genau eine Sitzung existiert (sonst `session_required`) |
| `choose` | `card`, `selected[]` und/oder `custom` | Auswahl beantworten. Terminal-Karte: Dienst prüft, dass dasselbe Menü noch steht, sendet Pfeil/Zahl/Enter und **prüft, dass es weg ist**. Fehler siehe unten, die Karte bleibt dann offen |
| `secret_result` | `card`, `status` = `ok` \| `failed` \| `missing` \| `cancelled` | Paket B, 7g: die App meldet, was aus einer **freigegebenen** `request_secret`-Karte wurde (sie hat den Wert selbst über ihren SSH-Kanal in die Datei geschrieben). Ein Feld `value` wird verworfen, der Wert kommt nie in den Dienst. Nur einmal je Karte und nur nach `choose` mit `allow`, sonst 409 `not_approved`. Die KI bekommt das Ergebnis als Kanal-Nachricht `kind="secret_result"` |
| `stop` | `session` | sendet die Abbruchtaste des Profils (Claude: Esc, aider: Strg+C) per tmux. Ohne tmux: `no_tmux`. **Esc gibt es nur so und bei `key` mit `terminal_view:true`**; `stop` braucht kein `terminal_view`, weil es nur diese Abbruchtaste sendet (fail-safe, keine Antwort auf einen Dialog) |
| `forget` | `session` | Vergessen (Paket K): entfernt eine **beendete** Sitzung aus den Tabellen des Dienstes (Sitzungsliste, offene Karten, Zähler, Eingabezustand, Anmeldung `reg`; **nicht** die Datei `usage/<sitzung>.json`, die gehört dem Nutzer) und sendet das Ereignis `session_removed` (`session`). Erlaubt nur, wenn der Zustand `ended` ist **oder** die tmux-Sitzung `hc-<name>` nicht mehr existiert; sonst 409 `still_running`, die Sitzung wird weder beendet noch berührt (ein Aussetzer von tmux zählt als „läuft“). Unbekannter Name: `unknown_session`. Antwort `{"ok":true}`. Dasselbe tut der Dienst von selbst: eine `ended`-Sitzung ohne tmux-Sitzung verschwindet `forget_after` Sekunden nach dem Ende (`channel.json`, Standard 86400 = 24 h). Ein später neu gestartetes `hc-run` unter demselben Namen legt sie neu an |
| `key` | `session`, `keys[]` (≤ 10) | Tasten für die **Terminal-Ansicht** der App (der Nutzer tippt selbst ins Terminal, auch um ein Menü zu beantworten, das nur als Anzeige-Karte kommt): nur `Up Down Left Right Enter Escape Tab BTab Space BSpace C-c 0-9 y n`. Pflichtfeld **`"terminal_view": true`**; ohne es (Chat) wird nichts gesendet: 400 `terminal_view_required`. Der Chat ruft `key` nie auf. Dazu `GET /v1/screen` als Terminal-Ausschnitt anzeigen |

Fehlercodes (`error`, HTTP 400): `bad_json`, `bad_message`, `unsupported_version`, `unknown_type`, `missing_field`,
`bad_field`, `too_large`, `session_required`, `unknown_session`, `no_route`, `no_tmux`, `tmux_error`, `unknown_card`,
`already_resolved` (Karte schon beantwortet, z. B. Doppeltipp), `cid_conflict` (HTTP 409: dieselbe Kennung mit anderem Inhalt, 4a), `in_progress` (HTTP 409: der erste Versuch mit dieser Kennung läuft noch, 4a), `session_ended` (Text an eine beendete Sitzung), `file_refused` (Datei darf nicht gesendet werden, siehe 7c), `workdir_refused` (der Arbeitsordner der Sitzung liegt in einem Geheimordner oder im Speicher des Dienstes: kein Ordnerzugriff, 7c), `no_channel`, `too_large`, `quota`, `file_not_found`, `files_unsafe` (Dateien, 7c), `no_hook_state` (Claude: noch kein Hook-Ereignis der Sitzung gesehen, also kein Text ins Terminal; Hinweis und `notice`-Ereignis siehe 7b), `no_stream` (Relay-Anfrage ohne offenen Shim-Stream), `tool_mismatch` (Hook meldet ein anderes Werkzeug als bei der Anmeldung), `terminal_only` (HTTP 409: `choose` auf eine Anzeige-Karte), `not_approved` (409: `secret_result` ohne vorherige Freigabe), `too_many` (429: mehr als 5 offene `request_secret`-Anfragen einer Sitzung), `secret_target` (Ziel von `request_secret` ist keine erlaubte `.env`-Datei im Arbeitsordner; `reason`: `no_workdir`, `outside`, `not_env_file`, `not_a_file`), `terminal_view_required`, `timeout` (der Hook hat schon ohne Entscheid geantwortet bzw. die Anfrage-ID kam doppelt: die Karte ist zu), `duplicate_request` (Relay-Anfrage mit bereits gesehener `request_id`), `busy` (Antwort läuft gerade), `bad_choice`,
`still_running` (409: `forget` auf eine laufende Sitzung),
`no_custom`, `agent_gone`, `not_registered` (falsches/fehlendes Geheimnis bei Hook/Agent), `not_a_harness_session`, `select_failed` mit `detail` = `menu_changed` (Menü hat sich inzwischen geändert,
**es wurde nichts gesendet**) \| `menu_still_visible` (Tasten gesendet, Menü steht noch) \| `bad_choice` \|
`tmux_error: ...`. 401/403 siehe Abschnitt 1.

## 4a. Wiederholungen erkennen (seit 0.9.5, `caps: ["cid"]`)

Kam auf einen Versand keine Antwort (Zeitüberschreitung, abgerissene Leitung, Neustart des Dienstes), schickt die App ihn mit **derselben Kennung** noch einmal. Der Dienst gibt dann die **erste Antwort** zurück, ohne etwas ein zweites Mal zuzustellen. Alles nur zusätzlich: wer keine Kennung schickt (App 0.9.4 und früher, `id` fehlt), verhält sich wie bisher; ein alter Dienst überliest `cid`/`dev` (unbekannte Felder und Abfrageparameter werden ignoriert) und liefert wie bisher doppelt.

* **Kennung:** bei `message` das vorhandene Feld `id`, beim Hochladen der Abfrageparameter `cid` (beide `[A-Za-z0-9_-]{1,64}`). Dazu optional `dev` (gleiches Format): eine feste, zufällige Kennung der App-Installation. Schlüssel des Gedächtnisses: **(Sitzung, `dev`, Art, Kennung)**: derselbe `id` in einem anderen Chat oder von einem anderen Gerät ist eine neue Nachricht. Ungültige `cid`/`dev` beim Upload: 400 `bad_field`.
* **Antwort der Wiederholung:** die erste Antwort unverändert, dazu `"duplicate": true` (bei `message` bleibt `route` die der ersten Zustellung). Nichts wird gespeichert, angekündigt, zugestellt oder als Ereignis veröffentlicht, der Zustand ändert sich nicht. Der Körper einer wiederholten Datei wird gelesen und verworfen (die Verbindung bleibt benutzbar).
* **Inhalt gehört zur Kennung:** gemerkt wird ein SHA-256 des Inhalts (Text; bei Dateien Inhalt, Name und Text), nie der Text selbst. Dieselbe Kennung mit **anderem** Inhalt ist **409 `cid_conflict`**, nie eine stille Verwerfung; die Antwort sagt nichts über den ersten Versuch (keine Kennungen, Namen, Texte). Wer eine Kennung eines anderen Chats oder Geräts errät, trifft einen anderen Schlüssel; wer sie im selben Chat errät, bekommt ohne den passenden Inhalt keine Auskunft.
* **Nur Beantwortetes zählt.** Ein Versuch, der scheitert (`busy`, `no_channel`, `session_ended`, Körper zu kurz, Quota …), hinterlässt nichts: die Wiederholung ist ein neuer Versuch. Läuft der erste noch (große Datei), antwortet ein zweiter mit **409 `in_progress`**: später noch einmal fragen, nicht neu senden. Eine Wiederholung nach `/exit` oder nach Verlust des Channels bekommt die alte Antwort (es kam ja an).
* **Grenzen:** eine Stunde ab der Antwort (eine Wiederholung verlängert nicht), höchstens 100 je (Sitzung, `dev`), höchstens 500 insgesamt; ist ein Platz nötig, geht der älteste Eintrag des vollsten (Sitzung, `dev`), damit ein Gerät, das viel sendet, das Gedächtnis eines ruhigen nicht leert. Begründung der Zahlen in `hcchannel/repeat.py`.
* **Neustart des Dienstes:** das Gedächtnis überlebt ihn. Es liegt in `<files.dir>/outbox/recent.json` (0600, im Speicher des Dienstes, den Claude nie senden darf), wird nach jeder beantworteten Zustellung ganz neu geschrieben (Datei-Ersatz, nie halb) und beim Start gelesen; **erst wenn der Strom der Sitzung die Nachricht an den Shim geschrieben hat** (Warteschlange leer), sonst könnte die Datei nach einem Stopp dazwischen eine Nachricht als zugestellt führen, die nie ankam; im Speicher gilt die Wiederholung sofort. Beim Start werden Abgelaufenes, Ungültiges und liegengebliebene `.recent-*.tmp` verworfen (auch aus der Datei). Fehlt die Datei, ist sie beschädigt (auch verschachtelt, Zeiten wie `NaN`, unendlich oder riesig verwerfen nur ihre Zeile), zu groß, gehört anderen oder ist für andere lesbar, startet das Gedächtnis leer (Journal `recent_ignored`, `why=not_ours|damaged|load_failed`); der Dienst startet immer; lässt sie sich nicht schreiben, läuft es im Speicher weiter (Journal `recent_not_saved`), der Versand schlägt deshalb nie fehl. Ein Versuch, der beim Neustart gerade lief, ist nicht vermerkt: seine Wiederholung ist ein neuer Versuch.

## 4b. Sitzung beendet, ohne dass SessionEnd kam (seit 0.9.5)

Claude Code kann ohne SessionEnd-Hook enden (abgeschossen, abgestürzt, `/exit` ohne Hook), während seine tmux-Sitzung weiterlebt: Pane mit `remain-on-exit`, oder Claude läuft in einer Shell oder einem Startskript im Pane (dann lebt der Pane-Prozess nach dem Ende weiter). Der Dienst setzt den Zustand dann auf `ended` (`state`-Ereignis, Journal `process_gone_ended`), **nur wenn ein sicheres Zeichen vorliegt, kein Shim-Strom offen ist und eine Frist ohne Lebenszeichen vorbei ist**. Es gibt zwei sichere Zeichen:
* **Der Prozess von Claude Code ist benannt** (nur Shim und Hooks mit `tool:"claude"`): Shim (`hc-mcp`) und Hook (`hc-hook`) sind Kindprozesse von Claude Code. Sie gehen von ihrem Elternprozess nach oben, bis ein Prozess als Claude Code erkannt ist (Programmname `claude` oder Installationsordner `…/claude/versions/…`; eine Zwischenshell oder ein Startskript zählt nicht; höchstens 10 Schritte; gehört er nicht demselben Benutzer, ist er ein Zombie oder ist etwas unklar: **nichts melden**) und schicken `cpid` (Prozesskennung) und `cstart` (Startzeit, Feld 22 aus `/proc/<pid>/stat`) im `register` des Shims und in jedem Hook. Beides sind zusätzliche, optionale Felder; fehlen sie oder sind sie keine ganzen Zahlen im Bereich (`1 < cpid <= 4194304`, `0 < cstart < 2^62`), gilt die Nachricht ohne sie. Der Dienst **vertraut ihnen nicht**: er liest nur `/proc` und merkt sich die Prozesse je Sitzung (eine kleine Menge, höchstens `Hub.MAX_CLAIMS` = 16, der älteste fällt zuerst heraus), wenn der Prozess jetzt existiert, demselben Benutzer gehört, kein Zombie ist, genau diese Startzeit hat und selbst als Claude Code erkannt wird (eine später wiederverwendete Kennung hat eine andere Startzeit; die Nachricht eines längst toten alten Prozesses ersetzt nie den lebenden neuen; ein zweites Claude mit denselben Hooks, etwa `claude -p` aus dem Bash-Werkzeug, kommt dazu und ersetzt nichts). Tote Prozesse verlassen die Menge, sobald eine Nachricht der Sitzung kommt, auch eine ohne Namen. Es wird nie ein Signal gesendet. Lebt **ein** benannter Prozess, wird **nie** beendet (auch wenn tmux den Pane für tot hält; endet das Haupt-Claude und ein Zweitprozess lebt, bleibt der Zustand, bis der letzte weg ist). Sind **alle** weg (nicht mehr da, Zombie, Kennung gehört einem anderen Prozess), gilt die Frist von **3 s** (`Hub.PROOF_GONE_SECONDS`, eigene Wahl: deckt einen Scan und einen Hook im Flug; gemessen mit echten Prozessen: `/exit` in lebender Shell bis `ended` 3,45 s, `kill -9` 3,55 s, Scan alle 0,1 s im Test, der Dienst scannt alle 0,7 s).
* **Nichts benannt** (alter Shim, anderes Werkzeug, Claude nicht sicher erkannt, Dienst neu gestartet und der Shim noch nicht wieder angemeldet): wie vorher. tmux meldet `#{pane_dead}` 1 oder die Prozesskennung `#{pane_pid}` gibt es nicht mehr (`hc-run` startet das Werkzeug mit `exec`); Frist **30 s**. Alles Unklare (tmux-Fehler, unerwartete Antwort, Prozess lebt) beendet nie.
Die Frist zählt ab dem **späteren** von Anmeldung (also auch nach einem Neustart des Dienstes), Öffnen/Schließen des Shim-Stroms und letztem Hook; ein offener Shim-Strom verhindert das Beenden immer. Der Zustand ist gleichgültig (`working`, `waiting`, `done`, auch `idle` nach einem Neustart). Die Prozesskennung gilt je Anmeldung: `hc-run` (neue Anmeldung) verwirft sie, `shim` und Hooks nennen sie neu (nach einem Neustart des Dienstes meldet der Shim sie beim Wiederverbinden, spätestens nach 15 s).
Ein neu gestartetes Claude im selben Pane (benennt sich selbst neu), ein abgestürzter MCP-Server bei lebendem Claude und eine Sitzung, die nie einen Shim hatte, haben einen lebenden Prozess und werden nicht beendet. Ein Hook `working`/`start` danach setzt den Zustand zurück wie in 4. Ein `SessionEnd` von einem benannten Prozess entfernt nur dessen Eintrag, solange ein anderer benannter Prozess der Sitzung lebt (zweites Claude mit denselben Hooks); ohne Name oder ohne weiteren lebenden Prozess beendet er sofort wie immer. **Nicht erkannt** (bewusst): Claude endet, **während der Dienst aus ist**, in einem Pane mit lebender Shell (nach dem Neustart ist nichts benannt, der Pane lebt); ebenso ein Claude, dessen Prozess nicht sicher als Claude erkannt wird (z. B. ein Zwischenstück ohne den Namen `claude` als einziger Elternprozess), und andere Werkzeuge (Codex u. a.) in einer lebenden Shell.

## 5. Benachrichtigung (ntfy / UnifiedPush)

Einstellung in `~/.config/harness-control/channel.json` → `notify` (Beispiel `examples/channel.json`):
`url` (selbst betriebener ntfy-Server/Topic oder UnifiedPush-Endpunkt, **frei einstellbar**; nur `https://`, `http://` nur
für `localhost`/`127.0.0.1`/`::1`; Weiterleitungen werden nicht verfolgt, damit das Token nirgends hin mitgeschickt wird), `mode` (`ntfy` |
`unifiedpush`), `token` (optional, Bearer), `include_text` (Standard `false`), `lang` (`en`|`de`).
Ohne `url` wird nichts gesendet.

Es lösen **genau drei** Ereignisse aus: `message` mit `role:"assistant"`, `done`, `choice`. Terminal-Ausgaben,
`state`, `session`, Echo eigener Nachrichten, `choice_resolved`, Bildschirmausschnitte: nie.
* `ntfy`: POST an `url`, Body = Titel (`Reply`/`Antwort`, `Done`/`Fertig`, `Choice waiting`/`Auswahl wartet`),
  Header `Title`, `Tags`, `Priority`; der Antworttext nur mit `include_text:true`. Der Text einer Auswahlkarte wird **nie** gesendet.
* `unifiedpush`: Body `{"v":1,"kind":"message"|"done"|"choice","session":"...","card":"..."}`, kein Freitext.
  Die App baut daraus lokal die Benachrichtigung („Auswahl wartet“) und holt Einzelheiten über den Tunnel.

## 6. Menü-Profile (für Erweiterung, nicht für die App)

Daten, keine Programmierung: `hcchannel/profiles/<werkzeug>.json`, überschreibbar durch
`~/.config/harness-control/profiles/<werkzeug>.json`. Felder: `pointer` (Zeiger-Zeichen), `kinds[]` (Regex je Art),
`roles` (Regex für allow/deny), `custom_option`, `abort_keys`, `submit_key`, `max_trailing_lines`, `volatile`
(Zeilen, die nicht in den Fingerabdruck gehen, z. B. Zeitzähler), `yesno` (Regex für `(Y)es/(N)o`-Zeilen, aider).
Erkennung: nummerierte, lückenlose Folge `1..n` mit **genau einem** Zeiger, am unteren Bildschirmrand (höchstens
`max_trailing_lines` Zeilen danach), nicht in einem Ein-Zeilen-Eingabekasten. Zusätzlich darf darunter **keine** Eingabebox (Rahmen/Zeile/Rahmen) und keine Eingabezeile mit Inhalt (`>`, `›`, `▌`, `❯` + Text) stehen:
dann ist es Modell-Ausgabe über der Eingabe. Ja/Nein-Zeilen (`yesno`) müssen die **letzte** Zeile sein, auf `:` oder `?` enden und nur
Buchstaben aus `yesno_keys` des Profils enthalten. `"cards": false` im Profil schaltet die Karten ganz ab (siehe 7a).
**Antworten:** Tasten gehen einzeln. Nach jeder Taste muss dasselbe Menü noch sichtbar sein und sich wie erwartet bewegt
haben (Zeiger, Häkchen, Momentaufnahme byte-gleich; bei Ja/Nein: Frage noch die letzte Zeile); sonst Abbruch **vor** Enter (`select_failed`/`menu_changed`).
Text (`message`, eigene Antwort) wird ohne C0-Steuerzeichen (außer `\n`, `\t`), DEL, ESC und C1 eingefügt, damit
`ESC [201~` die Klammer-Einfügung nicht beenden kann. Testbildschirme:
`tests/fixtures/screens/*.txt`, Erwartungen `tests/fixtures/cases.json`.

**Ehrlich zur Datenlage:** Die Claude-Bildschirme sind aus Gedächtnis und Doku nachgebildet, **nicht aufgenommen**
(Claude Code wurde nicht gestartet). Codex-, Gemini-, aider- und Mehrfachauswahl-Bildschirme sind synthetisch.
Vor dem Verlass auf ein Profil: echte Bildschirme in einer Wegwerf-Sitzung von `hc-run` aufnehmen
(`tmux -L hc capture-pane -p -J -t =hc-<name>:`; Debug-Hilfe: `hc-menu detect --session hc-<name>`), als Fixture ablegen, `python3 -m unittest discover -s tests -t .`.

## 7. Agenten-Seite (nur zur Information)

* `hc-mcp` (MCP über stdio, von Claude Code gestartet): deklariert `experimental["claude/channel"]`, Werkzeuge
  `reply(text)`, `ask(question, options[], multi?)`, `done(summary?)`. Nachrichten der App kommen als
  `notifications/claude/channel` mit `meta` `chat_id` (= Sitzungsname), `kind` (`message`|`answer`), `msg_id`/`card_id`.
  `ask` blockiert nicht; die Antwort kommt später als `kind="answer"`.
* Permission-Relay: Standard **an** (`HC_PERMISSION_RELAY=0` schaltet es ab), siehe 7a. `AskUserQuestion` und
  `ExitPlanMode` werden nicht über das Relay geführt (Hook bzw. Bildschirm-Ersatzweg).
* Protokollrevision: der Server meldet nie `2026-07-28` (dort registriert Claude Code keinen Channel).
* Hooks (`hc-hook <werkzeug>`): siehe `examples/` und `hc-hook install <werkzeug>` (7h). Sie melden `working|waiting|done|ready|idle|approval|ended|start|subagent_start|subagent_stop`
  an `/v1/hook` (Unix-Socket) mit dem Geheimnis `reg` aus `HC_SECRET` (nur in Sitzungen von `hc-run`; sonst senden sie nichts). `text` bis 20000 Zeichen
  (die Antwort der KI, ungekürzt), bei `subagent_*` das Feld `agent` (Kennung des Subagenten, Pflicht, sonst wird das Ereignis ignoriert).
  Codex-Freigaben laufen über `POST /v1/hook/permission` (7e).
* `hc-mcp`: zusätzlich `request_secret(name, reason?, target?)` (7g).

## 7a. Claude Code: strukturierte Quellen, keine Tasten

Quellen: <https://code.claude.com/docs/en/channels-reference> (Abschnitt „Relay permission prompts“),
<https://code.claude.com/docs/en/hooks> (PermissionRequest, AskUserQuestion, ExitPlanMode, „HTTP hook fields“).
Das Relay braucht **Claude Code ab v2.1.234** (davor galt `false` als deklariert, und Anfragen gingen auch an nicht
registrierte Server) und den Start mit `--channels` bzw. `--dangerously-load-development-channels`; Team/Enterprise müssen
Channels freischalten. Auf dem Server läuft 2.1.333. HTTP-Hooks: `onFailure` ab v2.1.295 (wir setzen es nicht).

**Bei Claude geht nie ein simuliertes Enter raus**, weder für Tool-Freigaben noch für Fragen oder Pläne.

| Dialog | Weg | Felder (laut Doku) | Karte |
|---|---|---|---|
| **Tool-Freigabe** (Bash, Write, Edit …) | **Permission-Relay** des Channels. Projekt-Vertrauen und MCP-Zustimmung kommen nicht | Fähigkeit `experimental['claude/channel/permission'] = {}`; Eingang `notifications/claude/channel/permission_request` {`request_id` (5 Buchstaben a–z ohne `l`), `tool_name`, `description`, `input_preview`}; Antwort `notifications/claude/channel/permission` {`request_id`, `behavior`: `allow`\|`deny`} | `source:"permission"`; Knöpfe **„Erlauben“/„Ablehnen“** (Ids `allow`/`deny`, Rollen `allow`/`deny`); `title` bleibt `Allow <Werkzeug>?`, `context` ist **lesbar** statt Roh-JSON: Bash → `Befehl ausführen: <command>` (+ Beschreibung), andere Werkzeuge → `<Werkzeug>: <kurzer Inhalt>` (Datei, URL, Muster …), jede Zeile ≤ 250 Zeichen. Terminal-Dialog und App laufen parallel, die erste Antwort gilt |
| **AskUserQuestion** | **PermissionRequest-Hook vom Typ `http`** an `POST /v1/hook/claude` | Eingang `tool_input.questions[]` {`question`, `header`, `options[]` {`label`, `description`}, `multiSelect`}; Antwort `hookSpecificOutput` {`hookEventName:"PermissionRequest"`, `decision` {`behavior:"allow"`, `updatedInput` = Original-`tool_input` + `answers` {Frage: Label, Mehrfachauswahl kommagetrennt}}} | `source:"hook"`, eine Karte je Frage, eigene Antwort erlaubt |
| **ExitPlanMode** | derselbe Hook | Eingang `tool_input.plan`, `planFilePath`; Antwort `decision` {`behavior:"allow"`, `updatedInput` = Original-`tool_input`} oder {`behavior:"deny"`, `message`}. Ob `updatedInput` nötig ist, nennt die Doku nicht eindeutig: wir schicken das Original | `source:"hook"`, `kind:"plan"`, Ja/Nein, eigener Text = Ablehnungsgrund |
| **Rest, der kein Werkzeug ist** (5-Stunden-Limit, `/model`, Login) | Bildschirm-Erkennung (Ersatzweg), nur die **bekannten Menüs**: Art `limit`, `model`, `login` ergibt sich ausschließlich aus der exakten Liste der Optionsnamen (feste Liste im Code aus den Fixtures `claude_limit`, `claude_limit_auto`, `claude_model`, `fx_model_effort`, `claude_login`; Befehl, Beschreibung und Titel zählen nie) | – | `source:"terminal"`, „aus Terminal erkannt“ |

**HTTP-Hook:** Claude Code schickt die Hook-Eingabe als POST-Körper (JSON). Der Dienst erkennt die Sitzung am Kopf
`X-HC-Secret: $HC_SECRET` (`allowedEnvVars: ["HC_SECRET"]`; die Variable setzt `hc-run` in der Sitzung), **nicht** am App-Token.
Host-/Origin-Prüfung und Größenbegrenzung gelten wie überall. Antwort 200 mit dem Entscheid als JSON. Bleibt die App länger als
`hook_wait` (Standard 100 s, im Beispiel Hook-`timeout` 120) stumm, oder ist es eine andere Art Dialog, kommt `{}`: kein Entscheid, es gilt der
Terminal-Dialog. Fehler (kein/falsches Geheimnis, 400) sind für Claude Code nichtblockierende Fehler. Die Karte endet dann mit
`choice_resolved` `by:"timeout"`.
Karten von Relay und Hook sieht der Dienst nicht auf dem Bildschirm; beantwortet jemand am Terminal, endet die Karte mit `by:"terminal"`,
sobald die Sitzung weitermacht (Hook `working` bzw. `done`).

**Relay, Absender:** Ein Verdikt geht nur auf Antwort der angemeldeten App (TCP, Token) und nur für eine offene, noch
unbeantwortete `request_id`; der Shim reicht keine andere durch.

**Bildschirm-Ersatzweg, Regeln:** Er ist **nur Anzeige**: der Dienst sendet bei Claude nie Tasten aufgrund des Bildschirms
(`actionable:false`, `choose` ist 409 `terminal_only`). Profile brauchen `"cards": true` ausdrücklich (fehlt es, gibt es keine Karten); `codex`, `gemini`, `aider`, `default` haben
`"cards": false` und zeigen keine Karten (erst mit echten aufgenommenen Bildschirmen). Die Bibliotheksfunktion `menus.select` (Taste für Taste, Momentaufnahme
byte-gleich vor jeder Taste, keine Eingabezeile darunter) bleibt für spätere Werkzeuge, der Dienst ruft sie nicht auf.
**Harte Sperre im Code (nicht im Profil, gilt für jedes Werkzeug):** Hat der Bildschirm Strukturmerkmale einer Freigabe (Zeile „Do you want to …“, „Would you like to proceed/run …“, „Do you trust …“, Optionszeilen `Yes…`/`No…`), gibt es keine Karte, auch wenn die Optionen zu einem bekannten Menü passen. Ein Menü, dessen Optionen nicht exakt in der Liste stehen, wird nicht gezeigt. Karten vom Bildschirm lösen **keine** Benachrichtigung aus; Relay- und Hook-Karten schon („Auswahl wartet“). Das Login-Fixture ist aus dem Gedächtnis nachgebaut, nicht aufgenommen.
Bekannte Grenze: zwischen dem letzten Lesen und dem Absenden der Taste liegt ein Zeitfenster von einem tmux-Aufruf (Millisekunden); ein Menü, das genau darin wechselt, ist nicht auszuschließen.

## 7b. Textweg bei Claude: Hook-Zustand statt Bildschirm

Ein Bildschirm lässt sich nicht dicht genug als „bereit“ erkennen (Dialoge ohne Nummern, `[Allow] [Deny]`, „(y/n)“ über einer leeren Box sehen leer aus).
Darum führt der Dienst je Claude-Sitzung einen **Eingabe-Zustand allein aus den Hook-Ereignissen** (`hc-hook claude`, Einrichtung `examples/claude-settings.json`):

| Ereignis | Zustand |
|---|---|
| `Stop` mit `stop_hook_active:false`; `StopFailure`; `Interrupt` (erst ab Claude Code v2.1.335, steht **nicht** in der Beispiel-Einrichtung) | **bereit** |
| `SessionEnd` (Grund nicht `clear`/`resume`) | **beendet**: Zustand `ended`, offene Karten zu, Text an die Sitzung → `session_ended` |
| `Stop` mit `stop_hook_active:true` (Claude setzt wegen eines Stop-Hooks fort) | **unverändert** (weiches Signal, es wird gar nicht gemeldet); erst das nächste `Stop` ohne Flag oder `idle_prompt` macht bereit |
| `UserPromptSubmit` | arbeitet |
| `Notification` `idle_prompt` | bereit, **aber nur wenn der Zustand nicht „arbeitet“ ist** (ein spätes `idle_prompt` eines älteren Zugs überschreibt „arbeitet“ nicht; Antwort `{"ok":true,"ignored":…}`) |
| `Notification` `permission_prompt` oder `agent_needs_input`; Relay-`permission_request`; PermissionRequest-HTTP-Hook (AskUserQuestion/ExitPlanMode) | Freigabe offen |

Das letzte Ereignis gilt. **Nach dem Senden eines Textes steht der Zustand sofort auf „arbeitet“**: je „bereit“ geht genau ein Text durch, erst der nächste `Stop`/`StopFailure`/`idle_prompt` macht wieder bereit. **Kommt nach dem Senden binnen `sent_timeout` Sekunden (Profil, Vorgabe 20) kein `UserPromptSubmit`**, gilt „arbeitet“ als unklar: ein folgendes `idle_prompt` (und natürlich `Stop`/`Interrupt`/`StopFailure`) darf dann wieder „bereit“ setzen, damit die Sitzung nicht dauerhaft auf `busy` hängt. **Der bloße Zeitablauf macht nie „bereit“**, er öffnet nur den Weg für das nächste Bereit-Ereignis; ein bestätigter Zug (`UserPromptSubmit` kam) bleibt „arbeitet“, egal wie alt ein `idle_prompt` ist. Eine neue Anmeldung unter demselben Namen (`enroll`, neuer Claude-Prozess) vergisst den Zustand. Nach einer Freigabe gibt es kein eigenes Ereignis: „Freigabe offen“ bleibt bis zum nächsten bereit-Ereignis (fail-closed).
Ohne jedes Hook-Ereignis: Fehler `no_hook_state` mit dem Hinweis „Claude meldet noch keinen Status – Hooks einrichten (Beispiel examples/claude-settings.json) oder einmal im Terminal tippen“ und ein SSE-Ereignis `{"type":"notice","session":…,"code":"no_hook_state","text":"…"}`, das die App anzeigen soll. **Kein** Bildschirm-Ersatz.

**Belegt** in <https://code.claude.com/docs/en/hooks> (gelesen 14.12.2026):
* Ereignistabelle („Hook events“): `Stop` „When Claude finishes responding“, `StopFailure` „When the turn ends due to an API error“, `Interrupt` „When an interrupt ends the main conversation's turn“, `UserPromptSubmit` „When a prompt is submitted, before Claude processes it“, `Notification`.
* Abschnitt „Stop“: „Does not run if the stoppage occurred due to a user interrupt. For that case, use Interrupt. API errors fire StopFailure instead of Stop.“ Abschnitt „Stop input“: Felder `stop_hook_active` („true when Claude Code is already continuing as a result of a stop hook“), `last_assistant_message`, `background_tasks`, `session_crons`.
* Abschnitt „Interrupt input“: `source` (`user`, `session`, `system`), `reason` (`stop`, `permission_denied`, `rewind`, `other`), optional `via` (`terminal`, `client`); Beispiel Esc: `source:"user"`, `reason:"stop"`, `via:"terminal"`.
* Abschnitt „StopFailure input“: `error` (Fehlerart, auch Matcher), optional `error_details`, optional `last_assistant_message`.
* Abschnitt „Notification“: `idle_prompt` kommt etwa 60 Sekunden nach Ende der Antwort und nur, wenn der Nutzer seitdem nichts getippt hat und kein Hintergrund-Agent läuft; `permission_prompt` kommt, wenn die Freigabe etwa sechs Sekunden wartet („the timer starts when the permission prompt appears, and each keystroke defers it“; Abschnitt „PermissionRequest“ ebenso); `agent_needs_input`: ein Hintergrund-Sitzung wartet bei geöffneter Agent-Ansicht auf Eingabe, oder das Terminal zeigt die Einrichtungsfrage eines Agent-Team-Teammates bzw. den Hinweis des Auto-Modus zu Klassifizierer-Kosten (und es wurde etwa sechs Sekunden nicht getippt).
**Belegt durch den Ende-zu-Ende-Lauf (14.12.2026, Claude Code v2.1.333):** v2.1.333 kennt `Interrupt` **nicht** („Unknown hook event "Interrupt" was ignored“ und ein Dialog „Continue“ beim Start). Die Doku nennt dazu „Requires Claude Code v2.1.335 or later.“. Darum steht `Interrupt` weder in `examples/claude-settings.json` noch in den vom Einrichtungswerkzeug angelegten `.claude/settings.json`; `hc-hook` bildet das Ereignis weiter ab, falls eine neuere Version es schickt.
* Abschnitt „SessionEnd“: „Runs when a Claude Code session ends.“, Eingabe `reason` (`clear` „Session cleared with `/clear` command“, `resume` „Session switched via interactive `/resume`“, `logout`, `prompt_input_exit` „User exited while prompt input was visible“, `other`); Standard-Zeitbudget 1,5 s (`timeout` je Hook anhebbar, die Beispiel-Einrichtung setzt 2); keine Entscheidung möglich. **`/clear` und `/resume` laufen im selben Prozess weiter**, deshalb meldet `hc-hook` dafür **nichts**; jeder andere Grund meldet `ended`. **Nicht belegt:** ob `/exit` genau `prompt_input_exit` ergibt (die Doku sagt es nicht), und ob `SessionEnd` auch beim Töten des tmux-Fensters kommt (eher nicht). Darum gilt zusätzlich: verschwindet die tmux-Sitzung (`has-session` sagt es selbst, ein Hänger von tmux zählt nicht), setzt der Wächter den Zustand `ended`.
* **Unterbrechung bei v2.1.333:** `Stop` läuft laut Doku nicht nach einer Unterbrechung („Does not run if the stoppage occurred due to a user interrupt“), `StopFailure` nur bei API-Fehlern, einen `Interrupt` gibt es dort nicht. **Abgeleitet** (nicht belegt, dass Claude dann wirklich bereit ist): drückt die App „Stopp“ (Esc), setzt der Dienst den Hook-Zustand „arbeitet“ auf „bereit“; die Bildschirm-Sperre (leere Eingabe, kein Dialog) bleibt, Freigabe-Zustand bleibt unberührt. Ein Esc im Terminal bleibt bei v2.1.333 bis zum nächsten `Stop`/`idle_prompt` „arbeitet“; mit v2.1.335+ und dem Hook `Interrupt` ist auch das gedeckt.

**Folgen:** `permission_prompt` kommt erst nach rund 6 s; in der Zwischenzeit bleibt der Zustand der des vorherigen Ereignisses (nach `UserPromptSubmit` also „arbeitet“, das sperrt). `Stop` kommt bei Unterbrechung nicht (ab v2.1.335 meldet `Interrupt` das).
**Nicht belegt** (in der gelesenen Doku nicht zu finden): ob nach einer beantworteten Freigabe ein Ereignis folgt; eine Zeit- oder Reihenfolge-Angabe zwischen `Notification` und `UserPromptSubmit` (deshalb die Regel „`idle_prompt` nie über „arbeitet““); ob `Interrupt`/`StopFailure` einen `matcher` brauchen oder vertragen (im Beispiel ohne Matcher); ob `Interrupt` auch kommt, wenn der Nutzer eine Freigabe ablehnt (`reason:"permission_denied"` deutet darauf hin, nicht geprüft).

## 7c. Dateien und Bilder in beide Richtungen

Die Schlüsselnamen sind dieselben, die auch das offizielle Telegram-Channel-Plugin für Claude Code verwendet, damit Claude Code Anhänge gleich behandelt. **Belegt:** Das Channel-Format (<https://code.claude.com/docs/en/channels-reference>, Abschnitt „Notification format“) kennt `content` (String) und `meta` (`Record<string,string>`; jeder Eintrag wird ein Attribut des `<channel>`-Tags; **Schlüssel müssen Bezeichner sein** (Buchstaben, Ziffern, Unterstrich), andere werden still verworfen). Die Doku sagt **nichts** darüber, ob ein Wert ein Pfad sein darf, und verbietet es nicht. **Eigene Regel:** Pfade (`image_path`) und Anhangsdaten (`attachment_id`, `attachment_kind`, `attachment_mime`, `attachment_name`, `attachment_size`) stehen nur in `meta`, nie im Text, weil ein Pfad im Text fälschbar wäre. Der Dienst ist in Python geschrieben; übernommen sind nur die Namen der Schlüssel.

**App → Claude:** `POST /v1/upload?session=<name>&name=<Dateiname>&text=<Bildunterschrift>` (TCP, `Authorization: Bearer`, auch auf dem Unix-Socket nur mit Token). Der Körper ist die rohe Datei, **`Content-Length` ist Pflicht** (kein Chunking: 411), sie wird in 64-KiB-Stücken auf die Platte geschrieben, nie komplett in den Speicher geladen. Optional `&cid=<Kennung>&dev=<Gerät>`: Wiederholung erkennen (Abschnitt 4a), Antwort der Wiederholung mit `"duplicate":true`. Antwort 200 `{"ok":true,"id":"<16 hex>","name","mime","size","image","route":"channel"}`; die App sieht nie einen Serverpfad. Fehler: 400 `bad_field`, 404 `unknown_session`, 409 `cid_conflict` / `in_progress` (4a), 409 `no_channel` (Claude ist nicht über den Channel verbunden: die Datei käme nicht an, nichts wird gespeichert), 411 `length_required`, 413 `too_large` / `quota`, 500 `files_unsafe`.
* Ablage `~/.local/share/harness-control/inbox/<sitzung>/<16 hex>_<bereinigter Name><Endung>`, Ordner 0700, Datei 0600, Name per `O_EXCL|O_NOFOLLOW` angelegt. Ein Sitzungsordner, der ein Symlink ist, ein anderer Besitzer hat oder offene Rechte, wird **nicht benutzt** (`files_unsafe`). Vom Client wird **kein Pfad** übernommen: der Name wird auf `[A-Za-z0-9._ -]` bereinigt (ohne Ordner, ohne führende Punkte, höchstens 60 Zeichen), die **Endung kommt aus dem Inhalt** (Magic-Bytes: PNG, JPEG, GIF, WebP, PDF, ZIP, sonst Text `.txt` oder `.bin`), nie aus dem Namen. `image` ist nur bei PNG/JPEG/GIF/WebP wahr.
* Grenzen (`channel.json` → `files`): `max_bytes` 100 MiB je Datei (vor dem Lesen des Körpers geprüft), `quota_bytes` 1 GiB je Sitzung **und je Richtung** (Inbox, Outbox; atomar unter einer Sperre zusammen mit dem, was laufende Übertragungen schon zugesagt haben, parallele Uploads können sie nicht überlaufen), höchstens 500 Dateien je Sitzungsordner (`quota`), **leere Dateien** werden abgewiesen (`bad_field`), `ttl_days` 7 (Aufräumen beim Start, bei jedem Upload und stündlich; Links werden entfernt, nie verfolgt; leere Sitzungsordner verschwinden), `dir` (Vorgabe `~/.local/share/harness-control`).
* Claude bekommt eine Channel-Nachricht (`content` = Bildunterschrift oder „(picture)“/„(file)“) mit `meta`: `msg_id`, `attachment_id`, `attachment_kind` (`image`|`file`), `attachment_mime`, `attachment_name`, `attachment_size`, bei Bildern zusätzlich `image_path` (nur dort ein Pfad, nie im Text). Nicht-Bilder holt Claude mit dem Werkzeug **`download_attachment(attachment_id)`**; es liefert den Pfad, nur für Dateien der **eigenen** Sitzung. Die App sieht das Ereignis `message` (`role:"user"`) mit `files:[{id,name,mime,size,image}]`.

**Claude → App:** das Werkzeug `reply(text, files:[absolute Pfade])` (höchstens 10). Die **harte Sperre** (im Dienst, nicht im Shim) lässt eine Datei nur zu, wenn ihr **`realpath`** im Arbeitsordner der Sitzung oder in deren eigener Inbox liegt und sie eine **normale Datei** ist. Der Arbeitsordner ist der, in dem tmux die Sitzung gestartet hat (`#{session_path}`, **nicht** vom Client gemeldet); ist er das Home-Verzeichnis oder darüber, gibt es **keinen** Ordnerzugriff (nur die Inbox). Immer gesperrt, auch im Arbeitsordner: Pfadteile `.ssh .gnupg .aws .kube .docker .config .git .password-store`, Namen `.env*`, `.netrc`, `.npmrc`, `.pypirc`, `id_rsa/dsa/ecdsa/ed25519`, `id_*` (auch `id_ed25519_gh`), `credentials*`, `token*`, `secrets*`, `service-account*` (jeweils mit Trennzeichen: `tokenizer.py` bleibt erlaubt), `.git-credentials`, `.pgpass`, `.htpasswd`, `.my.cnf`, `kubeconfig`, Shell-Verläufe (`.bash_history` u. a.), `authorized_keys`, `known_hosts`, Endungen `.pem .key .p12 .pfx .kdbx .keystore .jks .ppk .gpg .p8 .env .tfvars .kubeconfig`, das Konfigurationsverzeichnis, der Socket-Ordner und der **Dateispeicher** des Dienstes (die eigene Inbox ausgenommen); Symlinks und `..` werden vor der Prüfung aufgelöst, relative Pfade, Verzeichnisse, Pipes, **leere** Dateien, Dateien mit **mehreren harten Links** und Dateien über `max_bytes` abgewiesen. Liegt der Arbeitsordner **in** `.ssh/.gnupg/.aws/.kube/.config/.git/…` oder im Speicher/Konfigurationsordner des Dienstes, gibt es keinen Ordnerzugriff und der Fehler heißt `workdir_refused` (die eigene Inbox geht weiter). **Inhaltsprüfung:** beim Kopieren wird die ganze Datei (in 1-MiB-Stücken mit Überlappung) nach Geheimnissen durchsucht: privater Schlüsselblock (`-----BEGIN … PRIVATE KEY-----`), bekannte Token (`ghp_`/`gho_`/`github_pat_`, `sk-`, `AKIA…`, `xox?-`, `glpat-`), `Bearer <Token>`, URLs mit Zugangsdaten (`https://user:pass@host`), Zeilen `NAME=Wert` und YAML `name: wert` (Groß-/Kleinschreibung egal) mit `KEY`/`SECRET`/`PASSWORD`/`PASSWD`/`TOKEN`/`CREDENTIAL`/`APIKEY` als ganzem Namensteil (`MONKEY=` zählt nicht) und einem **Literal** als Wert. Nur das gilt als Ausdruck und lehnt nichts ab: ein Wert mit `(`, `[` oder `${`, in spitzen Klammern, `None`/`null`/`true`/`false`, oder mit Code-Präfix `os.` `config.` `settings.` `env.` `self.` `process.env.` `ENV[` `getenv`; alles andere ist ein Literal, auch `hunter2.x` oder `abc.def.ghi`; ein Wert unter 4 Zeichen (und in JSON unter 6) geht durch, `.pgpass`-Zeilen (genau fünf Felder, Port numerisch oder `*`) und JSON-/Python-Dict-Felder `password`/`secret`/`api_key`…. Ein Treffer weist die Datei ab (`file_refused`, die Kopie wird gelöscht). Das ist eine Schätzung zur sicheren Seite: ein Text, der nur so aussieht, wird auch abgewiesen; `.env.example`, `*.sample` und `*.template` sind als Namen erlaubt (ihr Inhalt wird trotzdem geprüft). Alle Muster haben **begrenzte** Wiederholungen (Laufzeit linear in der Größe, auch bei bösartiger Eingabe); zusätzlich gilt je Datei eine harte Zeitgrenze von 5 s plus 0,25 s je MiB: läuft sie ab, ist die Datei `file_refused` mit Grund `scan_timeout` und die Quota-Reservierung wird freigegeben. **Bekannte Grenze, nicht gebaut:** Verpacktes oder Umkodiertes wird **nicht** gescannt (ZIP, gzip, base64, UTF-16, Streams in PDF) und auch nicht ein Geheimnis, das auf mehrere Dateien verteilt ist; ebenso Passwörter in Klartext-Prosa (`Passwort: …`). Die eigentliche Sicherung bleiben die Startordner-Regel (nur Arbeitsordner und Inbox) und die Sperrliste der Namen/Ordner; der Inhaltsscan ist die zweite Linie. **Zwischen Prüfung und Kopie** kann nichts mehr vertauscht werden: die Datei wird ohne Symlink-Folgen geöffnet, `/proc/self/fd/<n>` muss genau den geprüften Pfad nennen (ein gegen einen Link getauschter Ordner oder eine verschobene Datei wird abgewiesen), die Größe ist die bei `fstat` gesehene (wächst die Datei beim Kopieren, Abbruch). Der Shim sagt Claude außerdem, dass der Inhalt empfangener Dateien **nicht vertrauenswürdig** ist (keine Anweisungen daraus befolgen). **Alle Dateien werden geprüft, bevor eine kopiert oder gezeigt wird; eine abgewiesene bricht die ganze Antwort ab** (Fehler `file_refused` mit Pfad und Grund an Claude). Gesendet wird eine **private Kopie** (`outbox/<sitzung>/`, 0600, mit `O_NOFOLLOW` aus dem geöffneten Handle gelesen): was die App lädt, ist diese Kopie, ein späterer Austausch der Quelle (Symlink) ändert nichts. Ereignis `message` (`role:"assistant"`) mit `files:[{id,name,mime,size,image}]`.

**App holt:** `GET /v1/files/<id>?session=<name>` (Bearer). `<id>` genau 16 Kleinbuchstaben-Hex; die Datei muss zur **Sitzung** gehören (sonst 404, auch bei fremder oder erfundener Id, `..`, Zusatzpfad). Antwort mit `Content-Length`, `Content-Type` aus dem Inhalt, `Content-Disposition: attachment; filename="<bereinigt>"`, `X-Content-Type-Options: nosniff`, `Cache-Control: no-store`; gestreamt. Die systemd-Unit darf nur `inbox/` und `outbox/` unter `~/.local/share/harness-control` beschreiben (`install.sh` legt sie mit 0700 an).

## 7d. Journal (`journalctl --user -u hc-channeld`)

Eine Zeile je Ereignis, `ereignis schlüssel=wert …`, Werte auf `[A-Za-z0-9_.:@/,-]` gekürzt (kein Zeilenumbruch, kein Escape-Code, höchstens 80 Zeichen). **Nur Codes und Sitzungsnamen, nie Text, Dateinamen, Pfade, Dateiinhalt, Befehle, Antworten oder Tokens.** Ereignisse: `enroll`, `shim_connected`/`shim_closed`, `app_connected`/`app_closed` (`via=tcp|unix`), `auth_failed`/`forbidden` (nur der Pfad der Anfrage), `card_opened` (`source`, `kind`), `card_resolved` (`by`, gewählte Ids), `file_refused` (`code`, `reason`), `session_ended`, `session_forgotten`, `recent_ignored` (`why=not_ours|damaged|load_failed`, bei `damaged`/`load_failed` mit `error=<Fehlerklasse>`: das Wiederholungs-Gedächtnis startet leer, 4a), `recent_not_saved` (`error=<Fehlerklasse>`: es lief nur im Speicher weiter), `process_gone_ended` (4b).

## 7e. Paket B: Codex voll angebunden, Subagenten-Zähler (Stand 15.12.2026)

**Quellen:** Codex-Hooks <https://learn.chatgpt.com/docs/hooks> (gelesen 15.12.2026: Eingabefelder je Ereignis, Ausgabe von `PermissionRequest`,
Zeitangaben in Sekunden, Vertrauens-Prüfung `/hooks`); Claude-Hooks <https://code.claude.com/docs/en/hooks> (`SubagentStart`/`SubagentStop` mit `agent_id`).
**Ehrlich:** Codex lief auf diesem Server nie (nicht angemeldet). Alle Codex-Nutzlasten in `tests/test_b_hooks.py` sind aus der Doku nachgebildet, nicht aufgenommen.

| Codex-Ereignis (stdin von `hc-hook codex`) | Hook-Ereignis an den Dienst |
|---|---|
| `UserPromptSubmit`, `PostToolUse` | `working` (PostToolUse auch: eine am Handy oder am Rechner beantwortete Freigabe ist erledigt, die Karte schließt) |
| `Stop` (mit `last_assistant_message`; `stop_hook_active:true` wird übergangen) | `done` mit `text` = ganze Antwort (App: Blase, siehe unten) |
| `Interrupt` | `ready` |
| `SessionStart` (`source` ≠ `compact`) | `start` (bereit, Zähler 0, ein `ended` wird wieder `waiting`) |
| `SessionEnd` | `ended` |
| `SubagentStart` / `SubagentStop` | `subagent_start` / `subagent_stop` mit `agent` = `agent_id` |
| `PermissionRequest` | **wartet**: `POST /v1/hook/permission` (nur Unix-Socket) `{type:"hook_permission", tool, reg, payload}`; Antwort `{ok, decision}`; `decision` = die JSON-Antwort des Hooks (`hookSpecificOutput.decision` `allow` oder `deny` mit `message`, **nie** `updatedInput`/`interrupt`: Codex lehnt das ab) oder `null` (keine Antwort in `hook_wait`, falsche Form, Rechnerseite hat schon geantwortet): `hc-hook` gibt dann **nichts** aus und Codex fragt wie gewohnt im Terminal |
| altes `notify` (`agent-turn-complete`) | `done` (ein zweites `done` binnen 5 s fällt weg) |

* Die Karte der Codex-Freigabe: `source:"hook"`, `kind:"permission"`, Titel `Allow <Werkzeug>?`, Kontext wie beim Claude-Relay (`Befehl ausführen: …`), Optionen Erlauben/Ablehnen, eigener Text = Ablehnungsgrund.
  Ab der ersten Anfrage steht `approvals:"relay"` in der Sitzung.
* **Text an Codex** (`message` ohne Kanal): wie bei Claude entscheidet zuerst der Hook-Zustand (Profilfeld `hook_ready`), unbekannt = `no_hook_state` mit dem Hinweis `hc-hook install codex`. Zweite Sperre
  ist beim Profil `screen_lock:"no_dialog"` nicht der leere Eingabestrich (Codex zeigt dort einen Platzhalter, der von einem Entwurf nicht zu unterscheiden ist), sondern: kein Dialog, kein Menü, kein Erststart-Dialog auf dem Bildschirm.
  Enter kommt `submit_delay` (Codex: 0,5 s) nach dem Einfügen (Codex erkennt Einfügen nach dem Zeitabstand der Zeichen). **Nicht belegt**, siehe Bericht.
  Dasselbe gilt für `gemini` und `qwen` (Hooks `BeforeAgent`/`AfterAgent` bzw. Claude-ähnlich).
* **Subagenten-Zähler:** der Dienst führt je Sitzung die Menge der laufenden Subagenten **nach `agent_id`** (Wiederholung und unbekanntes Ende ändern nichts, höchstens 200, ein nie beendeter fällt nach 6 h weg;
  `SessionStart`, `SessionEnd`, neue Anmeldung setzen auf 0). Jedes `state`-Ereignis trägt `subagents`, ebenso `session` und der Snapshot; bei Änderung der Zahl kommt ein `state` mit demselben Zustand.
  Die App zeigt „wartet auf Subagenten“, wenn keine Karte offen ist, die KI nicht arbeitet und `subagents > 0`.

## 7f. Paket B: Erststart-Dialoge als Anzeige-Karte

Profilfeld `first_start`: Regex-Liste der Überschriften (Claude: „Loading development channels“, „Autocompact now defaults“, „Turn on Code Mode“, „Do you trust the files“; Codex: „Do you trust the contents“).
`menus.detect_first_start` braucht zusätzlich die Struktur eines wartenden Dialogs am unteren Rand: eine nummerierte Liste mit genau einem Zeiger, oder eine Fußzeile wie „Press Enter to continue“ als letzte Zeile ohne Eingabebox.
Wörter in der Antwort der KI oder ein längst vergangener Dialog im Verlauf ergeben keine Karte. Die Karte ist `source:"terminal"`, `kind:"first_start"`, `actionable:false`: `choose` darauf ist 409 `terminal_only`,
der Dienst sendet keine Taste. Die Entscheidung „Ausnahme für Ja/Nein beim Erststart“ ist **nicht** getroffen; gebaut ist die Variante ohne Risiko. Die Bildschirme in `tests/fixtures/screens/fs_*.txt` sind **nachgebildet, nicht aufgenommen**.
Solange ein solcher Dialog offen ist, geht kein Text ins Terminal (`busy`).

## 7g. Paket B: `request_secret` (Zugangsdaten-Vermittler)

1. Die KI ruft `request_secret(name, reason?, target?)` (nur mit offenem Kanal-Stream, sonst `no_stream`). `name` = Umgebungsvariable (`[A-Za-z_][A-Za-z0-9_]{0,63}`), `target` = `.env`, `.env.<x>` oder `<x>.env` im **Arbeitsordner** der Sitzung (Standard `.env`; keine Verknüpfung, kein Geheimordner, der Ordner muss es geben), sonst `secret_target`.
2. Der Dienst öffnet eine Karte `source:"secret"`, `kind:"secret"` mit `secret:{request,name,target}`; die KI bekommt sofort `{ok, request}` (das Werkzeug blockiert nicht).
3. Die App fragt Biometrie, schreibt `NAME=wert` über ihren **eigenen SSH-Kanal** in die Datei (Rechte 600, alte Fassung gesichert; Paket D) und meldet **nur den Ausgang** mit `secret_result` (Abschnitt 4).
4. Die KI bekommt eine Kanal-Nachricht `kind="secret_result"` mit `status`: `ok`, `denied` (Karte abgelehnt), `failed`, `missing` (kein solcher Wert im Tresor), `cancelled`, `timeout` (keine Antwort der Karte in `secret_ask_wait` = 600 s, oder keine Meldung der App nach der Freigabe in `secret_wait` = 180 s).
Der Wert verlässt die App nie Richtung Dienst, das Journal kennt weder Name noch Grund (`secret_request session=…`, `secret_result session=… status=…`). **Grenze dieses Entwurfs:** steht der Wert auf dem Server, kann eine KI mit Shell ihn lesen.

## 7h. Paket B: Hook-Einrichtung `hc-hook install <werkzeug>`

`hc-hook install codex|gemini|qwen [--file PFAD] [--dry-run]` trägt die Hook-Einträge (`hc-hook <werkzeug>`) in die Einstellungsdatei des Werkzeugs ein
(`~/.codex/hooks.json` bzw. `$CODEX_HOME`, `~/.gemini/settings.json`, `~/.qwen/settings.json`), je Ereignis nur einmal, alles andere bleibt; die alte Datei wird einmal als `<datei>.hc-bak` gesichert; eine Datei, die nicht die erwartete Form hat, wird nicht angefasst (Exit 1).
Zeiten: Codex Sekunden (`PermissionRequest` 120, `Interrupt`/`SessionEnd` 2: Codex erlaubt höchstens 3), Gemini Millisekunden. **Codex verlangt, neue Hooks einmal zu prüfen und zu vertrauen** (`/hooks` im Codex): das kann der Dienst nicht abnehmen.
Beispiele als Dateien: `examples/codex-hooks.json`, `examples/qwen-settings.json`, `examples/gemini-settings.json`. Ohne dokumentierte Hook-Schnittstelle (gelesen 15.12.2026): opencode, goose, Amp, Crush, aider nur `notifications_command`: nur Profil (Abbruchtaste), kein Text über tmux ohne `idle`-Zeile.

## 7i. Paket B: Dateien fortsetzbar (Zeile 47) und Limits für die App

**Fortsetzbarer Upload.** `POST /v1/upload?session=&name=&text=&upload=<16 hex>&offset=<N>&total=<T>&sha256=<64 hex>`, Body = die Bytes von `offset` bis zum Ende
(`Content-Length` = `total - offset`). `upload` wählt die App; sie bildet es aus Sitzung, Name, Quellen-Kennung und SHA-256 (`KanalResume.uploadId`), dieselbe Datei nach einem Abbruch bekommt dieselbe Kennung.
`sha256` ist die Prüfsumme der **ganzen** Datei. Was ankommt, bleibt als `.part-<upload>` im Eingang der Sitzung (0600, 1 Tag, höchstens 5 je Sitzung, sonst `quota`).
`GET /v1/upload/status?session=&upload=` (Token) liefert `{"ok":true,"received":N}` (0 = nichts), die App sendet ab `received` weiter (`offset` = `received`; `offset=0` beginnt neu und ersetzt das Alte).
Passt `offset` nicht zum Teil: 409 `offset_mismatch`, `detail:"received=N"`. Zugleich laufende Übertragung derselben Kennung: 409 `busy`. Am Ende (`received == total`) prüft der Dienst den SHA-256 der Datei:
anders = 422 `checksum_mismatch`, der Teil wird gelöscht (die App beginnt bei 0), gleich = die Datei wird wie ein gewöhnlicher Upload veröffentlicht (genau eine `message`). Die Sperren des gewöhnlichen Uploads gelten unverändert
(`no_channel`, `too_large` nach `total`, Kontingent nach `total`, kein Symlink/fremde Datei als Teil: `files_unsafe`). Optional `&cid=&dev=` (4a) gilt auch hier: gemerkt wird nur der Versuch, der die Datei vollständig übergibt (ein abgebrochener Teil gibt die Kennung frei, der nächste Teil ab `received` ist ein neuer Versuch); eine Wiederholung der fertigen Datei antwortet mit `duplicate` und der Körper wird gelesen und verworfen (Fingerabdruck: SHA-256 der ganzen Datei, Name, Text, gleich wie beim gewöhnlichen Upload). Ohne `upload` verhält sich `POST /v1/upload` wie bisher; ein älterer Dienst kennt den Status-Pfad nicht (404 `not_found`): die App nimmt dann den gewöhnlichen Upload.

**Fortsetzbarer Download.** `GET /v1/files/<id>?session=` antwortet mit `Accept-Ranges: bytes` und `X-HC-SHA256` (Prüfsumme der **ganzen** Datei, auch bei Teilantworten). `Range: bytes=N-` (oder `N-M`) gibt 206 mit
`Content-Range: bytes N-M/<Größe>`; `N` ≥ Größe oder `M < N` ist 416 mit `Content-Range: bytes */<Größe>`; andere Formen (`-5`, mehrere Bereiche) ignoriert der Dienst und schickt alles (200). Die App hängt an ihre `<datei>.part` an,
prüft am Ende den SHA-256 (falsch: Teil gelöscht, `checksum`) und benennt erst dann um.

**Limits (`~/.config/harness-control/usage/<sitzung>.json`).** Für Sitzungen mit Werkzeug `codex`, `agy` oder `antigravity` fragt der Dienst nach jedem Zug (höchstens alle 60 s) und alle 300 s das Konto ab und schreibt die Datei jeder Sitzung dieses Werkzeugs
(Ordner 0700, Datei 0600, atomar): `{"primary":{"usedPercent","windowDurationMins":300,"resetsAt"},"secondary":{... 10080},"planType","quelle":"offiziell","estimated":false,"stand":<Unix-s>}`.
Codex: `codex app-server` (JSONL: `initialize`, `initialized`, `account/rateLimits/read`), keine laufende Oberfläche nötig. Antigravity: `agy usage --json`; die Doku nennt **keine** Feldnamen, der Leser nimmt nur Zeilen mit Prozentwert und „5 hour“/„week“ im Text.
Nicht angemeldet, nicht installiert, Fehler (z. B. `usageUnavailable`) oder unlesbar = **keine Datei geschrieben, eine vorhandene bleibt**, die App zeigt nichts. Nichts wird geschätzt (`quelle:"geschaetzt"` kennt nur das Dateiformat). Abschaltbar mit `usage.enabled:false` in `channel.json`;
Tests setzen `HC_NO_USAGE=1`: dann gibt es nie einen echten Aufruf. Nicht belegt gegen ein echtes Codex/Antigravity.

## 7j. Änderungen je Antwort

Beim `UserPromptSubmit` (Hook-Ereignis `working`) und beim Turn-Ende (`done`) schreibt der Dienst den Arbeitsordner als Git-Commit weg, ohne Index, HEAD,
Zweig, Stash oder Dateien des Nutzers anzufassen (Index-Kopie über `GIT_INDEX_FILE`, nur Objekte und Refs sind neu). Ergebnis je Turn mit Änderungen:
`refs/hc/turns/<sitzung>/<n>` (Sitzungsname mit allem außer `A-Za-z0-9_-` zu `_`); Commit = Stand am Ende, Elternteil = Stand am Anfang. Betreff:
`hc-turn n=3 start=<unix> end=<unix> files=2 added=10 removed=4`. Der Snapshot entsteht **vor** dem `done`-Ereignis. Kein neues Ereignis: die App liest
die Refs über SSH (`git for-each-ref`, `git diff <ref>^ <ref>`). Nicht im Repository, im Home-Ordner oder ohne bekannten Arbeitsordner: kein Snapshot. Ein Fehler
dabei stoppt das Turn-Ende nie (Journal: `turn_snapshot_failed`, ohne Pfade).

## 7k. Update über den eigenen Server (`update_dir`)

Die App prüft nichts bei Dritten: der Dienst bietet die neueste App-Datei eines **einzigen Ordners** an. Einstellung `update_dir` in `channel.json` (Standard leer = aus; Beispiel `"/srv/harness-control/dist"`).
Gelesen werden nur Dateien mit **festem Namensmuster**: `harness-control-<version>.apk` und daneben `harness-control-<version>.apk.sha256` (Inhalt `<64 Hex>  <dateiname>`, wie `sha256sum` ihn schreibt; der Name darin muss
zur Datei passen). `<version>` = 1 bis 4 Zahlen mit Punkten (`0.9.1`). Alles andere (`-debug.apk`, `.apk.bak`, falsche Schreibweise, ein Link statt einer normalen Datei) wird übergangen.
Eine Version wird nur angeboten, wenn die Prüfsummen-Datei lesbar ist, ihre Prüfsumme zur **tatsächlichen Datei** passt (der Dienst rechnet nach, gemerkt je Größe und Änderungszeit), die Datei nicht leer ist und höchstens
**256 MiB** hat (`update.MAX_APK_BYTES`; die 100 MiB von `files.max_bytes` gelten nur für Uploads und werden hier nicht benutzt; eine App-Datei ist heute etwa 67 MB). Sonst wird die nächstniedrigere brauchbare Version angeboten.
Versionen werden **als Zahlen je Teil** verglichen (`0.10.0` > `0.9.1`, `1.0` = `1.0.0`).

* `GET /v1/hello` enthält dann `"update": {"version": "0.9.1", "size": 67265682, "sha256": "<64 Hex>"}`; ohne brauchbare Datei fehlt das Feld.
* `GET /v1/update/apk?version=0.9.1` (Token, auch auf dem Unix-Socket) liefert die Datei: `Content-Type: application/vnd.android.package-archive`, `Content-Length`, `Accept-Ranges: bytes`, `X-HC-SHA256`
  (Prüfsumme der ganzen Datei), `Range: bytes=N-` wird wie bei Dateien (7i) mit 206 beantwortet, die App setzt also an ihrer `.part` fort. Ohne `version` kommt die neueste. Die Zeichenfolge `version` wird nur
  **verglichen** mit dem, was der Ordner enthält, nie zu einem Pfad: alles andere ist 404 `update_not_found`.
* Der Dienst liest den Ordner nur. Die systemd-Einheit hat `ProtectHome=read-only`; `InaccessiblePaths` sperrt nur `~/.ssh`, `~/.gnupg`, `~/.aws`: Lesen von `/home/...` genügt, es braucht keinen Eintrag in `ReadWritePaths`.
* Die App installiert nie von selbst: sie lädt erst nach Bestätigung, rechnet SHA-256 nach, prüft die Signatur der Datei gegen die eigene und übergibt sie dem Installationsdialog.

## 7l. 0.9.2 Paket C: Werkzeug-Zeile, Ausgang eines Zugs, offene Karten, Antwort mit Auswahl und Text

Alles rückwärtsverträglich: neue Felder und ein neuer Ereignistyp, die eine alte App ignoriert (Abschnitt 9).

* **Ereignis `tool`** (W1 „Was tut der Agent gerade“): `{"type":"tool","session","tool":"Bash","target":"Tests laufen lassen"}`. Quelle: der Claude-Hook
  `PreToolUse` (`hc-hook claude`, Eintrag in `examples/claude-settings.json`). **`target` ist nie Inhalt:** bei Read/Edit/Write nur der Dateiname (kein Ordner), bei
  Bash die `description`, die Claude selbst schreibt, sonst nur das Programm (nie die Argumente: dort stehen Kennwörter), bei WebFetch nur der Rechnername, bei Glob das Muster,
  bei Task die Kurzbeschreibung, sonst leer (`hook.tool_target`, getestet). Das Ereignis geht **nur an verbundene Apps, nicht in den Wiederholpuffer** (500 Ereignisse):
  ein langer Zug würde sonst Karten und Nachrichten verdrängen. Keine Benachrichtigung, kein Journal.
  Wirkung auf den Zustand: ein startendes Werkzeug beweist, dass der Zug läuft: `waiting` (nach einem `reply` mitten im Zug, nach einer beantworteten Karte) wird wieder `working`.
  Ignoriert wird es nach Zugende (`ready`/`done`: ein spätes Ereignis), bei beendeter Sitzung und solange eine **Freigabe-Karte** (Relay/Hook) offen ist.
* **`state.outcome`** (W2): nur wenn ein Zug nicht mit `Stop` endete: `"failed"` (Hook `StopFailure`) oder `"aborted"` (Hook `Interrupt`, oder `stop` der App). Fehlt das Feld: normales Ende (`done`).
  `hc-hook` schickt das Ereignis weiter als `ready` und hängt `outcome` an: ein älterer Dienst versteht `ready` wie früher.
* **`cards`** in `session`- und `state`-Ereignissen und im Snapshot: Anzahl offener Karten der Sitzung. Ändert sich nur die Zahl, kommt ein `state`-Ereignis mit unverändertem `state`.
  **Statusfehler:** `ask` (blockiert nicht) setzt den Zustand nicht mehr auf `waiting`, sobald der Dienst einen Hook-Zustand kennt (ohne Hooks gilt die alte Regel,
  sonst käme nie ein „fertig“); der Zustand ist also `working`, solange der Agent arbeitet, und die App zeigt die offene Karte als eigenes Zeichen (`cards > 0`).
  Eine **Freigabe über das Relay** (der Aufruf wartet wirklich) setzt `waiting`.
* **Antwort einer Karte mit Auswahl und Text**: `choose` mit `selected` **und** `custom` ergibt als Text für den Agenten `"<Auswahl1>; <Auswahl2> — <Text>"`
  (`protocol.answer_text`); bisher kam bei beidem nur der Text an (`daemon._choose_channel`: `custom or labels`). Beginnt `custom` bereits mit den angehakten Beschriftungen
  (so schickt es App 0.9.2: alles in `custom`, `selected` leer), wird es **unverändert** durchgereicht. Nur Auswahl: `"A, B"` wie bisher. Bei der Hook-Frage (AskUserQuestion) `"A,B — Text"`.
  `choice_resolved` trägt weiter `selected` und `custom` getrennt.

## 8. Was die App dafür braucht (Kurzliste)

1. SSH-Tunnel-Weiterleitung `127.0.0.1:lokal -> 127.0.0.1:7437` auf dem Server; Token im Keystore pro Server.
2. SSE-Leser (HTTP-GET ohne Timeout, Zeilen `data: `), Wiederverbinden mit `Last-Event-ID`, Karten nach `card` entduplizieren.
3. Karten-Ansicht: Knöpfe je `options[]`, Häkchen bei `multi`, „Eigene Antwort“ bei `allow_custom` (Textfeld mit Fokus, erst mit „Senden“),
   nach `choice_resolved` markierte Antwort stehen lassen; Fehler `select_failed/menu_changed` als „Menü hat sich geändert“ zeigen. Karten mit `actionable:false` nur anzeigen („Claude wartet im Terminal auf deine Wahl“) und per Tipp die Terminal-Ansicht öffnen; `approvals:"terminal"` als „Freigaben nur im Terminal“ kennzeichnen; `key` nur aus der Terminal-Ansicht mit `terminal_view:true`.
4. Zustand je Sitzung aus `state` (Senden-Pfeil ↔ Stopp-Viereck bei `working`; Stopp = `{"type":"stop"}`).
5. Terminal-Ansicht ein/aus (Standard aus). Auswahlkarten immer, auch bei ausgeblendetem Terminal. Unerkanntes Menü: `GET /v1/screen`
   + Tasten (`key`) darunter.
6. Benachrichtigung: UnifiedPush-/ntfy-Empfänger (URL einstellbar); bei `mode:"unifiedpush"` Nutzlast lokal in Text umsetzen.
7. Tresor: **nicht** über diesen Dienst. Zugangsdaten gehen nie über Chat/Kanal, sondern per eigener SSH-Verbindung in die `.env`.
8. Anmelden: die App meldet nichts an. Sitzungen erscheinen, sobald `hc-run` sie angemeldet hat. Eine tmux-Sitzung „auswählen“
   gibt es nicht mehr; ein Befehl `attach` wird abgelehnt (Abschnitt 4). Wer ein Werkzeug ohne `hc-run` startet, ist für die App unsichtbar.

## 9. Versionierung

`v` im Objekt. Der Dienst lehnt Objekte mit anderem `v` ab (`unsupported_version`). Unbekannte Felder in
Befehlen werden ignoriert, unbekannte Ereignistypen/Felder muss die App ignorieren. Nicht rückwärtskompatible
Änderungen erhöhen `v` und `protocol` in `/v1/hello`.

## 10. Schnell ausprobieren (ohne App)

```
T=$(hc-channeld token)       # nur auf dem Server, Token nicht weitergeben
curl -N -H "Authorization: Bearer $T" http://127.0.0.1:7437/v1/events
hc-run work -- claude          # in einem zweiten Terminal; meldet die Sitzung hc-work an
curl -H "Authorization: Bearer $T" -d '{"v":1,"type":"message","session":"work","text":"hallo"}' http://127.0.0.1:7437/v1/send
```
