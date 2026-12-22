"""Reject ambiguous JSON at both trust boundaries."""
import json


def _unique_keys(pairs):
    obj = dict(pairs)
    if len(obj) != len(pairs):
        raise ValueError
    return obj


def parse_object(body: str | bytes | bytearray) -> dict:
    text = body if isinstance(body, str) else body.decode("utf-8")
    value = json.loads(text, object_pairs_hook=_unique_keys)
    if not isinstance(value, dict):
        raise ValueError
    return value
