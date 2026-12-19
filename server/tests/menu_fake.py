"""Stand-in for an agent TUI, run inside a throw-away tmux session by test_tmux_real.

usage: menu_fake.py SCREEN.txt RESULT_FILE [deaf]
Prints the saved screen, moves the pointer on Up/Down, on Enter writes the chosen number to
RESULT_FILE and clears the menu. 'deaf' ignores all keys (menu never goes away).
"""
import os
import re
import sys
import termios
import time
import tty

screen = open(sys.argv[1], encoding="utf-8").read().splitlines()
result, deaf = sys.argv[2], len(sys.argv) > 3
OPT = re.compile(r"^[│ ]*[❯ ] (\d+)\. ")
idx = [i for i, l in enumerate(screen) if OPT.match(l)]
ptr = next(k for k, i in enumerate(idx) if "❯" in screen[i])


def render():
    out = ["\033[2J\033[H"]
    for i, l in enumerate(screen):
        if i in idx:
            m = re.search(r"\d+\. ", l)
            mark = "❯" if idx.index(i) == ptr else " "
            l = l[:m.start() - 2] + mark + l[m.start() - 1:]
        out.append(l + "\r\n")
    sys.stdout.write("".join(out))
    sys.stdout.flush()


fd = sys.stdin.fileno()
old = termios.tcgetattr(fd)
tty.setraw(fd)
try:
    render()
    done = False
    while not done:
        data = os.read(fd, 64)
        if deaf:
            continue
        for tok in re.findall(rb"\x1b\[[AB]|\x1bO[AB]|\r|.", data, re.S):  # a burst holds several keys
            if tok in (b"\x1b[B", b"\x1bOB"):
                ptr = min(ptr + 1, len(idx) - 1)
                render()
            elif tok in (b"\x1b[A", b"\x1bOA"):
                ptr = max(ptr - 1, 0)
                render()
            elif tok == b"\r":
                open(result, "w").write(str(ptr + 1))
                sys.stdout.write("\033[2J\033[Hchosen %d\r\n> \r\n" % (ptr + 1))
                sys.stdout.flush()
                done = True
                break
    time.sleep(60)  # like a real TUI: stay alive, the test kills the session
finally:
    termios.tcsetattr(fd, termios.TCSADRAIN, old)
