"""update_dir: the service offers the newest harness-control-<version>.apk of ONE folder (version + sha256 in hello, the file over
GET /v1/update/apk). Only a fixed file-name pattern is read, never anything the client sends."""
import hashlib
import http.client
import json
import os
import shutil
import tempfile
import unittest

from hcchannel import config, daemon, update
from hcchannel.notify import Notifier
from tests.helpers import FakeTmux

TOKEN = "t" * 40


def put(d, version, data=b"apk-bytes", sidecar=True, name=None, sha=None):
    name = name or "harness-control-%s.apk" % version
    with open(os.path.join(d, name), "wb") as f:
        f.write(data)
    if sidecar:
        with open(os.path.join(d, name + ".sha256"), "w") as f:
            f.write("%s  %s\n" % (sha or hashlib.sha256(data).hexdigest(), name))
    return hashlib.sha256(data).hexdigest()


class Dir(unittest.TestCase):
    def setUp(self):
        self.d = tempfile.mkdtemp(prefix="hc-test-upd-")
        self.addCleanup(shutil.rmtree, self.d, True)


class VersionTests(unittest.TestCase):
    def test_compared_as_numbers_per_part_not_as_text(self):
        k = update.version_key
        self.assertGreater(k("0.10.0"), k("0.9.1"))
        self.assertGreater(k("1.0.0"), k("0.99.99"))
        self.assertGreater(k("0.9.2"), k("0.9.1"))
        self.assertEqual(k("1.0"), k("1.0.0"))
        self.assertLess(k("0.9.1"), k("0.9.1.1"))

    def test_newer_means_strictly_newer(self):
        self.assertTrue(update.newer("0.10.0", "0.9.1"))
        self.assertFalse(update.newer("0.9.1", "0.9.1"))
        self.assertFalse(update.newer("0.9.0", "0.9.1"))


