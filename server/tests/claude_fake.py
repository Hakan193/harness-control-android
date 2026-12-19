"""A stand-in for Claude Code in the tests of "Ende sicher erkennen": started under the program name `claude` (a symlink), it starts hc-mcp
(the shim) as its child, speaks the start of the MCP dialogue, and then does what files next to `ctl` tell it:
  ctl.exit      -> ends
  ctl.killshim  -> kills its shim (an MCP crash), goes on living
  ctl.hook      -> runs `hc-hook claude` the way Claude Code does (through `sh -c`), the first line of the file is the hook event
ctl.pid has its own pid. argv: name secret socket ctl mode ; mode `direct` = the shim is the child, `shell` = `sh -c "shim; true"` in between (the shell does not exec)."""
import json
import os
import subprocess
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
name, secret, sock, ctl, mode = sys.argv[1:6]
env = {**os.environ, "HC_SESSION": name, "HC_SECRET": secret, "HC_SOCKET": sock, "PYTHONPATH": ROOT, "HC_NO_USAGE": "1"}
py = os.path.realpath(sys.executable)
cmd = [py, "-m", "hcchannel.mcp_shim"]
if mode == "shell":
    cmd = ["sh", "-c", "%s -m hcchannel.mcp_shim; true" % py]
with open(ctl + ".pid", "w") as f:
    f.write(str(os.getpid()))
shim = subprocess.Popen(cmd, stdin=subprocess.PIPE, stdout=subprocess.DEVNULL, env=env, cwd=ROOT)
for m in ({"jsonrpc": "2.0", "id": 1, "method": "initialize", "params": {"protocolVersion": "2025-11-25"}},
          {"jsonrpc": "2.0", "method": "notifications/initialized"}):
    shim.stdin.write((json.dumps(m) + "\n").encode())
    shim.stdin.flush()
while True:
    if os.path.exists(ctl + ".exit"):
        sys.exit(0)
    if os.path.exists(ctl + ".killshim"):
        os.unlink(ctl + ".killshim")
        subprocess.run(["pkill", "-KILL", "-P", str(shim.pid)])   # the shell variant: the python child of the shell
        shim.kill()
    if os.path.exists(ctl + ".hook"):
        with open(ctl + ".hook") as f:
            event = f.read().strip()
        os.unlink(ctl + ".hook")
        payload = json.dumps({"hook_event_name": event})
        subprocess.run(["sh", "-c", "%s -m hcchannel.hook claude" % py], input=payload.encode(), env=env, cwd=ROOT, capture_output=True)
    time.sleep(0.05)
