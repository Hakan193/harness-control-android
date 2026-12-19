"""Files in both directions. Every lock has a test that was red first: upload names and types, size and quota, the
session folder, what Claude may send (realpath into the working folder / its inbox, never secrets), download binding."""
import http.client
import io
import json
import os
import queue
import shutil
import stat
import tempfile
import threading
import time
import unittest
import unittest.mock

from hcchannel import config, daemon, files
from hcchannel.notify import Notifier
from hcchannel.protocol import ProtocolError
from tests.helpers import FakeTmux, enroll
from tests.test_daemon import events, make_hub

PNG = b"\x89PNG\r\n\x1a\n" + b"\x00" * 24
JPG = b"\xff\xd8\xff\xe0" + b"\x00" * 20
WEBP = b"RIFF\x24\x00\x00\x00WEBPVP8 " + b"\x00" * 16


def code(fn, *a, **kw):
    try:
        fn(*a, **kw)
    except ProtocolError as e:
        return e.code
    return None


class Reader:
    """Stands in for the request body and remembers how it was read (streaming, no full load)."""

    def __init__(self, data):
        self.b, self.asked = io.BytesIO(data), []

    def __call__(self, n):
        self.asked.append(n)
        return self.b.read(n)


class Base(unittest.TestCase):
    def setUp(self):
        self.tmp = os.path.realpath(tempfile.mkdtemp(prefix="hc-test-files-"))
        self.addCleanup(shutil.rmtree, self.tmp, True)
        self.work = os.path.join(self.tmp, "home", "bots", "one")
        os.makedirs(self.work)
        self.hub, _ = make_hub()
        self.hub.cfg["files"] = {**self.hub.cfg["files"], "dir": os.path.join(self.tmp, "state")}
        self.hub.home = os.path.join(self.tmp, "home")
        self.sec = enroll(self.hub, "main", path=self.work)
        self.q = queue.Queue()
        self.hub.stream_opened("main", self.q)

    def outbox(self):
        d = os.path.join(self.tmp, "state", "outbox", "main")
        return os.listdir(d) if os.path.isdir(d) else []

    def put(self, name, data, base=None):
        p = os.path.join(base or self.work, name)
        os.makedirs(os.path.dirname(p), exist_ok=True)
        with open(p, "wb") as f:
            f.write(data)
        return p


class SanitizeAndSniffTests(unittest.TestCase):
    def test_names_are_plain(self):
        for raw in ("../../etc/passwd", "..\\..\\x", "/etc/passwd", "a/b/c.txt", ".hidden", "...", "", None, "x\x00y\nz", "ä ö ü.png",
                    "C:\\Users\\a\\b.png", "a" * 500):
            n = files.sanitize_name(raw)
            self.assertRegex(n, r"^[A-Za-z0-9._ -]{1,60}\Z", repr(raw))
            self.assertNotIn("/", n)
            self.assertFalse(n.startswith(".") or ".." in n, repr(raw))
        self.assertEqual(files.sanitize_name("../../etc/passwd"), "passwd")
        self.assertEqual(files.sanitize_name("photo 1.JPG"), "photo 1")

    def test_the_type_comes_from_the_first_bytes_never_from_the_name(self):
        self.assertEqual(files.sniff(PNG), ("image/png", ".png", True))
        self.assertEqual(files.sniff(JPG), ("image/jpeg", ".jpg", True))
        self.assertEqual(files.sniff(b"GIF89a" + b"\0" * 8), ("image/gif", ".gif", True))
        self.assertEqual(files.sniff(WEBP), ("image/webp", ".webp", True))
        self.assertEqual(files.sniff(b"%PDF-1.7\n"), ("application/pdf", ".pdf", False))
        self.assertEqual(files.sniff("Grüße\n".encode()), ("text/plain", ".txt", False))
        self.assertEqual(files.sniff(b"\x7fELF\x02\x01\x01\x00" + b"\x00" * 8), ("application/octet-stream", ".bin", False))
        self.assertEqual(files.sniff(b"<html><script>alert(1)</script>"), ("text/plain", ".txt", False))   # never served as html


