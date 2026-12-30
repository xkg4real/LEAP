"""The state of a talk, sealed with AES-GCM so that a phone can carry it but neither read nor change it."""
import base64
import hmac
import json
import os
import zlib

from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives.ciphers.aead import AESGCM


class Seal:
    def __init__(self, secret: bytes):
        if len(secret) < 32:
            raise ValueError("봉인 비밀 값은 32바이트 이상이어야 합니다.")
        # Another label for another shape of the state, so that an old one is refused and not misread.
        self._key = AESGCM(hmac.digest(secret, b"leap-agent-state-2", "sha256"))

    def close(self, state: dict, install: str) -> str:
        # Korean records shrink to about a third, which keeps a long talk under the request limit.
        data = zlib.compress(json.dumps(state, ensure_ascii=False, separators=(",", ":")).encode())
        nonce = os.urandom(12)
        return base64.urlsafe_b64encode(nonce + self._key.encrypt(nonce, data, install.encode())).decode().rstrip("=")

    def open(self, text: str, install: str) -> dict | None:
        """None when it was changed, sealed for another install or sealed with another secret."""
        try:
            raw = base64.urlsafe_b64decode(text + "=" * (-len(text) % 4))
            return json.loads(zlib.decompress(self._key.decrypt(raw[:12], raw[12:], install.encode())))
        except (InvalidTag, ValueError):
            return None
