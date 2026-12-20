# Contributing

Thanks for looking. Small, focused pull requests are easiest to review.

- **Build and test** as described in the README ("Build"). Run `./gradlew testDebugUnitTest` for the app (on 0.9.5 one test fails, see "Known limitations" in the README; please do not add another) and
  `cd server && python3 -m unittest discover -s tests -t .` for the channel service. A change without a test that was red before the fix is unlikely to be merged.
- **Run the service tests in a clean environment.** If a real tmux server named `hc` runs on your machine, some tests find its sessions and stop at their own safety check. Use
  `env -u TMUX -u TMUX_PANE -u HC_SESSION -u HC_SECRET HOME=$(mktemp -d) XDG_CONFIG_HOME=$(mktemp -d) TMUX_TMPDIR=$(mktemp -d) PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s tests -t .` in `server/`.
- **Never test against a real server or real keys.** Integration tests need a throwaway SSH server; the service tests start their own tmux server.
- **Keep the service dependency-free.** `server/` uses the Python standard library only. A new dependency in the app needs a licence that is compatible with Apache-2.0 (no GPL or AGPL). Add its licence text and copyright line to `THIRD_PARTY_LICENSES.md` and `NOTICE`.
- **No secrets, no personal data** in code, tests, screenshots or fixtures. Use example addresses (`192.0.2.x`, `example.org`) and dummy keys.
- **Comments say why**, not what. Keep the existing style, and do not mix refactoring into a fix.
- **Strings** live in the resource files for English and German; add both.
- By sending a contribution you agree that it is licensed under Apache-2.0 (section 5 of the licence).

Security problems: do not open a public issue, see [SECURITY.md](SECURITY.md).