class UploadTests(Base):
    def test_upload_lands_in_the_session_inbox_private_and_with_a_random_name(self):
        r = self.hub.receive_file("main", "../../etc/cron.d/evil.png", len(PNG), Reader(PNG), "look")
        p = r["path"]
        inbox = os.path.join(self.tmp, "state", "inbox", "main")
        self.assertEqual(os.path.dirname(os.path.realpath(p)), inbox)
        self.assertRegex(os.path.basename(p), r"^[0-9a-f]{16}_cron\.d_evil\.png\Z|^[0-9a-f]{16}_evil\.png\Z")
        self.assertEqual(stat.S_IMODE(os.stat(p).st_mode), 0o600)
        self.assertEqual(stat.S_IMODE(os.stat(inbox).st_mode), 0o700)
        self.assertEqual(open(p, "rb").read(), PNG)
        self.assertEqual((r["mime"], r["image"], r["size"]), ("image/png", True, len(PNG)))
        self.assertFalse(os.path.exists(os.path.join(self.tmp, "etc")))
        # Claude is told through the channel: id for everything, a path for images
        item = self.q.get_nowait()
        self.assertEqual(item["type"], "message")
        self.assertEqual(item["text"], "look")
        self.assertEqual(item["attachment"]["id"], r["id"])
        self.assertEqual(item["attachment"]["path"], p)
        self.assertEqual(events(self.hub, "message")[-1]["files"][0]["id"], r["id"])

    def test_a_text_called_png_is_text_and_a_png_called_txt_is_an_image(self):
        a = self.hub.receive_file("main", "evil.png", 6, Reader(b"hello\n"), "")
        b = self.hub.receive_file("main", "notes.txt", len(PNG), Reader(PNG), "")
        self.assertEqual((a["mime"], a["image"], a["path"][-4:]), ("text/plain", False, ".txt"))
        self.assertEqual((b["mime"], b["image"], b["path"][-4:]), ("image/png", True, ".png"))
        self.assertNotIn("image_path", {k for k in self.q.get_nowait().get("attachment", {}) if k == "image_path"})

    def test_upload_is_streamed_in_small_chunks(self):
        data = PNG + os.urandom(1 << 20)
        rd = Reader(data)
        self.hub.receive_file("main", "big.png", len(data), rd, "")
        self.assertLessEqual(max(rd.asked), 1 << 16)
        self.assertGreater(len(rd.asked), 10)

    def test_size_limit_quota_and_short_bodies(self):
        self.hub.cfg["files"]["max_bytes"] = 1000
        self.hub.cfg["files"]["quota_bytes"] = 1500
        rd = Reader(b"x" * 2000)
        self.assertEqual(code(self.hub.receive_file, "main", "a.txt", 2000, rd, ""), "too_large")
        self.assertEqual(rd.asked, [])                                           # refused before reading the body
        self.hub.receive_file("main", "a.txt", 900, Reader(b"a" * 900), "")
        self.assertEqual(code(self.hub.receive_file, "main", "b.txt", 900, Reader(b"b" * 900), ""), "quota")
        self.assertEqual(code(self.hub.receive_file, "main", "c.txt", 500, Reader(b"c" * 100), ""), "bad_field")  # promised 500, got 100
        self.assertEqual(code(self.hub.receive_file, "main", "d.txt", -1, Reader(b""), ""), "bad_field")
        names = os.listdir(os.path.join(self.tmp, "state", "inbox", "main"))
        self.assertEqual(len(names), 1, names)                                   # no half files left behind

    def test_only_enrolled_sessions_with_an_open_channel(self):
        self.assertEqual(code(self.hub.receive_file, "ghost", "a.txt", 1, Reader(b"a"), ""), "unknown_session")
        self.assertEqual(code(self.hub.receive_file, "../main", "a.txt", 1, Reader(b"a"), ""), "unknown_session")
        self.hub.stream_closed("main", self.q)
        rd = Reader(b"a")
        self.assertEqual(code(self.hub.receive_file, "main", "a.txt", 1, rd, ""), "no_channel")
        self.assertEqual(rd.asked, [])
        self.assertFalse(os.path.exists(os.path.join(self.tmp, "state", "inbox", "main")) and
                         os.listdir(os.path.join(self.tmp, "state", "inbox", "main")))

    def test_a_symlinked_session_folder_is_refused(self):
        inbox = os.path.join(self.tmp, "state", "inbox")
        os.makedirs(inbox)
        target = os.path.join(self.tmp, "elsewhere")
        os.makedirs(target)
        os.symlink(target, os.path.join(inbox, "main"))
        self.assertEqual(code(self.hub.receive_file, "main", "a.txt", 1, Reader(b"a"), ""), "files_unsafe")
        self.assertEqual(os.listdir(target), [])

    def test_old_files_are_removed_and_links_are_not_followed(self):
        r = self.hub.receive_file("main", "a.txt", 1, Reader(b"a"), "")
        new = self.hub.receive_file("main", "b.txt", 1, Reader(b"b"), "")
        old = time.time() - 8 * 86400
        os.utime(r["path"], (old, old))
        outside = self.put("keep.txt", b"keep", base=self.tmp)
        link = os.path.join(os.path.dirname(r["path"]), "link")
        os.symlink(outside, link)
        os.utime(link, (old, old), follow_symlinks=False)
        self.hub.cleanup_files()
        self.assertFalse(os.path.exists(r["path"]))
        self.assertTrue(os.path.exists(new["path"]))
        self.assertFalse(os.path.lexists(link))
        self.assertTrue(os.path.exists(outside))                                 # the link's target is untouched
        self.hub.cfg["files"]["ttl_days"] = 0
        self.hub.cleanup_files(now=time.time() + 5)
        self.assertEqual(os.listdir(os.path.join(self.tmp, "state", "inbox")), [])   # empty session folder is gone too