class FindTests(Dir):
    def test_the_highest_version_wins_by_number(self):
        put(self.d, "0.9.1")
        sha = put(self.d, "0.10.0", b"newer")
        put(self.d, "0.9.9")
        b = update.best(self.d)
        self.assertEqual((b["version"], b["size"], b["sha256"]), ("0.10.0", 5, sha))

    def test_debug_apks_and_wrong_names_are_ignored(self):
        for n in ("harness-control-0.9.9-debug.apk", "harness-control-9.9.9.apk.bak", "Harness-Control-9.9.9.apk",
                  "harness-control-9.9.9.apk.sha256", "harness-control-.apk", "harness-control-1.2.3.4.5.apk",
                  "harness-control-1.x.apk", "other-9.9.9.apk", "harness-control-9.9.9.APK"):
            put(self.d, "x", name=n, sidecar=False)
            put(self.d, "x", name=n)
        sha = put(self.d, "0.9.1")
        self.assertEqual(update.best(self.d)["sha256"], sha)
        self.assertEqual(update.best(self.d)["version"], "0.9.1")

    def test_broken_checksum_files_skip_that_version(self):
        put(self.d, "0.9.1")
        put(self.d, "0.9.5", sha="zz" * 32)                       # not hex
        put(self.d, "0.9.6", sha="ab" * 20)                       # too short
        put(self.d, "0.9.7", sha="0" * 64)                        # does not match the file
        put(self.d, "0.9.8", sidecar=False)                       # no checksum file
        with open(os.path.join(self.d, "harness-control-0.9.9.apk"), "wb") as f:
            f.write(b"x")
        with open(os.path.join(self.d, "harness-control-0.9.9.apk.sha256"), "w") as f:
            f.write("%s  harness-control-0.1.0.apk\n" % hashlib.sha256(b"x").hexdigest())   # names another file
        self.assertEqual(update.best(self.d)["version"], "0.9.1")

    def test_empty_missing_or_unset_folder_offers_nothing(self):
        self.assertIsNone(update.best(self.d))
        for d in (None, "", os.path.join(self.d, "nope")):
            self.assertIsNone(update.best(d))

    def test_symlinks_are_not_followed(self):
        put(self.d, "0.9.1")
        real = tempfile.mkdtemp(prefix="hc-test-upd-real-")
        self.addCleanup(shutil.rmtree, real, True)
        put(real, "7.0.0", b"elsewhere")
        os.symlink(os.path.join(real, "harness-control-7.0.0.apk"), os.path.join(self.d, "harness-control-7.0.0.apk"))
        os.symlink(os.path.join(real, "harness-control-7.0.0.apk.sha256"), os.path.join(self.d, "harness-control-7.0.0.apk.sha256"))
        self.assertEqual(update.best(self.d)["version"], "0.9.1")

    def test_a_link_for_only_one_of_the_two_files_is_not_followed_either(self):
        put(self.d, "0.9.1")
        real = tempfile.mkdtemp(prefix="hc-test-upd-real-")
        self.addCleanup(shutil.rmtree, real, True)
        put(real, "7.0.0", b"elsewhere")
        put(self.d, "7.0.0", b"elsewhere", sidecar=False)
        os.unlink(os.path.join(self.d, "harness-control-7.0.0.apk"))
        os.symlink(os.path.join(real, "harness-control-7.0.0.apk"), os.path.join(self.d, "harness-control-7.0.0.apk"))   # apk is a link, checksum real
        with open(os.path.join(self.d, "harness-control-7.0.0.apk.sha256"), "w") as f:
            f.write("%s  harness-control-7.0.0.apk\n" % hashlib.sha256(b"elsewhere").hexdigest())
        put(self.d, "8.0.0", b"other")
        os.unlink(os.path.join(self.d, "harness-control-8.0.0.apk.sha256"))
        with open(os.path.join(real, "sum8"), "w") as f:
            f.write("%s  harness-control-8.0.0.apk\n" % hashlib.sha256(b"other").hexdigest())
        os.symlink(os.path.join(real, "sum8"), os.path.join(self.d, "harness-control-8.0.0.apk.sha256"))   # checksum is a link, with the right content
        self.assertEqual(update.best(self.d)["version"], "0.9.1")

    def test_the_size_limit_is_a_hard_one(self):
        put(self.d, "0.9.1")
        p = os.path.join(self.d, "harness-control-0.9.2.apk")
        for size, offered in ((update.MAX_APK_BYTES, True), (update.MAX_APK_BYTES + 1, False)):
            with open(p, "wb") as f:
                f.truncate(size)                                   # sparse: costs nothing
            sha = hashlib.sha256(open(p, "rb").read()).hexdigest() if size < 10 ** 8 else None
            if sha is None:
                import subprocess
                sha = subprocess.run(["sha256sum", p], capture_output=True, text=True).stdout.split()[0]
            with open(p + ".sha256", "w") as f:
                f.write("%s  harness-control-0.9.2.apk\n" % sha)
            self.assertEqual(update.best(self.d)["version"], "0.9.2" if offered else "0.9.1", size)
        self.assertEqual(update.MAX_APK_BYTES, 256 * 1024 * 1024)

    def test_an_empty_apk_is_not_offered(self):
        put(self.d, "0.9.1")
        put(self.d, "0.9.2", b"")
        self.assertEqual(update.best(self.d)["version"], "0.9.1")

    def test_lookup_takes_only_a_version_that_is_in_the_folder(self):
        put(self.d, "0.9.1")
        self.assertEqual(update.lookup(self.d, "0.9.1")["name"], "harness-control-0.9.1.apk")
        for bad in ("../../etc/passwd", "0.9.1/../0.9.1", "0.9.2", "", "0.9.1.apk", "0.9.1\x00", "..", "0.9.1 "):
            self.assertIsNone(update.lookup(self.d, bad), bad)


