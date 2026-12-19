import atexit
import os
import shutil
import tempfile

# The suite never touches the real home: files dir, config dir and the repeat memory (recent.json) of a test hub would otherwise land in
# ~/.local/share/harness-control, the folder of the running service.
os.environ["HOME"] = tempfile.mkdtemp(prefix="hc-test-home-")
atexit.register(shutil.rmtree, os.environ["HOME"], True)