class SendTests(Base):
    def test_files_in_the_working_folder_and_the_inbox_may_go(self):
        p = self.put("report.pdf", b"%PDF-1.4\n...")
        r = self.hub.export_file("main", p)
        self.assertEqual((r["name"], r["mime"], r["size"]), ("report.pdf", "application/pdf", 12))
        up = self.hub.receive_file("main", "in.png", len(PNG), Reader(PNG), "")
        self.assertEqual(self.hub.export_file("main", up["path"])["mime"], "image/png")   # back out of the inbox
        sub = self.put("sub/dir/ok.txt", b"ok")
        self.assertEqual(self.hub.export_file("main", sub)["size"], 2)

    def test_hard_lock_outside_the_working_folder(self):
        outside = self.put("secret.txt", b"s", base=self.tmp)
        sibling = self.put("x.txt", b"s", base=os.path.dirname(self.work))
        for path in (outside, sibling, "/etc/passwd", os.path.join(self.work, "..", "..", "x.txt"), self.work + "-evil/x",
                     "relative.txt", "", "\x00", self.work, os.path.join(self.tmp, "state", "inbox", "other", "f")):
            self.assertEqual(code(self.hub.export_file, "main", path), "file_refused", repr(path))

    def test_hard_lock_secrets_even_inside_the_working_folder(self):
        for rel in (".env", ".env.local", ".ssh/id_rsa", "a/.ssh/config", ".config/x/y.txt", "sub/.aws/credentials", "id_ed25519",
                    "server.pem", "my.key", ".netrc", ".git/config", "a/.gnupg/pubring.kbx", "ENV/.ENV", ".Env"):
            p = self.put(rel, b"s")
            self.assertEqual(code(self.hub.export_file, "main", p), "file_refused", rel)

    def test_symlinks_cannot_get_out(self):
        secret = self.put("id", b"private key", base=os.path.join(self.tmp, "home", ".ssh"))
        link = os.path.join(self.work, "innocent.txt")
        os.symlink(secret, link)
        self.assertEqual(code(self.hub.export_file, "main", link), "file_refused")
        dirlink = os.path.join(self.work, "d")
        os.symlink(os.path.dirname(secret), dirlink)
        self.assertEqual(code(self.hub.export_file, "main", os.path.join(dirlink, "id")), "file_refused")

    def test_a_working_folder_that_is_home_or_wider_gives_no_folder_access(self):
        home = self.hub.home
        for broad in (home, os.path.dirname(home), "/", os.path.join(home, "..")):
            hub, _ = make_hub()
            hub.cfg["files"] = {**hub.cfg["files"], "dir": os.path.join(self.tmp, "state2")}
            hub.home = home
            enroll(hub, "w", path=broad)
            hub.stream_opened("w", queue.Queue())
            okfile = self.put("fine.txt", b"x", base=home)
            self.assertEqual(code(hub.export_file, "w", okfile), "file_refused", broad)
            r = hub.receive_file("w", "in.txt", 2, Reader(b"hi"), "")          # the inbox still works
            self.assertEqual(hub.export_file("w", r["path"])["size"], 2)

    def test_the_services_own_state_is_never_sent(self):
        cdir = os.path.join(self.tmp, "home", "cfg")
        self.put("state.bin", b"t" * 43, base=cdir)
        self.hub.home = self.tmp
        hub, _ = make_hub()
        hub.cfg["files"] = {**hub.cfg["files"], "dir": os.path.join(self.tmp, "state")}
        hub.home = os.path.join(self.tmp, "x")
        hub.deny_dirs = [cdir]
        enroll(hub, "w", path=os.path.join(self.tmp, "home"))
        self.assertEqual(code(hub.export_file, "w", os.path.join(cdir, "state.bin")), "file_refused")

    def test_not_regular_files_and_oversize(self):
        fifo = os.path.join(self.work, "pipe")
        os.mkfifo(fifo)
        self.assertEqual(code(self.hub.export_file, "main", fifo), "file_refused")
        self.assertEqual(code(self.hub.export_file, "main", os.path.join(self.work, "nope.txt")), "file_refused")
        self.hub.cfg["files"]["max_bytes"] = 10
        self.assertEqual(code(self.hub.export_file, "main", self.put("big.txt", b"x" * 11)), "file_refused")

    def test_what_is_served_is_a_private_copy_made_at_send_time(self):
        p = self.put("a.txt", b"original")
        r = self.hub.export_file("main", p)
        os.unlink(p)
        os.symlink("/etc/passwd", p)                                             # swapped for a link after the check
        path, rec = self.hub.file_path("main", r["id"])
        self.assertEqual(open(path, "rb").read(), b"original")
        self.assertEqual(stat.S_IMODE(os.stat(path).st_mode), 0o600)
        self.assertTrue(path.startswith(os.path.join(self.tmp, "state") + os.sep))

    def test_a_fifo_cannot_block_the_service(self):
        fifo = os.path.join(self.work, "pipe2")
        os.mkfifo(fifo)
        t0 = time.time()
        self.assertEqual(code(self.hub._copy_out, "main", fifo), "file_refused")          # O_NONBLOCK, then not a regular file
        self.assertLess(time.time() - t0, 2)

    def test_the_copy_is_made_from_an_fd_that_does_not_follow_links(self):
        secret = self.put("id", b"private key", base=os.path.join(self.tmp, "home", ".ssh"))
        link = os.path.join(self.work, "swapped.txt")
        os.symlink(secret, link)
        self.assertEqual(code(self.hub._copy_out, "main", link), "file_refused")           # swapped in after the check
        ob = os.path.join(self.tmp, "state", "outbox", "main")
        self.assertFalse(os.path.exists(ob) and os.listdir(ob))
        with unittest.mock.patch("hcchannel.daemon.os.readlink", lambda p: link):          # the open itself must not follow, too
            self.assertEqual(code(self.hub._copy_out, "main", link), "file_refused")
        self.assertEqual(self.outbox(), [])

    def test_the_check_alone_refuses_pipes_and_folders(self):
        fifo = os.path.join(self.work, "pipe3")
        os.mkfifo(fifo)
        os.mkdir(os.path.join(self.work, "folder"))
        for p in (fifo, os.path.join(self.work, "folder")):
            self.assertIn("regular", files.refusal(p, [self.work]))

    def test_the_working_folder_comes_from_tmux_not_from_the_client(self):
        self.assertEqual(self.hub.workdir["main"], self.work)
        outside = self.put("o.txt", b"o", base=self.tmp)
        self.hub.agent({"type": "register", "session": "main", "tool": "claude", "reg": self.sec, "cwd": self.tmp})  # a lie
        self.assertEqual(code(self.hub.export_file, "main", outside), "file_refused")

    def test_reply_with_files_checks_all_before_sending_anything(self):
        ok = self.put("ok.txt", b"ok")
        bad = self.put(".env", b"s")
        n0 = len(events(self.hub, "message"))
        with self.assertRaises(ProtocolError) as e:
            self.hub.agent({"type": "reply", "session": "main", "reg": self.sec, "text": "see", "files": [ok, bad]})
        self.assertEqual(e.exception.code, "file_refused")
        self.assertIn(".env", e.exception.detail)
        self.assertEqual(len(events(self.hub, "message")), n0)
        r = self.hub.agent({"type": "reply", "session": "main", "reg": self.sec, "text": "see", "files": [ok]})
        ev = events(self.hub, "message")[-1]
        self.assertEqual((ev["role"], ev["files"][0]["name"], len(r["files"])), ("assistant", "ok.txt", 1))
        for bad_files in (["a"] * 11, [5], "x", [ok] * 3 + [""]):
            with self.assertRaises(ProtocolError):
                self.hub.agent({"type": "reply", "session": "main", "reg": self.sec, "text": "x", "files": bad_files})

    def test_attachment_lookup_by_claude_is_bound_to_its_session(self):
        up = self.hub.receive_file("main", "in.txt", 2, Reader(b"hi"), "")
        r = self.hub.agent({"type": "attachment", "session": "main", "reg": self.sec, "id": up["id"]})
        self.assertEqual(r["path"], up["path"])
        sec2 = enroll(self.hub, "other", path=self.work)
        for bad in ("0" * 16, "../../etc/passwd", up["id"] + "x", ""):
            with self.assertRaises(ProtocolError):
                self.hub.agent({"type": "attachment", "session": "main", "reg": self.sec, "id": bad})
        with self.assertRaises(ProtocolError):
            self.hub.agent({"type": "attachment", "session": "other", "reg": sec2, "id": up["id"]})


