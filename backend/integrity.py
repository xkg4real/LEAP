"""Ask Google whether a session request comes from the genuine app on a genuine phone.

The phone gets a token from Play Integrity and this module has Google decode it. The server signs in
with the credentials of its own service account. No Google account of the user is involved, and the
question is not part of this step.
"""
import json
import threading
import time
import urllib.error
import urllib.request

from .sessions import Refused, check_verdict

SCOPE = "https://www.googleapis.com/auth/playintegrity"
MAX_BODY = 64 * 1024
TIMEOUT = 3


class NotReachable(Exception):
    """Google did not answer. The phone may be genuine, so this is not a refusal."""


def _send(url: str, headers: dict, body: bytes) -> bytes:
    request = urllib.request.Request(url, data=body, headers=headers, method="POST")
    with urllib.request.urlopen(request, timeout=TIMEOUT) as response:
        data = response.read(MAX_BODY + 1)
    if len(data) > MAX_BODY:
        raise ValueError
    return data


class GoogleAccess:
    """A short-lived access token, renewed before it ends. google-auth finds the service account."""

    def __init__(self, credentials=None):
        if credentials is None:
            import google.auth
            credentials, _ = google.auth.default(scopes=[SCOPE])
        self._credentials, self._lock = credentials, threading.Lock()

    def __call__(self) -> str:
        from google.auth.exceptions import GoogleAuthError
        from google.auth.transport.requests import Request
        with self._lock:
            if not self._credentials.valid:
                try:
                    self._credentials.refresh(Request())
                except GoogleAuthError:
                    raise NotReachable from None
            return self._credentials.token


class PlayIntegrity:
    def __init__(self, package: str, certificate: str, access, *, per_minute: int = 60, send=_send, now=time.time):
        self._package, self._certificate, self._access = package, certificate, access
        self._send, self._now, self._limit = send, now, per_minute
        self._lock, self._minute, self._count = threading.Lock(), 0, 0

    def _turn(self) -> bool:
        # Google counts decoded tokens per day. A flood of made-up tokens must not use them all up.
        with self._lock:
            minute = int(self._now() // 60)
            if minute != self._minute:
                self._minute, self._count = minute, 0
            self._count += 1
            return self._count <= self._limit

    def __call__(self, integrity: str, install: str):
        if not integrity.isascii() or any(c.isspace() for c in integrity):
            raise Refused("format")
        if not self._turn():
            raise NotReachable
        url = f"https://playintegrity.googleapis.com/v1/{self._package}:decodeIntegrityToken"
        headers = {"Authorization": f"Bearer {self._access()}", "Content-Type": "application/json"}
        try:
            reply = json.loads(self._send(url, headers, json.dumps({"integrity_token": integrity}).encode()))
        except urllib.error.HTTPError as error:
            error.close()
            # 400 means that Google could not decode the token. Anything else is about this server or Google.
            if error.code == 400:
                raise Refused("token") from None
            raise NotReachable from None
        except (OSError, ValueError):
            raise NotReachable from None
        payload = reply.get("tokenPayloadExternal") if isinstance(reply, dict) else None
        if not isinstance(payload, dict):
            raise Refused("format")
        check_verdict(payload, install=install, package=self._package, certificate=self._certificate, now=self._now())
