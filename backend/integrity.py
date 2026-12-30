"""Ask Google whether a session request comes from the genuine app on a genuine phone.

The phone gets a token from Play Integrity and this module has Google decode it. The server signs in
with the credentials of its own service account. No Google account of the user is involved, and the
question is not part of this step.
"""
import http.client
import json
import threading
import time
import urllib.error
from collections import Counter

from ml import vendors

from .sessions import Refused, check_verdict

SCOPE = "https://www.googleapis.com/auth/playintegrity"
MAX_BODY = 64 * 1024
TIMEOUT = 3
REST = 5  # After Google gave no access token, nobody waits for the next one this long.
# Google decodes 10,000 tokens a day for one app, and anybody can send made-up ones. An install that has passed before has a share of its
# own, so what strangers send never stops it. The app needs a session every 15 minutes, which is 96 a day.
NEW_A_MINUTE, NEW_A_DAY = 60, 6_000
KNOWN_A_MINUTE, ONE_A_MINUTE, ONE_A_DAY = 120, 6, 200


class NotReachable(Exception):
    """Google did not answer, or was not asked ("limit"). The phone may be genuine, so this is not a refusal."""


def _send(url: str, headers: dict, body: bytes) -> bytes:
    return vendors.https(url, headers, body, TIMEOUT, MAX_BODY)  # It follows no redirect, so the access token stays with Google.


class GoogleAccess:
    """A short-lived access token, renewed before it ends. google-auth finds the service account."""

    def __init__(self, credentials=None, clock=time.monotonic):
        if credentials is None:
            import google.auth
            credentials, _ = google.auth.default(scopes=[SCOPE])
        import requests
        from google.auth.transport.requests import Request
        session = requests.Session()
        session.max_redirects = 0  # A redirect must not carry the signed proof to another host.
        self._credentials, self._ask = credentials, Request(session)
        self._lock, self._clock, self._rest = threading.Lock(), clock, None

    def __call__(self) -> str:
        from google.auth.exceptions import GoogleAuthError
        if not self._lock.acquire(timeout=TIMEOUT):
            raise NotReachable
        try:
            if not self._credentials.valid:
                if self._rest is not None and self._clock() < self._rest:
                    raise NotReachable
                try:
                    self._credentials.refresh(self._within(self._clock() + TIMEOUT))
                except GoogleAuthError:
                    self._rest = self._clock() + REST
                    raise NotReachable from None
            return self._credentials.token
        finally:
            self._lock.release()

    def _within(self, end: float):
        """google-auth waits for two minutes by itself, and asks up to three times."""
        from google.auth.exceptions import TransportError

        def ask(*args, **options):
            left = end - self._clock()
            if left <= 0:
                raise TransportError("late")
            return self._ask(*args, **{**options, "timeout": left})
        return ask


class PlayIntegrity:
    def __init__(self, package: str, certificate: str, access, *, send=_send, now=time.time):
        self._package, self._certificate, self._access = package, certificate, access
        self._send, self._now = send, now
        self._lock, self._minute, self._came, self._hours = threading.Lock(), 0, Counter(), {}

    def _turn(self, known: str | None) -> bool:
        """Whether Google may be asked once more, for a new install (None) or for one that has passed before. Its pseudonym is kept in memory for a day."""
        minute = int(self._now() // 60)
        with self._lock:
            if minute != self._minute:
                self._minute, self._came = minute, Counter()
                # Google's day ends at another time than ours, so this looks at the 24 hours before.
                self._hours = {hour: came for hour, came in self._hours.items() if hour > minute // 60 - 24}
            hour = self._hours.setdefault(minute // 60, Counter())
            today = sum(came[known] for came in self._hours.values())
            if known is None:
                free = self._came[None] < NEW_A_MINUTE and today < NEW_A_DAY
            else:
                free = self._came[known] < ONE_A_MINUTE and today < ONE_A_DAY and self._came.total() - self._came[None] < KNOWN_A_MINUTE
            if free:
                self._came[known] += 1
                hour[known] += 1
            return free

    def __call__(self, integrity: str, install: str, known: str | None):
        """[known] is the pseudonym of an install that brought back the day of its first session."""
        if not integrity.isascii() or any(c.isspace() for c in integrity):
            raise Refused("format")
        if not self._turn(known):
            raise NotReachable("limit")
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
        except (OSError, ValueError, RecursionError, http.client.HTTPException, vendors.VendorError):
            raise NotReachable from None
        payload = reply.get("tokenPayloadExternal") if isinstance(reply, dict) else None
        if not isinstance(payload, dict):
            raise Refused("format")
        check_verdict(payload, install=install, package=self._package, certificate=self._certificate, now=self._now())
