"""Short sessions for genuine installs, without accounts.

check_verdict reads a decoded Play Integrity payload. integrity.py has Google decode the token first.
"""
import base64
import binascii
import hashlib
import hmac

TTL = 15 * 60
MAX_AGE = 2 * 60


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
        }
    except (KeyError, TypeError, ValueError, AttributeError):
        raise Refused("format") from None
    failed = [name for name, passed in checks.items() if not passed]
    if failed:
        raise Refused(",".join(failed))


class Sessions:
    def __init__(self, secret: bytes):
        if len(secret) < 32:
            raise ValueError("세션 비밀 값은 32바이트 이상이어야 합니다.")
        self._secret = secret

    def _sign(self, text: str) -> str:
        return base64.urlsafe_b64encode(hmac.digest(self._secret, text.encode(), "sha256")).decode().rstrip("=")

    def issue(self, install: str, now: float) -> str:
        # The counters only ever see this pseudonym. It cannot be turned back into the install ID.
        body = f"{int(now) + TTL}.{self._sign('install:' + install)}"
        return f"{body}.{self._sign('session:' + body)}"

    def install(self, token: str, now: float) -> str | None:
        """The pseudonym of a valid session, or None."""
        try:
            expires, install, signature = token.split(".")
            if not hmac.compare_digest(signature.encode(), self._sign(f"session:{expires}.{install}").encode()):
                return None
            return install if now < int(expires) else None
        except (ValueError, binascii.Error):
            return None
