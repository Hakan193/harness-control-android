#!/bin/sh
# Harness Control channel service: user install, no root.
#   ./install.sh                 install + start the systemd user service
#   ./install.sh --no-service    install only (start with: hc-channeld run)
#   ./install.sh --uninstall     remove program and service (keeps ~/.config/harness-control)
#   ./install.sh --workdirs DIR[:DIR...]   folders the service may write (turn diff, undo); default $HOME, kept on re-install
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
LIB="${HC_LIB:-$HOME/.local/share/harness-control/lib}"
BIN="${HC_BIN:-$HOME/.local/bin}"
UNIT_DIR="$HOME/.config/systemd/user"
CONF="${HC_CONFIG_DIR:-$HOME/.config/harness-control}"
mode=install
workdirs="${HC_WORKDIRS:-}"
while [ $# -gt 0 ]; do
  a=$1; shift
  case "$a" in
    --workdirs) [ $# -gt 0 ] || { echo "--workdirs needs DIR[:DIR...]" >&2; exit 2; }; workdirs=$1; shift ;;
    --no-service) mode=noservice ;;
    --uninstall) mode=uninstall ;;
    -h|--help) sed -n '2,6p' "$0"; exit 0 ;;
    *) echo "unknown option: $a" >&2; exit 2 ;;
  esac
done

if [ "$mode" = uninstall ]; then
  command -v systemctl >/dev/null 2>&1 && systemctl --user disable --now hc-channeld.service 2>/dev/null || true
  rm -f "$UNIT_DIR/hc-channeld.service" "$UNIT_DIR/hc-channeld.service.d/workdirs.conf" "$BIN/hc-channeld" "$BIN/hc-mcp" "$BIN/hc-hook" "$BIN/hc-menu" "$BIN/hc-run" "$BIN/hc-statusline"
  rmdir "$UNIT_DIR/hc-channeld.service.d" 2>/dev/null || true
  rm -rf "$LIB"
  command -v systemctl >/dev/null 2>&1 && systemctl --user daemon-reload 2>/dev/null || true
  echo "removed. Config and token kept in $CONF"
  exit 0
fi

command -v python3 >/dev/null || { echo "python3 is required" >&2; exit 1; }
python3 -c 'import sys; sys.exit(sys.version_info < (3, 9))' || { echo "Python >= 3.9 is required" >&2; exit 1; }
command -v tmux >/dev/null || echo "note: tmux not found; terminal menus and the tmux fallback need it" >&2

PY=$(command -v python3)
mkdir -p "$LIB" "$BIN" "$CONF"
chmod 700 "$CONF"
# files between the app and Claude (the unit may write only here): uploads and copies of what Claude sends
DATA=$(dirname "$LIB")
mkdir -p "$DATA/inbox" "$DATA/outbox"
chmod 700 "$DATA/inbox" "$DATA/outbox"
rm -rf "$LIB/hcchannel"
cp -r "$HERE/hcchannel" "$LIB/hcchannel"
find "$LIB" -name __pycache__ -type d -prune -exec rm -rf {} + 2>/dev/null || true
for pair in hc-channeld:hcchannel.daemon hc-mcp:hcchannel.mcp_shim hc-hook:hcchannel.hook hc-menu:hcchannel.menus hc-run:hcchannel.run hc-statusline:hcchannel.statusline; do
  name=${pair%%:*}; mod=${pair#*:}
  # -I: isolated mode, neither the current directory nor PYTHONPATH reach sys.path (a json.py in the project must not run
  # inside the hook with HC_SECRET); our library directory is put on the path by hand. Absolute python path.
  printf '#!/bin/sh\nexec %s -I -c '"'"'import runpy, sys; l, m = sys.argv[1:3]; sys.path.insert(0, l); sys.argv[:3] = [m]; runpy.run_module(m, run_name="__main__")'"'"' "%s" %s "$@"\n' "$PY" "$LIB" "$mod" > "$BIN/$name"
  chmod 755 "$BIN/$name"
done

# token (0600) is created here once; it is never printed by this script
HC_CONFIG_DIR="$CONF" "$BIN/hc-channeld" init

if [ "$mode" = install ]; then
  if command -v systemctl >/dev/null 2>&1 && systemctl --user show-environment >/dev/null 2>&1; then
    mkdir -p "$UNIT_DIR/hc-channeld.service.d"
    cp "$HERE/systemd/hc-channeld.service" "$UNIT_DIR/hc-channeld.service"
    # The unit keeps /home read-only; the turn snapshot (diff chip) and "undo" write into the repositories of the working folders.
    # $CONF/workdirs (one folder per line) is the list, hc-run warns when a session starts outside it. A new list: install again.
    if [ -n "$workdirs" ]; then
      printf '%s\n' "$workdirs" | tr ':' '\n' | sed '/^$/d' > "$CONF/workdirs.new"
    elif [ -s "$CONF/workdirs" ]; then
      cp "$CONF/workdirs" "$CONF/workdirs.new"
    else
      printf '%s\n' "$HOME" > "$CONF/workdirs.new"
    fi
    while IFS= read -r d; do
      case "$d" in /*) ;; *) echo "--workdirs: absolute folders only: $d" >&2; rm -f "$CONF/workdirs.new"; exit 2 ;; esac
      case "$d" in *[[:space:]]*|*\"*|*\'*|*\\*) echo "--workdirs: no spaces, quotes or backslashes: $d" >&2; rm -f "$CONF/workdirs.new"; exit 2 ;; esac
    done < "$CONF/workdirs.new"
    mv "$CONF/workdirs.new" "$CONF/workdirs"
    { echo "[Service]"; printf 'ReadWritePaths='; while IFS= read -r d; do printf -- '-%s ' "$d"; done < "$CONF/workdirs"; echo; } > "$UNIT_DIR/hc-channeld.service.d/workdirs.conf"
    systemctl --user daemon-reload
    systemctl --user enable hc-channeld.service
    systemctl --user restart hc-channeld.service   # an update must run the new code, not keep the old process
    echo "service started: systemctl --user status hc-channeld"
    echo "to keep it running after logout (may ask for authorisation): loginctl enable-linger $USER"
  else
    echo "no systemd user session found: start it with  hc-channeld run" >&2
  fi
fi

case ":$PATH:" in *":$BIN:"*) ;; *) echo "note: add $BIN to PATH (Claude Code must find hc-mcp and hc-hook)" >&2 ;; esac
cat <<MSG

Next steps (see README.md):
  1. Show the app token once, on a screen only you can see:   hc-channeld token
  2. Claude Code: add examples/mcp.json to your project .mcp.json and examples/claude-settings.json hooks.
  3. Start the harness with hc-run:  hc-run work -- claude --dangerously-load-development-channels server:harness-control
MSG