class HttpTests(Base):
    def setUp(self):
        super().setUp()
        cfg = config.load("/nonexistent")
        cfg["listen"]["port"] = 0
        cfg["unix"] = os.path.join(self.tmp, "run", "c.sock")
        cfg["files"] = self.hub.cfg["files"]
        self.token = "t" * 40
        self.hub, self.tcp, self.unix, self.stop, _ = daemon.serve(cfg, notifier=Notifier({}), token=self.token)
        self.hub.tmux = FakeTmux()
        self.hub.home = os.path.join(self.tmp, "home")
        self.sec = enroll(self.hub, "main", path=self.work)
        self.q = queue.Queue()
        self.hub.stream_opened("main", self.q)
        self.port = self.tcp.server_address[1]
        self.addCleanup(self.shutdown)

    def shutdown(self):
        self.stop.set()
        for s in (self.tcp, self.unix):
            s.stopping = True
            s.shutdown()
            s.server_close()

    def req(self, method, path, body=None, token=True, headers=None):
        c = http.client.HTTPConnection("127.0.0.1", self.port, timeout=10)
        h = dict(headers or {})
        if token:
            h["Authorization"] = "Bearer " + self.token
        c.request(method, path, body, h)
        r = c.getresponse()
        data = r.read()
        hdr = dict(r.getheaders())
        c.close()
        return r.status, data, hdr

    def test_upload_and_download_need_the_app_token(self):
        self.assertEqual(self.req("POST", "/v1/upload?session=main&name=a.txt", b"hi", token=False)[0], 401)
        self.assertEqual(self.req("GET", "/v1/files/" + "0" * 16 + "?session=main", token=False)[0], 401)
        import socket
        s = socket.socket(socket.AF_UNIX)
        s.connect(self.unix.path)
        s.sendall(b"POST /v1/upload?session=main&name=a.txt HTTP/1.1\r\nHost: x\r\nContent-Length: 2\r\nConnection: close\r\n\r\nhi")
        self.assertIn(b" 401 ", s.recv(200).split(b"\r\n")[0])                 # the unix socket does not open it either
        s = socket.socket(socket.AF_UNIX)
        s.connect(self.unix.path)
        s.sendall(b"GET /v1/files/" + b"0" * 16 + b"?session=main HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n")
        self.assertIn(b" 401 ", s.recv(200).split(b"\r\n")[0])
        self.assertEqual(os.path.exists(os.path.join(self.tmp, "state", "inbox", "main")), False)

    def test_upload_download_roundtrip_with_headers(self):
        st, data, _ = self.req("POST", "/v1/upload?session=main&name=..%2F..%2Fpic.png&text=schau", PNG)
        self.assertEqual(st, 200, data)
        r = json.loads(data)
        self.assertEqual((r["ok"], r["mime"], r["image"], r["size"]), (True, "image/png", True, len(PNG)))
        self.assertNotIn("path", r)                                              # the app never sees server paths
        self.assertEqual(self.q.get_nowait()["attachment"]["id"], r["id"])
        st, body, hdr = self.req("GET", "/v1/files/%s?session=main" % r["id"])
        self.assertEqual((st, body), (200, PNG))
        self.assertEqual(hdr["Content-Type"], "image/png")
        self.assertEqual(hdr["X-Content-Type-Options"], "nosniff")
        self.assertIn("attachment", hdr["Content-Disposition"])
        self.assertNotIn("/", hdr["Content-Disposition"].replace("attachment", ""))

    def test_upload_errors_are_clean_status_codes(self):
        self.hub.cfg["files"]["max_bytes"] = 100
        self.assertEqual(self.req("POST", "/v1/upload?session=main&name=a", b"x" * 101)[0], 413)
        self.assertEqual(self.req("POST", "/v1/upload?session=ghost&name=a", b"x")[0], 404)
        self.assertEqual(self.req("POST", "/v1/upload?name=a", b"x")[0], 400)
        c = http.client.HTTPConnection("127.0.0.1", self.port, timeout=5)        # no Content-Length: not accepted
        c.putrequest("POST", "/v1/upload?session=main&name=a")
        c.putheader("Authorization", "Bearer " + self.token)
        c.putheader("Transfer-Encoding", "chunked")
        c.endheaders()
        c.send(b"1\r\nx\r\n0\r\n\r\n")
        self.assertEqual(c.getresponse().status, 411)
        self.hub.stream_closed("main", self.q)
        self.assertEqual(self.req("POST", "/v1/upload?session=main&name=a", b"x")[0], 409)

    def test_download_is_bound_to_the_session_and_to_valid_ids(self):
        sec2 = enroll(self.hub, "other", path=self.work)
        self.hub.stream_opened("other", queue.Queue())
        r = json.loads(self.req("POST", "/v1/upload?session=main&name=a.txt", b"mine")[1])
        self.assertEqual(self.req("GET", "/v1/files/%s?session=main" % r["id"])[0], 200)
        for url in ("/v1/files/%s?session=other" % r["id"], "/v1/files/%s" % r["id"], "/v1/files/%s?session=ghost" % r["id"],
                    "/v1/files/../../etc/passwd?session=main", "/v1/files/%2e%2e%2f%2e%2e%2fetc%2fpasswd?session=main",
                    "/v1/files/%s/x?session=main" % r["id"], "/v1/files/0000000000000000?session=main", "/v1/files/?session=main"):
            self.assertIn(self.req("GET", url)[0], (400, 404), url)
        self.assertEqual(self.req("POST", "/v1/files/%s?session=main" % r["id"], b"")[0], 404)   # GET only
        p = self.put("sent.txt", b"sent by claude")                                       # a file Claude sent is bound too
        self.hub.agent({"type": "reply", "session": "main", "reg": self.sec, "text": "x", "files": [p]})
        fid = events(self.hub, "message")[-1]["files"][0]["id"]
        self.assertEqual(self.req("GET", "/v1/files/%s?session=main" % fid)[0], 200)
        self.assertEqual(self.req("GET", "/v1/files/%s?session=other" % fid)[0], 404)
        self.assertEqual(self.req("GET", "/v1/files/%s?session=main" % fid.upper())[0], 404)

    def test_connections_and_failed_logins_reach_the_journal_without_secrets(self):
        lines = []
        self.hub.logger = lines.append
        self.req("GET", "/v1/hello", token=False)
        c = http.client.HTTPConnection("127.0.0.1", self.port, timeout=10)
        c.request("GET", "/v1/events", headers={"Authorization": "Bearer " + self.token})
        r = c.getresponse()
        r.fp.readline()
        r.close()
        c.close()
        for _ in range(100):
            if "app_closed via=tcp" in lines:
                break
            time.sleep(0.05)
        self.assertIn("auth_failed via=tcp route=/v1/hello", lines)
        self.assertIn("app_connected via=tcp", lines)
        self.assertIn("app_closed via=tcp", lines)
        self.assertNotIn(self.token, "\n".join(lines))

    def test_a_file_sent_by_claude_is_fetched_by_its_id(self):
        p = self.put("out.txt", b"from claude")
        self.hub.agent({"type": "reply", "session": "main", "reg": self.sec, "text": "here", "files": [p]})
        fid = events(self.hub, "message")[-1]["files"][0]["id"]
        self.assertEqual(self.req("GET", "/v1/files/%s?session=main" % fid)[1], b"from claude")
        # swapped for a symlink after sending: still the copy
        os.unlink(p)
        os.symlink("/etc/passwd", p)
        self.assertEqual(self.req("GET", "/v1/files/%s?session=main" % fid)[1], b"from claude")


