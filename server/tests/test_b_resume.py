"""Package B: files in both directions are resumable (upload and download), whole file up to the limit, SHA-256 at the end.

Red first: a transfer cut at 50 % continues from the last byte and ends with the same checksum."""
import hashlib
import json
import os
import re
import stat
import time
import unittest

from hcchannel.protocol import ProtocolError
from tests.test_files import Base, HttpTests, Reader, code, events

DATA = bytes((i * 7 + i // 251) % 256 for i in range(600_000))
SHA = hashlib.sha256(DATA).hexdigest()
UID = "0123456789abcdef"


class Cut(Reader):
    """A body that breaks off after `keep` bytes (the connection dropped)."""

    def __init__(self, data, keep):
        super().__init__(data[:keep])


class HubUploadTests(Base):
    def part(self, uid=UID, n="main"):
        return os.path.join(self.tmp, "state", "inbox", n, ".part-" + uid)

    def up(self, data=DATA, start=0, uid=UID, sha=SHA, total=None, reader=None, name="big.bin"):
        total = len(DATA) if total is None else total
        return self.hub.receive_part("main", name, len(data) - start, reader or Reader(data[start:]), "cap", uid, start, total, sha)

    def test_cut_at_half_then_resume_gives_the_same_file(self):
        half = len(DATA) // 2
        self.assertEqual(code(self.up, reader=Cut(DATA, half)), "bad_field")              # the connection dropped
        self.assertEqual(os.path.getsize(self.part()), half)                              # what arrived is kept
        self.assertEqual(self.hub.upload_status("main", UID), half)
        self.assertEqual(events(self.hub, "message"), [])                                 # nothing published yet
        r = self.up(start=half)
        self.assertEqual(r["size"], len(DATA))
        self.assertEqual(hashlib.sha256(open(r["path"], "rb").read()).hexdigest(), SHA)
        self.assertFalse(os.path.exists(self.part()))
        self.assertEqual(stat.S_IMODE(os.stat(r["path"]).st_mode), 0o600)
        self.assertEqual(len(events(self.hub, "message")), 1)                             # exactly one message for the file
        self.assertEqual(self.hub.upload_status("main", UID), 0)

    def test_several_cuts(self):
        have = 0
        for keep in (1000, 200_000, 150_000):
            self.assertEqual(code(self.up, start=have, reader=Cut(DATA[have:], keep)), "bad_field")
            have += keep
            self.assertEqual(self.hub.upload_status("main", UID), have)
        done = self.up(start=have)
        self.assertEqual(hashlib.sha256(open(done["path"], "rb").read()).hexdigest(), SHA)

    def test_wrong_offset_is_told_what_the_service_has(self):
        code(self.up, reader=Cut(DATA, 1000))
        for off in (0 + 1, 999, 1001, 500_000):
            with self.assertRaises(ProtocolError) as e:
                self.up(start=off)
            self.assertEqual((e.exception.code, e.exception.detail), ("offset_mismatch", "received=1000"), off)
        self.assertEqual(os.path.getsize(self.part()), 1000)                              # untouched

    def test_offset_zero_starts_again(self):
        code(self.up, reader=Cut(DATA, 1000))
        code(self.up, reader=Cut(DATA, 300))
        self.assertEqual(os.path.getsize(self.part()), 300)                               # a fresh start replaces the old part

    def test_checksum_mismatch_throws_the_part_away(self):
        with self.assertRaises(ProtocolError) as e:
            self.up(sha="0" * 64)
        self.assertEqual(e.exception.code, "checksum_mismatch")
        self.assertFalse(os.path.exists(self.part()))
        self.assertEqual(events(self.hub, "message"), [])
        self.assertEqual([n for n in os.listdir(os.path.dirname(self.part())) if not n.startswith(".part-")], [])

    def test_a_part_with_other_content_is_caught_at_the_end(self):
        code(self.up, reader=Cut(DATA, 1000))
        other = bytearray(DATA)
        other[5000] ^= 1                                                                  # the file changed on the phone between the tries
        with self.assertRaises(ProtocolError) as e:
            self.up(data=bytes(other), start=1000)
        self.assertEqual(e.exception.code, "checksum_mismatch")

    def test_bad_arguments(self):
        for kw in (dict(uid="XYZ"), dict(uid="0123456789ABCDEF"), dict(uid="../../etc/passw"), dict(sha="abc"), dict(sha="G" * 64)):
            self.assertIn(code(self.up, **kw), ("bad_field",), kw)
        self.assertEqual(code(self.hub.receive_part, "main", "a", 10, Reader(b"x" * 10), "", UID, 0, 5, SHA), "bad_field")    # offset+length != total
        self.assertEqual(code(self.hub.receive_part, "main", "a", 5, Reader(b"x" * 5), "", UID, 6, 5, SHA), "bad_field")        # offset beyond total
        self.assertEqual(code(self.hub.receive_part, "main", "a", 0, Reader(b""), "", UID, 5, 5, SHA), "bad_field")             # nothing left to send
        self.hub.cfg["files"]["max_bytes"] = 1000
        rd = Reader(b"")
        self.assertEqual(code(self.hub.receive_part, "main", "a", 10, rd, "", UID, 0, 5000, SHA), "too_large")
        self.assertEqual(rd.asked, [])

    def test_the_locks_of_the_plain_upload_hold(self):
        self.hub.stream_closed("main", self.q)
        self.assertEqual(code(self.up), "no_channel")
        self.assertEqual(code(self.hub.receive_part, "ghost", "a", 1, Reader(b"x"), "", UID, 0, 1, SHA), "unknown_session")

    def test_a_link_or_foreign_file_as_part_is_refused(self):
        code(self.up, reader=Cut(DATA, 10))
        os.unlink(self.part())
        os.symlink("/etc/hostname", self.part())
        for start in (0, 10):
            self.assertIn(code(self.up, start=start, reader=Cut(DATA[start:], 10)), ("files_unsafe", "offset_mismatch", "bad_field"), start)
        self.assertTrue(os.path.islink(self.part()) or not os.path.exists(self.part()))

    def test_the_same_upload_cannot_run_twice_at_once(self):
        import threading
        gate, go = threading.Event(), threading.Event()

        class Slow(Reader):
            def __call__(self, n):
                go.set()
                gate.wait(5)
                return super().__call__(n)
        out = {}
        t = threading.Thread(target=lambda: out.setdefault("r", code(self.up, reader=Slow(DATA))))
        t.start()
        go.wait(5)
        self.assertEqual(code(self.up), "busy")
        gate.set()
        t.join(10)
        self.assertEqual(out["r"], None)

    def test_the_number_of_parts_is_bounded_and_old_parts_go(self):
        for i in range(5):
            code(self.up, uid="%016x" % i, reader=Cut(DATA, 10))
        self.assertEqual(code(self.up, uid="%016x" % 99, reader=Cut(DATA, 10)), "quota")
        old = time.time() + 2 * 86400
        self.hub.cleanup_files(now=old)                                                   # a part is kept one day only
        self.assertEqual(self.hub.upload_status("main", "%016x" % 1), 0)

    def test_quota_counts_the_whole_file_not_the_rest(self):
        self.hub.cfg["files"]["quota_bytes"] = 100_000
        self.assertEqual(code(self.up), "quota")

    def test_status_of_a_stranger_or_nothing(self):
        self.assertEqual(self.hub.upload_status("main", UID), 0)
        self.assertEqual(code(self.hub.upload_status, "ghost", UID), "unknown_session")
        self.assertEqual(code(self.hub.upload_status, "main", "nope"), "bad_field")


class HttpResumeTests(HttpTests):
    def post(self, start, data=DATA, uid=UID, sha=SHA, total=None, name="big.bin"):
        total = len(data) if total is None else total
        q = "/v1/upload?session=main&name=%s&upload=%s&offset=%d&total=%d&sha256=%s" % (name, uid, start, total, sha)
        return self.req("POST", q, data[start:])

    def test_upload_over_http_in_two_pieces_and_the_status_endpoint(self):
        import http.client
        half = len(DATA) // 2
        c = http.client.HTTPConnection("127.0.0.1", self.port, timeout=5)                 # sends half of the promised body, then breaks
        c.putrequest("POST", "/v1/upload?session=main&name=big.bin&upload=%s&offset=0&total=%d&sha256=%s" % (UID, len(DATA), SHA))
        c.putheader("Authorization", "Bearer " + self.token)
        c.putheader("Content-Length", str(len(DATA)))
        c.endheaders()
        c.send(DATA[:half])
        time.sleep(0.2)
        c.close()
        end = time.time() + 5
        while time.time() < end and self.hub.upload_status("main", UID) < half:
            time.sleep(0.05)
        st, body, _ = self.req("GET", "/v1/upload/status?session=main&upload=" + UID)
        self.assertEqual((st, json.loads(body)), (200, {"ok": True, "received": half}))
        st, body, _ = self.post(half)
        self.assertEqual(st, 200, body)
        r = json.loads(body)
        self.assertEqual((r["size"], r["route"]), (len(DATA), "channel"))
        st, got, hdr = self.req("GET", "/v1/files/%s?session=main" % r["id"])
        self.assertEqual(hashlib.sha256(got).hexdigest(), SHA)
        self.assertEqual(hdr["X-HC-SHA256"], SHA)

    def test_errors_as_status_codes(self):
        st, body, _ = self.req("POST", "/v1/upload?session=main&name=a&upload=%s&offset=0&total=10&sha256=%s" % (UID, "0" * 64), b"x" * 10)
        self.assertEqual((st, json.loads(body)["error"]), (422, "checksum_mismatch"))
        self.req("POST", "/v1/upload?session=main&name=a&upload=%s&offset=0&total=10&sha256=%s" % (UID, "0" * 64), b"")
        st, body, _ = self.req("POST", "/v1/upload?session=main&name=a&upload=%s&offset=5&total=10&sha256=%s" % (UID, SHA), b"x" * 5)
        self.assertEqual((st, json.loads(body)["error"]), (409, "offset_mismatch"))
        self.assertEqual(self.req("GET", "/v1/upload/status?session=main&upload=" + UID, token=False)[0], 401)
        self.assertEqual(self.req("GET", "/v1/upload/status?session=main&upload=bad")[0], 400)
        self.assertEqual(self.req("GET", "/v1/upload/status?session=ghost&upload=" + UID)[0], 404)
        self.assertEqual(self.req("POST", "/v1/upload?session=main&name=a&upload=%s&offset=x&total=1&sha256=%s" % (UID, SHA), b"x")[0], 400)
        self.assertEqual(self.req("POST", "/v1/upload?session=main&name=a&upload=%s" % UID, b"x")[0], 400)   # upload without offset/total/sha256

    def uploaded(self):
        r = json.loads(self.req("POST", "/v1/upload?session=main&name=big.bin", DATA)[1])
        return r["id"]

    def test_download_with_range_continues_and_has_the_checksum(self):
        fid = self.uploaded()
        url = "/v1/files/%s?session=main" % fid
        st, body, hdr = self.req("GET", url)
        self.assertEqual((st, hdr["X-HC-SHA256"], hdr["Accept-Ranges"]), (200, SHA, "bytes"))
        half = len(DATA) // 2
        st, rest, hdr = self.req("GET", url, headers={"Range": "bytes=%d-" % half})
        self.assertEqual(st, 206)
        self.assertEqual(hdr["Content-Range"], "bytes %d-%d/%d" % (half, len(DATA) - 1, len(DATA)))
        self.assertEqual(int(hdr["Content-Length"]), len(DATA) - half)
        self.assertEqual(hdr["X-HC-SHA256"], SHA)                                          # the checksum of the whole file
        self.assertEqual(hashlib.sha256(DATA[:half] + rest).hexdigest(), SHA)
        st, mid, hdr = self.req("GET", url, headers={"Range": "bytes=10-19"})
        self.assertEqual((st, mid, hdr["Content-Range"]), (206, DATA[10:20], "bytes 10-19/%d" % len(DATA)))

    def test_unsatisfiable_and_odd_ranges(self):
        fid = self.uploaded()
        url = "/v1/files/%s?session=main" % fid
        for rng in ("bytes=%d-" % len(DATA), "bytes=%d-" % (len(DATA) + 5), "bytes=9-3"):
            st, _, hdr = self.req("GET", url, headers={"Range": rng})
            self.assertEqual((st, hdr["Content-Range"]), (416, "bytes */%d" % len(DATA)), rng)
        for rng in ("bytes=-5", "bytes=0-1,5-6", "items=0-", "bytes=a-", ""):
            st, body, _ = self.req("GET", url, headers={"Range": rng})
            self.assertEqual((st, body), (200, DATA), rng)                                 # not a form we serve: the whole file

    def test_range_keeps_the_session_binding(self):
        fid = self.uploaded()
        self.assertEqual(self.req("GET", "/v1/files/%s?session=ghost" % fid, headers={"Range": "bytes=1-"})[0], 404)


if __name__ == "__main__":
    unittest.main()
