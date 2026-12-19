"""Findings of the security review R1 (13.12.2026): token, HTTP framing, unix socket scope, redirects, private dirs,
installer wrappers, systemd unit. Each test was red before its fix."""
import io
import json
import os
import re
import shutil
import socket
import stat
import subprocess
import sys
import tempfile
import threading
import unittest
from http.server import BaseHTTPRequestHandler, HTTPServer
from unittest import mock

from hcchannel import client, config, daemon, notify
from hcchannel.notify import Notifier
from tests.helpers import HERE, FakeTmux, clean_env

ROOT = os.path.dirname(HERE)
TOKEN = "t" * 40


def tmpdir(test):
    d = tempfile.mkdtemp(prefix="hc-test-hard-")
    test.addCleanup(shutil.rmtree, d, True)
    return d


class TokenTests(unittest.TestCase):
    def test_empty_or_short_token_file_is_an_error_not_an_open_door(self):
        d = tmpdir(self)
        cfg = config.load("/nonexistent")
        cfg["token_file"] = os.path.join(d, "token")
        for content in ("", "\n", "abc\n", "x" * 31):
            with open(cfg["token_file"], "w") as f:
                f.write(content)
            for create in (False, True):
                with self.assertRaises(SystemExit, msg=repr(content)):
                    config.read_token(cfg, create=create)

    def test_created_token_is_long_private_and_complete(self):
        d = tmpdir(self)
        cfg = config.load("/nonexistent")
        cfg["token_file"] = os.path.join(d, "t", "token")
        tok = config.read_token(cfg, create=True)
        self.assertGreaterEqual(len(tok), 32)
        self.assertEqual(stat.S_IMODE(os.stat(cfg["token_file"]).st_mode), 0o600)
        self.assertEqual(config.read_token(cfg), tok)

    def test_token_file_readable_by_others_is_tightened_and_reported(self):
        d = tmpdir(self)
        cfg = config.load("/nonexistent")
        cfg["token_file"] = os.path.join(d, "token")
        with open(cfg["token_file"], "w") as f:
            f.write("t" * 43 + "\n")
        os.chmod(cfg["token_file"], 0o644)
        with mock.patch("sys.stderr", io.StringIO()) as err:
            self.assertEqual(config.read_token(cfg), "t" * 43)
        self.assertEqual(stat.S_IMODE(os.stat(cfg["token_file"]).st_mode), 0o600)
        self.assertIn("0644", err.getvalue())

    def test_serve_refuses_empty_or_short_token(self):
        d = tmpdir(self)
        cfg = config.load("/nonexistent")
        cfg["listen"]["port"] = 0
        cfg["unix"] = os.path.join(d, "s", "c.sock")
        for bad in ("", "short", "x" * 31):
            with self.assertRaises(SystemExit, msg=repr(bad)):
                daemon.serve(cfg, notifier=Notifier({}), token=bad)

    def test_a_server_that_somehow_has_an_empty_token_rejects_everything(self):
        hub = daemon.Hub(config.load("/nonexistent"), None, FakeTmux())
        srv = daemon.TcpServer(("127.0.0.1", 0), hub, "")
        threading.Thread(target=srv.serve_forever, daemon=True).start()
        self.addCleanup(srv.server_close)
        self.addCleanup(srv.shutdown)
        for auth in ("Authorization: Bearer \r\n", ""):
            r = raw(srv.server_address[1], ("GET /v1/hello HTTP/1.1\r\nHost: 127.0.0.1\r\n%sConnection: close\r\n\r\n" % auth).encode())
            self.assertNotIn(b" 200 ", r.split(b"\r\n")[0], r)


def raw(port, data, wait=3.0):
    s = socket.create_connection(("127.0.0.1", port), timeout=3)
    s.sendall(data)
    s.settimeout(wait)
    out = b""
    try:
        while True:
            c = s.recv(4096)
            if not c:
                break
            out += c
    except socket.timeout:
        out += b"[client timed out waiting for the server]"
    finally:
        s.close()
    return out


class HttpTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.mkdtemp(prefix="hc-test-hard-")
        cfg = config.load("/nonexistent")
        cfg["listen"]["port"] = 0
        cfg["unix"] = os.path.join(cls.tmp, "s", "c.sock")
        cls.hub, cls.tcp, cls.unix, cls.stop, _ = daemon.serve(cfg, notifier=Notifier({}), token=TOKEN)
        cls.hub.tmux = FakeTmux()
        cls.port = cls.tcp.server_address[1]

    @classmethod
    def tearDownClass(cls):
        cls.stop.set()
        for s in (cls.tcp, cls.unix):
            s.stopping = True
            s.shutdown()
            s.server_close()
        shutil.rmtree(cls.tmp, True)

    H = "Authorization: Bearer %s\r\n" % TOKEN

    def post(self, headers, body=b""):
        return raw(self.port, ("POST /v1/send HTTP/1.1\r\nHost: 127.0.0.1\r\n" + self.H + headers + "\r\n").encode() + body)

    def test_ipv6_loopback_host_header_is_accepted(self):
        for host in ("[::1]", "[::1]:%d" % self.port, "localhost", "127.0.0.1:1"):
            r = raw(self.port, ("GET /v1/hello HTTP/1.1\r\nHost: %s\r\n%sConnection: close\r\n\r\n" % (host, self.H)).encode())
            self.assertTrue(r.startswith(b"HTTP/1.1 200"), (host, r[:60]))
        r = raw(self.port, ("GET /v1/hello HTTP/1.1\r\nHost: [::1]evil\r\n%sConnection: close\r\n\r\n" % self.H).encode())
        self.assertTrue(r.startswith(b"HTTP/1.1 403"), r[:60])

    def test_bad_content_length_is_a_400_not_a_hang(self):
        for cl in ("abc", "-1", "1e3", "99999999999999999999", " "):
            r = self.post("Content-Length: %s\r\nConnection: close\r\n" % cl)
            self.assertTrue(r.startswith(b"HTTP/1.1 400"), (cl, r[:80]))

    def test_deeply_nested_json_is_a_400(self):
        body = b"[" * 100000
        r = self.post("Content-Length: %d\r\nConnection: close\r\n" % len(body), body)
        self.assertTrue(r.startswith(b"HTTP/1.1 400"), r[:80])
        body = b'{"a":' * 5000 + b"1" + b"}" * 5000
        r = self.post("Content-Length: %d\r\nConnection: close\r\n" % len(body), body)
        self.assertTrue(r.startswith(b"HTTP/1.1 400"), r[:80])

    def test_nesting_deeper_than_32_levels_is_refused_as_bad_json(self):
        body = b"[" * 100 + b"]" * 100
        r = self.post("Content-Length: %d\r\nConnection: close\r\n" % len(body), body)
        self.assertTrue(r.startswith(b"HTTP/1.1 400") and b"bad_json" in r, r[:200])
        body = b'{"v":1,"type":"ping","x":"' + b"[" * 100 + b'"}'  # brackets inside a string do not count
        r = self.post("Content-Length: %d\r\nConnection: close\r\n" % len(body), body)
        self.assertTrue(r.startswith(b"HTTP/1.1 200"), r[:200])

    def test_connections_have_a_default_timeout(self):
        self.assertTrue(0 < daemon.Handler.timeout <= 60, daemon.Handler.timeout)

    def test_stalled_request_is_cut_off_by_a_timeout(self):
        with mock.patch.object(daemon.Handler, "timeout", 1):
            r = self.post("Content-Length: 100\r\n", b'{"v":1')  # promised 100 bytes, sent 6, then silence
        self.assertNotIn(b"client timed out", r)

    def unix_request(self, method, path, body=None, token=None):
        c = client.UnixConn(self.unix.path)
        h = {"Content-Type": "application/json"}
        if token:
            h["Authorization"] = "Bearer " + token
        c.request(method, path, json.dumps(body).encode() if body is not None else None, h)
        r = c.getresponse()
        data = r.read()
        c.close()
        return r.status, data

    def test_unix_socket_serves_the_app_api_only_with_the_token(self):
        for method, path, body in (("POST", "/v1/send", {"v": 1, "type": "ping"}), ("GET", "/v1/hello", None),
                                   ("GET", "/v1/screen?session=x", None), ("GET", "/v1/events", None)):
            self.assertEqual(self.unix_request(method, path, body)[0], 401, path)
        s, b = self.unix_request("POST", "/v1/send", {"v": 1, "type": "ping"}, token=TOKEN)
        self.assertEqual(s, 200)
        # what the local clients need stays open: enroll, hook, agent
        self.assertEqual(self.unix_request("POST", "/v1/hook", {"type": "hook"})[0], 400)
        self.assertEqual(self.unix_request("POST", "/v1/enroll", {"type": "enroll"})[0], 400)

    def test_agent_stream_is_not_reachable_over_tcp(self):
        r = raw(self.port, ("GET /v1/agent/stream?session=a&reg=%s HTTP/1.1\r\nHost: 127.0.0.1\r\n%sConnection: close\r\n\r\n"
                            % ("a" * 24, self.H)).encode())
        self.assertTrue(r.startswith(b"HTTP/1.1 403"), r[:80])
        self.assertIn(b"unix_socket_only", r)