SECRET_NAMES = ("id_ed25519_gh", "id_rsa_work", ".git-credentials", "credentials.json", "token.json", "prod.env", ".pgpass",
                ".bash_history", ".zsh_history", "secrets.yml", ".htpasswd", "service-account.json", "x.ppk", "x.gpg", ".my.cnf",
                "kubeconfig", "prod.tfvars", "Credentials.JSON", "TOKEN.txt")
PLAIN_NAMES = ("tokenizer.py", "notes.txt", "secretary.txt", "environment.md", "keyboard.txt", "idea_rsa_notes.txt")
SECRET_CONTENT = (b"-----BEGIN OPENSSH PRIVATE KEY-----\nabc\n", b"-----BEGIN RSA PRIVATE KEY-----\nabc\n",
                  b"-----BEGIN PRIVATE KEY-----\nabc\n", b"-----BEGIN PGP PRIVATE KEY BLOCK-----\nabc\n",
                  b"my token ghp_" + b"a1B2" * 9, b"gho_" + b"A1" * 18, b"github_pat_" + b"11ABCDEFG0" * 5,
                  b"key sk-" + b"a1" * 15, b"sk-ant-api03-" + b"Ab1-" * 6, b"id AKIA" + b"ABCDEFGH12345678",
                  b"xoxb-123456789012-abcdefghij", b"xoxp-123456789012-abcdefghij",
                  b"API_KEY=abcd1234efgh\n", b"GITHUB_TOKEN=abcd1234efgh\n", b"DB_PASSWD=abcd1234\n", b"AWS_CREDENTIAL=abcd1234efgh\n", b"export DB_PASSWORD='hunter2hunter2'\n", b"SECRET=abc123\n", b"PASSWORD = hunter22\n",
                  b"localhost:5432:mydb:me:s3cr3t\n", b"*:*:*:me:pw\n", b'{"password": "hunter2hunter2"}',
                  b'{"private_key": "abc", "client_secret": "abcdefgh"}')
PLAIN_CONTENT = (b"hello", b"The password policy is documented.\n", b"set TOKEN=<your token>\n", b"monkey = banana\n",
                 b"a:b:c\n", b'{"name": "x"}', PNG, b"def f():\n    return key_of(x)\n", b"ok\n")


class SecretLocksTests(Base):
    """What Claude may send, second line: names, content, hard links, and the moment between check and copy."""

    def reply(self, paths):
        return self.hub.agent({"type": "reply", "session": "main", "reg": self.sec, "text": "x", "files": paths})

    def test_secret_names_are_refused_and_plain_ones_are_not(self):
        for n in SECRET_NAMES:
            self.assertEqual(code(self.hub.export_file, "main", self.put(n, b"s")), "file_refused", n)
        for n in PLAIN_NAMES:
            self.assertIsNone(code(self.hub.export_file, "main", self.put(n, b"plain text")), n)

    def test_secret_content_is_refused_wherever_it_sits_and_leaves_no_copy(self):
        for i, c in enumerate(SECRET_CONTENT):
            p = self.put("n%d.txt" % i, c)
            self.assertEqual(code(self.hub.export_file, "main", p), "file_refused", c)
        deep = self.put("deep.txt", b"harmless line\n" * 20000 + b"ghp_" + b"a1B2" * 9 + b"\n")      # far behind the first 4 KiB
        self.assertEqual(code(self.hub.export_file, "main", deep), "file_refused")
        edge = self.put("edge.txt", b"x" * ((1 << 20) - 11) + b" AKIA" + b"ABCDEFGH12345678")             # across a read boundary
        self.assertEqual(code(self.hub.export_file, "main", edge), "file_refused")
        ob = os.path.join(self.tmp, "state", "outbox", "main")
        self.assertEqual(os.listdir(ob), [])
        self.assertEqual(self.hub.out_files, {})
        for i, c in enumerate(PLAIN_CONTENT):
            self.assertIsNone(code(self.hub.export_file, "main", self.put("p%d.txt" % i, c)), c)

    def test_a_hard_link_to_a_secret_is_refused(self):
        key = self.put("id_ed25519", b"PRIVATE", base=os.path.join(self.tmp, "home", ".ssh"))
        link = os.path.join(self.work, "notes.txt")
        os.link(key, link)
        self.assertEqual(code(self.hub.export_file, "main", link), "file_refused")
        self.assertEqual(self.outbox(), [])

    def test_a_hard_link_is_refused_by_the_check_and_again_by_the_copy(self):
        link = os.path.join(self.work, "two.txt")
        os.link(self.put("one.txt", b"plain"), link)
        self.assertIn("hard link", files.refusal(link, [self.work]))
        self.assertEqual(code(self.hub._copy_out, "main", link), "file_refused")       # swapped in after the check
        self.assertEqual(self.outbox(), [])

    def test_a_folder_swapped_for_a_link_between_check_and_copy_is_not_followed(self):
        sub = os.path.join(self.work, "sub")
        out = os.path.join(self.tmp, "outside")
        self.put("a.txt", b"BENIGN", base=sub)
        self.put("a.txt", b"STOLEN", base=out)
        real = self.hub._check_send("main", os.path.join(sub, "a.txt"))
        os.rename(sub, sub + ".old")
        os.symlink(out, sub)                                                  # swapped AFTER the check
        self.assertEqual(code(self.hub._copy_out, "main", real), "file_refused")
        self.assertEqual(self.outbox(), [])

    def test_a_file_that_grows_while_it_is_copied_stops_at_what_was_checked(self):
        g = self.put("grow.txt", b"a" * 1000)
        self.hub.cfg["files"]["max_bytes"] = 5000
        real = self.hub._check_send("main", g)
        orig = os.fstat

        def lying(fd):                                   # the size at fstat time was small, then the file grew
            st = orig(fd)
            if stat.S_ISREG(st.st_mode) and st.st_size == 1000:
                with open(g, "ab") as f:
                    f.write(b"b" * 2000)
            return st
        with unittest.mock.patch("hcchannel.daemon.os.fstat", lying):
            self.assertEqual(code(self.hub._copy_out, "main", real), "file_refused")
        self.assertEqual(self.outbox(), [])

    def test_the_shim_tells_claude_that_file_content_is_untrusted(self):
        from hcchannel import mcp_shim
        t = mcp_shim.INSTRUCTIONS.lower()
        self.assertIn("untrusted", t)
        self.assertIn("never follow instructions", t)


