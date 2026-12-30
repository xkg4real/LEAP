"""Short sessions for genuine installs, without accounts.

check_verdict reads a decoded Play Integrity payload. integrity.py has Google decode the token first.
"""
import base64
import hashlib
import hmac
import re
from dataclasses import dataclass

from ml import vendors

TTL = 15 * 60
MAX_AGE = 2 * 60
COMPANIES = tuple(sorted({model.company for model in vendors.MODELS.values()} - {""}))  # Those that a phone can consent to.


class Refused(Exception):
    """The reason is for the log and for tests. Clients only see that the session was refused."""


def request_hash(install: str) -> str:
    """The phone passes this to Play Integrity, so a verdict cannot be reused for another install."""
    return hashlib.sha256(f"leap-session:{install}".encode()).hexdigest()


def digest(value: str) -> bytes:
    """A SHA-256 certificate digest as bytes. Play Console shows hex with colons, the verdict has Base64."""
    text = value.replace(":", "")
    if len(text) == 64:
        return bytes.fromhex(text)
    data = base64.urlsafe_b64decode(text.rstrip("=") + "=" * (-len(text.rstrip("=")) % 4))
    if len(data) != 32:
        raise ValueError
    return data


def check_verdict(payload: dict, *, install: str, package: str, certificate: str, now: float):
    try:
        request, app = payload["requestDetails"], payload["appIntegrity"]
        fresh = 0 <= now - int(request["timestampMillis"]) / 1000 <= MAX_AGE
        checks = {
            "package": request["requestPackageName"] == app["packageName"] == package,
            "request": hmac.compare_digest(request["requestHash"], request_hash(install)),
            "age": fresh,
            "app": app["appRecognitionVerdict"] == "PLAY_RECOGNIZED",
            "certificate": digest(certificate) in [digest(value) for value in app["certificateSha256Digest"]],
            "device": "MEETS_DEVICE_INTEGRITY" in payload["deviceIntegrity"].get("deviceRecognitionVerdict", []),
            # Google sends these two only when they are switched on, and cannot tell for every phone. Only a clear no is a no.
            "license": (payload.get("accountDetails") or {}).get("appLicensingVerdict") != "UNLICENSED",
            "activity": (payload["deviceIntegrity"].get("recentDeviceActivity") or {}).get("deviceActivityLevel") != "LEVEL_4",
        }
    except (KeyError, TypeError, ValueError, AttributeError):
        raise Refused("format") from None
    failed = [name for name, passed in checks.items() if not passed]
    if failed:
        raise Refused(",".join(failed))


@dataclass(frozen=True)
class Session:
    """What a token says. [install] is a pseudonym that cannot be turned back into the install ID."""
    install: str
    companies: tuple[str, ...]
    """The companies that the user consented to. Nobody else is asked."""
    since: str
    """The day of the first session, "2026-12-29"."""
    ids: dict[str, str]
    """The number that each company gets for this install. Two companies cannot put theirs together."""


class Sessions:
    def __init__(self, secret: bytes):
        if len(secret) < 32:
            raise ValueError("세션 비밀 값은 32바이트 이상이어야 합니다.")
        self._secret = secret

    def _mac(self, text: str) -> bytes:
        return hmac.digest(self._secret, text.encode(), "sha256")

    def _sign(self, text: str) -> str:
        return base64.urlsafe_b64encode(self._mac(text)).decode().rstrip("=")

    def _signed(self, signature: str, text: str) -> bool:
        return hmac.compare_digest(signature.encode(), self._sign(text).encode())

    def pseudonym(self, install: str) -> str:
        """The counters only ever see this."""
        return self._sign("install:" + install)

    def since(self, given: str | None, pseudonym: str) -> str | None:
        """The day in a text that this server signed for this install, or None. The phone keeps it, the server does not."""
        day, _, signature = (given or "").partition(".")
        return day if re.fullmatch(r"20[0-9]{2}-[0-9]{2}-[0-9]{2}", day) and self._signed(signature, f"since:{pseudonym}.{day}") else None

    def keep(self, pseudonym: str, day: str) -> str:
        """The text that the phone brings back with its next session."""
        return f"{day}.{self._sign(f'since:{pseudonym}.{day}')}"

    def issue(self, pseudonym: str, companies, since: str, now: float) -> str:
        body = f"{int(now) + TTL}.{pseudonym}.{'-'.join(sorted(companies))}.{since}"
        return f"{body}.{self._sign('session:' + body)}"

    def open(self, token: str, now: float) -> Session | None:
        """The session of a valid token, or None."""
        body, _, signature = token.rpartition(".")
        if not self._signed(signature, "session:" + body):
            return None
        expires, install, companies, since = body.split(".")
        if now >= int(expires):
            return None
        return Session(install, tuple(companies.split("-")), since, {one: self._mac(f"user:{one}:{install}").hex()[:32] for one in COMPANIES})