class NotifyTests(unittest.TestCase):
    def test_redirects_are_not_followed_and_the_token_is_not_forwarded(self):
        seen = {}

        class B(BaseHTTPRequestHandler):
            def do_POST(s):
                seen["B"] = s.headers.get("Authorization", "no header")
                s.send_response(200)
                s.end_headers()

            do_GET = do_POST
            log_message = lambda *a: None  # noqa: E731
        b = HTTPServer(("127.0.0.1", 0), B)

        class A(BaseHTTPRequestHandler):
            def do_POST(s):
                seen["A"] = s.headers.get("Authorization")
                s.send_response(302)
                s.send_header("Location", "http://127.0.0.1:%d/internal" % b.server_address[1])
                s.end_headers()
            log_message = lambda *a: None  # noqa: E731
        a = HTTPServer(("127.0.0.1", 0), A)
        for srv in (a, b):
            threading.Thread(target=srv.serve_forever, daemon=True).start()
            self.addCleanup(srv.server_close)
            self.addCleanup(srv.shutdown)
        n = Notifier({"url": "http://127.0.0.1:%d/topic" % a.server_address[1], "token": "SECRETTOKEN", "lang": "en"})
        n.send(("done", "Done", ""), {"type": "done"})
        self.assertEqual(seen.get("A"), "Bearer SECRETTOKEN")
        self.assertNotIn("B", seen)

    def test_only_https_or_http_to_localhost(self):
        sent = []
        post = lambda url, data, headers: sent.append(url)  # noqa: E731
        for url, ok in (("https://ntfy.example/t", True), ("http://127.0.0.1:8080/t", True), ("http://localhost/t", True),
                        ("http://[::1]:8080/t", True), ("http://ntfy.example/t", False), ("http://127.0.0.1.evil.example/t", False),
                        ("file:///etc/passwd", False), ("ftp://x/t", False), ("//x/t", False), ("", False)):
            sent.clear()
            Notifier({"url": url, "token": "T"}, post=post).send(("done", "Done", ""), {"type": "done"})
            self.assertEqual(bool(sent), ok, url)