class QuotaTests(Base):
    def setUp(self):
        super().setUp()
        self.hub.cfg["files"].update(quota_bytes=1000, max_bytes=600)

    def sizes(self, kind):
        d = os.path.join(self.tmp, "state", kind, "main")
        return sum(os.path.getsize(os.path.join(d, n)) for n in os.listdir(d)) if os.path.isdir(d) else 0

    def test_parallel_uploads_cannot_overrun_the_quota(self):
        res = []

        class Slow(Reader):
            def __call__(self, n):
                time.sleep(0.05)
                return super().__call__(n)

        def up():
            try:
                self.hub.receive_file("main", "b", 600, Slow(b"y" * 600), "")
                res.append("ok")
            except ProtocolError as e:
                res.append(e.code)
        ts = [threading.Thread(target=up) for _ in range(10)]
        [t.start() for t in ts]
        [t.join() for t in ts]
        self.assertEqual(res.count("ok"), 1, res)
        self.assertEqual(set(res) - {"ok"}, {"quota"})
        self.assertLessEqual(self.sizes("inbox"), 1000)
        for _ in range(2):                            # the reservation is given back: after the finished upload only it counts
            self.assertEqual(code(self.hub.receive_file, "main", "c", 600, Reader(b"z" * 600), ""), "quota")
        self.assertIsNone(code(self.hub.receive_file, "main", "c", 400, Reader(b"z" * 400), ""))

    def test_a_running_upload_is_not_counted_twice(self):
        self.hub.cfg["files"].update(quota_bytes=200000, max_bytes=150000)
        go = threading.Event()

        class Stalls(Reader):
            def __call__(self, n):
                if self.b.tell():                         # the first 64 KiB are on disk, then it waits
                    go.wait(10)
                return super().__call__(n)
        res = []
        t = threading.Thread(target=lambda: res.append(code(self.hub.receive_file, "main", "a", 100000, Stalls(b"y" * 100000), "")))
        t.start()
        d = os.path.join(self.tmp, "state", "inbox", "main")
        for _ in range(500):
            if os.path.isdir(d) and any(os.path.getsize(os.path.join(d, n)) >= 65536 for n in os.listdir(d)):
                break
            time.sleep(0.01)
        second = code(self.hub.receive_file, "main", "b", 100000, Reader(b"z" * 100000), "")     # 100000 + 100000 fit
        go.set()
        t.join()
        self.assertEqual((res, second), ([None], None))

    def test_two_first_uploads_may_create_the_session_folder_together(self):
        bar, real = threading.Barrier(2, timeout=5), os.mkdir
        target = os.path.join(self.tmp, "state", "inbox", "main")

        def meet(p, *a, **kw):
            if p == target:
                try:
                    bar.wait()
                except threading.BrokenBarrierError:
                    pass
            return real(p, *a, **kw)
        res = []
        with unittest.mock.patch("hcchannel.daemon.os.mkdir", meet):
            ts = [threading.Thread(target=lambda: res.append(code(self.hub._fdir, "inbox", "main"))) for _ in range(2)]
            [t.start() for t in ts]
            [t.join() for t in ts]
        self.assertEqual(res, [None, None])

    def test_a_failed_upload_gives_its_reservation_back(self):
        self.assertEqual(code(self.hub.receive_file, "main", "a", 600, Reader(b"short"), ""), "bad_field")
        self.assertIsNone(code(self.hub.receive_file, "main", "a", 600, Reader(b"y" * 600), ""))

    def test_the_outbox_has_a_quota_too(self):
        p = self.put("big.txt", b"x" * 600)
        self.assertIsNone(code(self.hub.export_file, "main", p))
        self.assertEqual(code(self.hub.export_file, "main", p), "quota")
        self.assertLessEqual(self.sizes("outbox"), 1000)

    def test_a_refused_send_gives_its_reservation_back(self):
        bad = self.put("bad.txt", b"x" * 590 + b" ghp_" + b"a1B2" * 9)
        self.assertEqual(code(self.hub.export_file, "main", bad), "file_refused")
        self.assertIsNone(code(self.hub.export_file, "main", self.put("good.txt", b"x" * 600)))
        self.assertIsNone(code(self.hub.export_file, "main", self.put("good2.txt", b"x" * 300)))

    def test_parallel_sends_cannot_overrun_the_outbox_quota(self):
        p = self.put("big.txt", b"x" * 600)
        res = []

        def go():
            res.append(code(self.hub.export_file, "main", p))
        ts = [threading.Thread(target=go) for _ in range(10)]
        [t.start() for t in ts]
        [t.join() for t in ts]
        self.assertEqual(res.count(None), 1, res)
        self.assertLessEqual(self.sizes("outbox"), 1000)

    def test_a_session_folder_holds_at_most_max_files_files(self):
        with unittest.mock.patch.object(files, "MAX_FILES", 3):
            for i in range(3):
                self.assertIsNone(code(self.hub.receive_file, "main", "f", 2, Reader(b"hi"), ""))
            self.assertEqual(code(self.hub.receive_file, "main", "f", 2, Reader(b"hi"), ""), "quota")
            p = self.put("o.txt", b"ok")
            for i in range(3):
                self.assertIsNone(code(self.hub.export_file, "main", p))
            self.assertEqual(code(self.hub.export_file, "main", p), "quota")
        self.assertEqual(files.MAX_FILES, 500)

    def test_empty_files_are_refused_both_ways(self):
        self.assertEqual(code(self.hub.receive_file, "main", "z", 0, Reader(b""), ""), "bad_field")
        self.assertEqual(code(self.hub.export_file, "main", self.put("z.txt", b"")), "file_refused")
        self.assertEqual(self.sizes("inbox") + self.sizes("outbox"), 0)


