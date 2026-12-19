"""Push notifications to a self-hosted ntfy / UnifiedPush endpoint.

Rule: ONLY an assistant reply (channel), "done" and "choice waiting" notify.
Terminal output, state changes, screens, keys never do. The text of a choice card is
never sent; the reply text only when notify.include_text is true.
"""
import json
import sys
import threading
import urllib.parse
import urllib.request

TEXTS = {
    "en": {"message": "Reply", "done": "Done", "choice": "Choice waiting"},
    "de": {"message": "Antwort", "done": "Fertig", "choice": "Auswahl wartet"},
}


def notification_for(event, cfg):
    """Return (kind, title, body) or None. Pure function."""
    t = event.get("type")
    if t == "message" and event.get("role") == "assistant":
        kind = "message"
    elif t == "done":
        kind = "done"
    elif t == "choice" and event.get("source") != "terminal":  # a card read from the screen is only shown, never pushed
        kind = "choice"
    else:
        return None
    title = TEXTS.get(cfg.get("lang", "en"), TEXTS["en"])[kind]
    body = ""
    if kind == "message" and cfg.get("include_text"):
        body = event.get("text", "")[:300]
    return kind, title, body


def url_ok(url):
    """https, or plain http to this machine only: the bearer token and the topic must not cross the net in clear."""
    try:
        u = urllib.parse.urlsplit(url)
        return u.scheme == "https" and bool(u.hostname) or \
            u.scheme == "http" and u.hostname in ("localhost", "127.0.0.1", "::1")
    except ValueError:
        return False


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *a, **k):  # a 30x would carry the Authorization header to wherever it points
        return None


_opener = urllib.request.build_opener(_NoRedirect)


class Notifier:
    def __init__(self, cfg, post=None):
        self.cfg = cfg or {}
        if self.cfg.get("url") and not url_ok(self.cfg["url"]):
            print("hc-channeld: notify.url refused (https required, http only to localhost): push is off", file=sys.stderr)
            self.cfg = {**self.cfg, "url": ""}
        self.post = post if post is not None else self._http_post

    def maybe(self, event):
        if not self.cfg.get("url"):
            return None
        n = notification_for(event, self.cfg)
        if n:
            threading.Thread(target=self.send, args=(n, event), daemon=True).start()
        return n

    def send(self, n, event):
        kind, title, body = n
        headers = {}
        if self.cfg.get("token"):
            headers["Authorization"] = "Bearer " + self.cfg["token"]
        if self.cfg.get("mode") == "unifiedpush":
            # raw JSON body, the app maps it to a local notification; no free text at all
            data = json.dumps({"v": 1, "kind": kind, "session": event.get("session"),
                               "card": event.get("card")}).encode()
            headers["Content-Type"] = "application/json"
        else:  # ntfy: https://docs.ntfy.sh/publish/
            data = (body or title).encode()
            headers.update({"Title": title, "Tags": kind, "Priority": "high" if kind == "choice" else "default"})
        if not url_ok(self.cfg.get("url", "")):
            return
        try:
            self.post(self.cfg["url"], data, headers)
        except Exception:  # never let a dead push server stop the service
            pass

    @staticmethod
    def _http_post(url, data, headers):
        req = urllib.request.Request(url, data=data, headers=headers, method="POST")
        _opener.open(req, timeout=5).read()