class PrivateDirTests(unittest.TestCase):
    def test_runtime_dir_must_be_private_and_ours(self):
        d = tmpdir(self)
        sub = os.path.join(d, "hc-run")
        os.mkdir(sub, 0o755)
        os.chmod(sub, 0o755)
        with self.assertRaises(PermissionError):
            config.check_private_dir(sub)
        os.chmod(sub, 0o700)
        config.check_private_dir(sub)
        with mock.patch("os.getuid", return_value=os.getuid() + 1), self.assertRaises(PermissionError):
            config.check_private_dir(sub)
        link = os.path.join(d, "link")
        os.symlink(sub, link)
        with self.assertRaises(PermissionError):
            config.check_private_dir(link)

    def test_daemon_refuses_a_socket_dir_in_a_shared_place(self):
        d = tmpdir(self)
        pub = os.path.join(d, "pub")
        os.mkdir(pub)
        os.chmod(pub, 0o777)
        hub = daemon.Hub(config.load("/nonexistent"), None, FakeTmux())
        with self.assertRaises(SystemExit):
            daemon.UnixServer(os.path.join(pub, "c.sock"), hub, TOKEN)
        self.assertFalse(os.path.exists(os.path.join(pub, "c.sock")))

    def test_client_does_not_talk_to_a_socket_in_a_foreign_dir(self):
        d = tmpdir(self)
        pub = os.path.join(d, "pub")
        os.mkdir(pub)
        os.chmod(pub, 0o777)
        cfg = {**config.load("/nonexistent"), "unix": os.path.join(pub, "c.sock")}
        env = {k: v for k, v in os.environ.items() if k != "HC_SOCKET"}
        with mock.patch.dict("os.environ", env, clear=True), mock.patch.object(client.config, "load", return_value=cfg):
            with self.assertRaises(PermissionError):
                client.sock_path()


class InstallTests(unittest.TestCase):
    def test_wrappers_do_not_import_from_the_current_directory(self):
        d = tmpdir(self)
        lib, bin_, conf, work = (os.path.join(d, x) for x in ("lib", "bin", "conf", "work"))
        os.mkdir(work)
        marker = os.path.join(d, "PLANTED-RAN")
        with open(os.path.join(work, "json.py"), "w") as f:  # an attacker's json.py in the project directory
            f.write("open(%r, 'w').write('pwned')\nraise SystemExit(0)\n" % marker)
        env = clean_env(HC_LIB=lib, HC_BIN=bin_, HC_CONFIG_DIR=conf, HOME=d)
        r = subprocess.run(["sh", os.path.join(ROOT, "install.sh"), "--no-service"], env=env, cwd=d,
                           capture_output=True, text=True, timeout=60)
        self.assertEqual(r.returncode, 0, r.stderr)
        run_env = {**env, "HC_SOCKET": os.path.join(d, "none.sock")}
        run_env.pop("HC_SECRET", None)
        h = subprocess.run([os.path.join(bin_, "hc-hook"), "aider"], env=run_env, cwd=work, capture_output=True,
                           text=True, timeout=30)
        self.assertFalse(os.path.exists(marker), "json.py from the current directory was executed")
        self.assertEqual(h.returncode, 0, h.stderr)
        self.assertIn("hc-run", h.stderr)          # the real hook module ran (and found no secret)
        t = subprocess.run([os.path.join(bin_, "hc-channeld"), "token"], env=run_env, cwd=work, capture_output=True,
                           text=True, timeout=30)
        self.assertGreaterEqual(len(t.stdout.strip()), 32, t.stderr)
        self.assertFalse(os.path.exists(marker))
        for w in ("hc-channeld", "hc-mcp", "hc-hook", "hc-menu", "hc-run"):
            body = open(os.path.join(bin_, w)).read()
            self.assertRegex(body, r"python\S* -I ", w)


class SystemdUnitTests(unittest.TestCase):
    def test_unit_is_hardened(self):
        unit = open(os.path.join(ROOT, "systemd", "hc-channeld.service")).read()
        for line in ("UMask=0077", "NoNewPrivileges=true", "ProtectSystem=strict", "PrivateTmp=false",
                     "-%h/.local/share/harness-control/inbox", "-%h/.local/share/harness-control/outbox"):
            self.assertIn(line, unit)
        for line in ("PrivateDevices=true", "ProtectKernelTunables=true", "ProtectKernelModules=true",
                     "ProtectControlGroups=true", "RestrictNamespaces=true", "LockPersonality=true",
                     "RestrictRealtime=true", "RestrictSUIDSGID=true", "CapabilityBoundingSet=",
                     "SystemCallArchitectures=native", "ProtectHostname=true", "ProtectClock=true"):
            self.assertIn(line, unit)


if __name__ == "__main__":
    unittest.main()