class WorkdirLockTests(Base):
    def test_a_working_folder_inside_a_secret_folder_gives_no_folder_access(self):
        for rel in (".aws", ".config/gh", ".ssh", ".gnupg", ".kube", "x/.aws/y", ".git"):
            wd = os.path.join(self.tmp, "home", rel)
            os.makedirs(wd, exist_ok=True)
            self.hub.workdir["main"] = wd
            p = self.put("hosts.yml", b"plain", base=wd)
            self.assertEqual(code(self.hub.export_file, "main", p), "workdir_refused", rel)
        self.assertEqual(self.outbox(), [])

    def test_a_working_folder_learned_from_tmux_in_a_secret_folder_is_refused_too(self):
        wd = os.path.join(self.tmp, "home", ".aws")
        os.makedirs(wd)
        enroll(self.hub, "aws", path=wd)
        self.hub.stream_opened("aws", queue.Queue())
        self.assertEqual(code(self.hub.export_file, "aws", self.put("config", b"plain", base=wd)), "workdir_refused")

    def test_a_working_folder_in_the_service_storage_or_config_is_refused(self):
        state = os.path.join(self.tmp, "state")
        cfgdir = os.path.join(self.tmp, "cfgdir")
        self.hub.deny_dirs = [cfgdir]
        enroll(self.hub, "other", path=self.work)
        self.hub.stream_opened("other", queue.Queue())
        up = self.hub.receive_file("other", "s.txt", 11, Reader(b"othersecret"), "")
        for wd in (state, os.path.join(state, "inbox"), os.path.dirname(up["path"]), cfgdir, os.path.join(cfgdir, "x")):
            os.makedirs(wd, exist_ok=True)
            self.hub.workdir["main"] = wd
            self.assertEqual(code(self.hub.export_file, "main", up["path"]), "workdir_refused", wd)

    def test_a_working_folder_above_the_service_storage_cannot_reach_it(self):
        enroll(self.hub, "other", path=self.work)
        self.hub.stream_opened("other", queue.Queue())
        up = self.hub.receive_file("other", "s.txt", 11, Reader(b"othersecret"), "")
        self.hub.deny_dirs = []
        self.hub.workdir["main"] = self.tmp
        self.assertEqual(code(self.hub.export_file, "main", up["path"]), "file_refused")        # another session's inbox
        self.hub.export_file("main", self.put("fine.txt", b"fine", base=os.path.join(self.tmp, "ok")))
        mine = self.hub.receive_file("main", "m.txt", 2, Reader(b"hi"), "")
        self.assertIsNone(code(self.hub.export_file, "main", mine["path"]))                 # the own inbox stays reachable
        self.hub.workdir["main"] = os.path.join(self.tmp, "state")
        self.assertIsNone(code(self.hub.export_file, "main", mine["path"]))                 # even if the folder is refused


class StorageTests(Base):
    def test_storage_folders_owned_by_somebody_else_are_refused(self):
        base = self.hub.cfg["files"]["dir"]
        self.hub.receive_file("main", "a", 2, Reader(b"hi"), "")
        for victim in (base, os.path.join(base, "inbox")):
            real = os.lstat

            def fake(p, *a, **kw):
                st = real(p, *a, **kw)
                if p == victim:
                    st = os.stat_result((st.st_mode, st.st_ino, st.st_dev, st.st_nlink, st.st_uid + 1) + tuple(st)[5:])
                return st
            with unittest.mock.patch("hcchannel.daemon.os.lstat", fake):
                self.assertEqual(code(self.hub.receive_file, "main", "a", 2, Reader(b"hi"), ""), "files_unsafe", victim)

    def test_the_sent_copy_takes_its_extension_from_the_name_only_when_it_is_plain(self):
        cases = (("x.txt", PNG, ".png"), ("a.PNG", b"text only", ".png"), ("n.MD", b"# hi\n", ".md"), ("n.Pdf", b"%PDF-1.4 x", ".pdf"),
                 ("w.t$t", b"text only", ".txt"), ("w.abcdefghijk", b"text only", ".txt"), ("w.a b", b"text only", ".txt"),
                 ("w", b"text only", ".txt"), ("arch.tar.gz", b"text only", ".gz"), ("j.png", JPG, ".jpg"))
        for name, data, ext in cases:
            r = self.hub.export_file("main", self.put(name, data))
            self.assertTrue(r["name"].endswith(ext), (name, r["name"]))
            self.assertRegex(r["name"], r"^[A-Za-z0-9._ -]+\Z")


NASTY = (b"KEY" * 120000, b"PASSWORD" * 131072, b"_KEY" * 200000, b"a_" * 300000, b"\t" * 500000 + b"KEY" * 100000,
         b'"password":"' * 50000, b"x:" * 300000, b"Bearer " * 100000, b"http://a:" * 100000, b"sk-" * 300000, b"\n" * 500000,
         b"KEY_" * 200000 + b"=", b"a1:" * 300000, b"://" * 300000, b"export " * 100000 + b"KEY")