class HttpTests(Dir):
    def setUp(self):
        super().setUp()
        cfg = config.load("/nonexistent")
        cfg["listen"]["port"] = 0
        cfg["unix"] = os.path.join(self.d, "run", "c.sock")
        cfg["update_dir"] = os.path.join(self.d, "dist")
        os.makedirs(cfg["update_dir"])
        self.dist = cfg["update_dir"]
        self.data = os.urandom(300_000)
        self.sha = put(self.dist, "0.9.1", self.data)
        self.hub, self.tcp, self.unix, self.stop, _ = daemon.serve(cfg, notifier=Notifier({}), token=TOKEN)
        self.hub.tmux = FakeTmux()
        self.port = self.tcp.server_address[1]
        self.addCleanup(self.shutdown)

    def shutdown(self):
        self.stop.set()
        for s in (self.tcp, self.unix):
            s.stopping = True
            s.shutdown()
            s.server_close()

    def req(self, path, token=True, headers=None, method="GET"):
        c = http.client.HTTPConnection("127.0.0.1", self.port, timeout=10)
        h = dict(headers or {})
        if token:
            h["Authorization"] = "Bearer " + TOKEN
        c.request(method, path, None, h)
        r = c.getresponse()
        data = r.read()
        hdr = dict(r.getheaders())
        c.close()
        return r.status, data, hdr

    def test_hello_names_version_size_and_checksum(self):
        s, body, _ = self.req("/v1/hello")
        u = json.loads(body)["update"]
        self.assertEqual((s, u), (200, {"version": "0.9.1", "size": len(self.data), "sha256": self.sha}))

    def test_hello_without_update_dir_has_no_update_field(self):
        self.hub.cfg["update_dir"] = ""
        self.assertNotIn("update", json.loads(self.req("/v1/hello")[1]))

    def test_the_unix_socket_wants_the_token_for_it_too(self):
        from hcchannel import client
        for path in ("/v1/update/apk", "/v1/update/apk?version=0.9.1"):
            c = client.UnixConn(self.unix.path)
            c.request("GET", path, None, {})
            r = c.getresponse()
            r.read()
            c.close()
            self.assertEqual(r.status, 401, path)

    def test_the_file_arrives_whole_with_the_right_checksum(self):
        s, body, h = self.req("/v1/update/apk?version=0.9.1")
        self.assertEqual((s, body), (200, self.data))
        self.assertEqual(hashlib.sha256(body).hexdigest(), self.sha)
        self.assertEqual(h["X-HC-SHA256"], self.sha)
        self.assertEqual(h["Content-Type"], "application/vnd.android.package-archive")

    def test_without_version_the_newest_comes_and_a_range_resumes(self):
        s, body, h = self.req("/v1/update/apk", headers={"Range": "bytes=1000-"})
        self.assertEqual((s, body), (206, self.data[1000:]))
        self.assertEqual(h["X-HC-SHA256"], self.sha)

    def test_it_needs_the_token(self):
        self.assertEqual(self.req("/v1/update/apk", token=False)[0], 401)
        self.assertEqual(self.req("/v1/update/apk?version=0.9.1", token=False)[0], 401)

    def test_no_path_of_the_client_reaches_the_disk(self):
        secret = os.path.join(self.d, "secret.apk")
        with open(secret, "wb") as f:
            f.write(b"SECRET-CONTENT")
        for v in ("../secret", "..%2Fsecret", "%2e%2e%2f%2e%2e%2fetc%2fpasswd", "0.9.1%2F..%2F..%2Fsecret", "0.9.2", "x"):
            s, body, _ = self.req("/v1/update/apk?version=" + v)
            self.assertEqual(s, 404, v)
            self.assertNotIn(b"SECRET-CONTENT", body)
        for p in ("/v1/update/../hello", "/v1/update/apk/../../secret", "/v1/update/harness-control-0.9.1.apk", "/v1/update/"):
            self.assertEqual(self.req(p)[0], 404, p)
        self.assertEqual(self.req("/v1/update/apk?version=0.9.1", method="POST")[0], 404)

    def test_a_newer_file_dropped_in_later_is_offered_without_restart(self):
        sha = put(self.dist, "0.10.0", b"fresh")
        self.assertEqual(json.loads(self.req("/v1/hello")[1])["update"]["sha256"], sha)
        self.assertEqual(self.req("/v1/update/apk")[1], b"fresh")

    def test_nothing_offered_is_404(self):
        self.hub.cfg["update_dir"] = ""
        self.assertEqual(self.req("/v1/update/apk")[0], 404)


if __name__ == "__main__":
    unittest.main()
