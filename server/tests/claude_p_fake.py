"""A stand-in for a second Claude Code with the same hooks (`claude -p` from the Bash tool, a teammate, another Claude in the same window): it
inherits HC_SESSION/HC_SECRET, runs `hc-hook claude` for the events given and ends WITHOUT SessionEnd (time-out, abort), unless the last
argument is `SessionEnd`. argv: name secret socket ctl hold(seconds, 0 = end at once) event..."""
import json
import os
import subprocess
import sys
import time

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
name, secret, sock, hold = sys.argv[1:5]
env = {**os.environ, "HC_SESSION": name, "HC_SECRET": secret, "HC_SOCKET": sock, "PYTHONPATH": ROOT, "HC_NO_USAGE": "1"}
py = os.path.realpath(sys.executable)
for ev in sys.argv[5:]:
    subprocess.run(["sh", "-c", "%s -m hcchannel.hook claude" % py], input=json.dumps({"hook_event_name": ev}).encode(), env=env, cwd=ROOT,
                   capture_output=True)
    time.sleep(0.2)
time.sleep(float(hold))