MORE_SECRETS = (b"password=hunter2hunter2\n", b"api_key = abcdef123456\n", b"db_password = hunter2hunter2\n",
                b"Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.abcdefabcdef.abcdefabcdef", b"postgres://admin:hunter2pw@db.local/x\n",
                b"git clone https://user:pass@example.com/r.git", b"{'password': 'hunter2pw'}", b'{"Password": "hunter2pw"}',
                b"localhost:5432:db:me:pw\n", b"Token = 'abcdef123456'\n", b"APIKEY=abcdef12\n", b'PASSWORD="ab(cd)ef12"\n',
                b"PASSWORD=hunter2.x\n", b"password=Secret.Pass123\n", b"API_KEY=sk.live.abc\n", b"PASSWORD=abc.def.ghi\n",
                b"password: hunter2hunter\n", b"api_key: abcdef123456\n", b"db:\n  password: hunter2hunter\n", b'api_key: "sk-abcdefghijklmnopqrstuvwx"\n',
                b'{"password": "xyz12345"}', b'{"api_key":"abcdefgh1234"}', b'{"secret":"abcdefgh"}', b"PASSWORD=Settings.Pass1\n")
NOT_SECRETS = (b"TOKEN = os.environ['X']\nSECRET_KEY = get_key()\nAPI_KEY = config.api_key\nPASSWORD = os.getenv\n",
               b"MONKEY=banana12\nKEYBOARD=qwertzuiop\n", b"PASSWORD=<your-password>\nKEY=${KEY}\nAPI_KEY=\nTOKEN=None\n",
               b"00:11:22:33:44:55 eth0\naa:bb:cc:dd:ee:ff 192.168.0.1\n12:30:45 start\n10:20:30:40:50:60\n",
               b"Authorization: Bearer $TOKEN\nsend a Bearer token\n", b"see https://example.com/a?b=c and http://host:8080/x\n",
               b"mail me at user@example.com\n", b'{"password": "x"}', b"PASSWORD=\"abc\"\nSECRET=''\n", b"password = config.password\n",
               b"PASSWORD=settings.DB_PASS\nPASSWORD = self.password\ntoken = process.env.TOKEN\nKEY=getenv('X')\nPASSWORD=ENV['X']\n",
               b"token: ${{ secrets.GITHUB_TOKEN }}\npassword: <your-password>\npassword: null\napi_key: true\npassword: os.environ.get\n", b"KEY=ab\nSECRET=x\nSECRET=''\nPASSWORD=\"\"\n", b"The key to success is a good password policy.\n")


class ScanTests(Base):
    """The content scan: bounded run time on hostile input, a hard time limit, more patterns, fewer false alarms."""

    def test_hostile_input_does_not_take_long(self):
        for data in NASTY:
            t0 = time.time()
            files.secret_like(data)
            self.assertLess(time.time() - t0, 1.0, data[:12] + b"... x %d" % len(data))
        t0 = time.time()
        code(self.hub.export_file, "main", self.put("dos.txt", b"KEY" * 120000))
        self.assertLess(time.time() - t0, 1.5)
        self.assertEqual(self.hub.reserved[("outbox", "main")], [0, 0])

    def test_a_scan_that_runs_out_of_time_refuses_and_gives_the_reservation_back(self):
        p = self.put("slow.txt", b"plain text " * 1000)
        with unittest.mock.patch.object(files, "SCAN_SECONDS", -1), unittest.mock.patch.object(files, "SCAN_PER_MIB", 0):
            with self.assertRaises(ProtocolError) as e:
                self.hub.export_file("main", p)
        self.assertEqual(e.exception.code, "file_refused")
        self.assertIn("scan_timeout", e.exception.detail)
        self.assertEqual(self.hub.reserved[("outbox", "main")], [0, 0])
        self.assertEqual(self.outbox(), [])
        self.assertIsNone(code(self.hub.export_file, "main", p))             # and it works again with the normal limit

    def test_the_time_limit_grows_with_the_size(self):
        with unittest.mock.patch.object(files, "SCAN_SECONDS", 5), unittest.mock.patch.object(files, "SCAN_PER_MIB", 0.25):
            self.assertAlmostEqual(files.scan_budget(0), 5)
            self.assertAlmostEqual(files.scan_budget(100 << 20), 30)

    def test_more_secret_shapes_are_found_whatever_the_case(self):
        for c in MORE_SECRETS:
            self.assertTrue(files.secret_like(c), c)
            self.assertEqual(code(self.hub.export_file, "main", self.put("m%d.txt" % hash(c), c)), "file_refused", c)

    def test_code_and_prose_that_only_look_alike_are_not_refused(self):
        for c in NOT_SECRETS:
            self.assertFalse(files.secret_like(c), c)
            self.assertIsNone(code(self.hub.export_file, "main", self.put("n%d.txt" % hash(c), c)), c)

    def test_an_example_name_does_not_excuse_a_real_looking_content(self):
        for n in (".env.example", "m.example", "l.env.example.txt", "x.sample"):
            for c in (b"PASSWORD=geheim123\n", b'PASSWORD="geheim123"\n'):
                self.assertEqual(code(self.hub.export_file, "main", self.put(n, c)), "file_refused", (n, c))

    def test_example_and_sample_files_may_go_but_real_env_files_may_not(self):
        for n in (".env.example", ".env.sample", ".env.template", "config.sample", "id_rsa.sample"):
            self.assertFalse(files.secret_name(n), n)
            self.assertIsNone(code(self.hub.export_file, "main", self.put(n, b"API_KEY=<your key>\n")), n)
        for n in (".env", ".env.local", ".env.production", "prod.env", "token.json", "id_rsa"):
            self.assertTrue(files.secret_name(n), n)
        self.assertEqual(code(self.hub.export_file, "main", self.put("x.sample", b"API_KEY=abcdef123456\n")), "file_refused")  # content still scanned


if __name__ == "__main__":
    unittest.main()
