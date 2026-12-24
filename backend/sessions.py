"""Short sessions for genuine installs, without accounts.

check_verdict reads a decoded Play Integrity payload. Asking Google to decode a real token needs the
Play Console project, which does not exist yet, so __main__ refuses to start without a verifier.
"""
import base64
import binascii
import hashlib
import hmac

TTL = 15 * 60
MAX_AGE = 2 * 60


class Refused(Exception):
    """The reason is for tests. Clients only see that the session was refused."""


def request_hash(install: str) -> str:
    """The phone passes this to Play Integrity, so a verdict cannot be reused for another install."""
    return hashlib.sha256(f"leap-session:{install}".encode()).hexdigest()


def check_verdict(payload: dict, *, install: str, package: str, certificate: str, now: float):
    try:
        request, app = payload["requestDetails"], payload["appIntegrity"]
        fresh = 0 <= now - int(request["timestampMillis"]) / 1000 <= MAX_AGE
        checks = {
            "package": request["requestPackageName"] == app["packageName"] == package,
            "request": hmac.compare_digest(request["requestHash"], request_hash(install)),
            "age": fresh,
            "app": app["appRecognitionVerdict"] == "PLAY_RECOGNIZED",
            "certificate": certificate in app["certificateSha256Digest"],
            "device": "MEETS_DEVICE_INTEGRITY" in payload["deviceIntegrity"]["deviceRecognitionVerdict"],
        }
    except (KeyError, TypeError, ValueError):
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
