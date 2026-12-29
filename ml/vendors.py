"""Four vendor APIs behind one shape: a synthetic question in, a routing object out.

Request fields were checked against each vendor's SDK or public API description in December 2026.
Every model runs at its lowest documented reasoning setting. Only a short machine-readable code is
taken from an error body, never its message, because some vendors echo part of the key in it.
"""
import json
import re
import time
import urllib.error
import urllib.request
from dataclasses import dataclass
from typing import Callable

MAX_OUTPUT = 512
MAX_BODY = 256 * 1024
RETRY = {429, 500, 502, 503, 504, 529}


class VendorError(Exception):
    """A short reason that is safe to print. `fatal` means that later questions would fail too, `busy` that the
    same request may work in a moment and `refused` that it never will."""

    def __init__(self, reason: str, *, fatal: bool = False, billed: bool = False, busy: bool = False, refused: bool = False):
        super().__init__(reason)
        self.fatal, self.billed, self.busy, self.refused = fatal, billed, busy, refused


@dataclass(frozen=True)
class Answer:
    text: str
    tokens_in: int
    tokens_out: int  # Billed output, including any reasoning tokens.


@dataclass(frozen=True)
class Model:
    key: str
    name: str
    env: str
    price_in: float  # USD per million tokens
    price_out: float
    url: str
    headers: Callable[[str], dict]
    body: Callable[[str, str, dict], dict]
    read: Callable[[dict], Answer]
    prefix: str = ""  # Empty when the vendor documents no stable prefix.

    def cost(self, tokens_in: int, tokens_out: int) -> float:
        return (tokens_in * self.price_in + tokens_out * self.price_out) / 1e6


def _bearer(key):
    return {"Authorization": f"Bearer {key}"}


def _finished(actual, expected):
    if actual != expected:
        raise VendorError(f"미완료 응답 ({str(actual)[:40]})", billed=True)


def _openai_body(system, question, schema):
    return {
        "model": "gpt-6-luna", "instructions": system, "input": question, "store": False,
        "reasoning": {"effort": "none"}, "max_output_tokens": MAX_OUTPUT,
        "text": {"format": {"type": "json_schema", "name": "route", "schema": schema, "strict": True}},
    }


def _openai_read(data):
    _finished(data["status"], "completed")
    parts = [p for item in data["output"] if item["type"] == "message" for p in item["content"]]
    text = "".join(p["text"] for p in parts if p["type"] == "output_text")
    return Answer(text, data["usage"]["input_tokens"], data["usage"]["output_tokens"])


def _claude_headers(key):
    return {"x-api-key": key, "anthropic-version": "2026-10-21"}


def _claude_body(system, question, schema):
    return {
        "model": "claude-haiku-5-5", "max_tokens": MAX_OUTPUT, "system": system,
        "messages": [{"role": "user", "content": question}], "thinking": {"type": "disabled"},
        "output_config": {"effort": "low", "format": {"type": "json_schema", "schema": schema}},
    }


def _claude_read(data):
    _finished(data["stop_reason"], "end_turn")
    text = "".join(b["text"] for b in data["content"] if b["type"] == "text")
    return Answer(text, data["usage"]["input_tokens"], data["usage"]["output_tokens"])


def _gemini_body(system, question, schema):
    return {
        "systemInstruction": {"parts": [{"text": system}]},
        "contents": [{"role": "user", "parts": [{"text": question}]}], "store": False,
        "generationConfig": {
            "maxOutputTokens": MAX_OUTPUT, "thinkingConfig": {"thinkingLevel": "MINIMAL"},
            "responseFormat": {"text": {"mimeType": "APPLICATION_JSON", "schema": schema}},
        },
    }


def _gemini_read(data):
    candidate, = data["candidates"]
    _finished(candidate["finishReason"], "STOP")
    text = "".join(p.get("text", "") for p in candidate["content"]["parts"] if not p.get("thought"))
    usage = data["usageMetadata"]
    return Answer(text, usage["promptTokenCount"],
                  usage.get("candidatesTokenCount", 0) + usage.get("thoughtsTokenCount", 0))


def _mistral_body(system, question, schema):
    return {
        "model": "mistral-small-2603", "max_tokens": MAX_OUTPUT, "stream": False, "reasoning_effort": "none",
        "messages": [{"role": "system", "content": system}, {"role": "user", "content": question}],
        "response_format": {"type": "json_schema",
                            "json_schema": {"name": "route", "schema": schema, "strict": True}},
    }


def _mistral_read(data):
    choice, = data["choices"]
    _finished(choice["finish_reason"], "stop")
    text = choice["message"]["content"]
    if not isinstance(text, str):
        raise VendorError("예상하지 못한 응답 형식", billed=True)
    return Answer(text, data["usage"]["prompt_tokens"], data["usage"]["completion_tokens"])


# List prices for the global endpoints in December 2026. Recheck them before a paid run.
MODELS = {m.key: m for m in (
    Model("luna", "GPT-6 Luna", "OPENAI_API_KEY", 0.10, 0.50,
          "https://api.openai.com/v1/responses", _bearer, _openai_body, _openai_read, "sk-"),
    Model("haiku", "Claude Haiku 5.5", "ANTHROPIC_API_KEY", 0.10, 0.50,
          "https://api.anthropic.com/v1/messages", _claude_headers, _claude_body, _claude_read, "sk-ant-"),
    Model("gemini", "Gemini 3.5 Flash-Lite", "GEMINI_API_KEY", 0.30, 2.50,
          "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent",
          lambda key: {"x-goog-api-key": key}, _gemini_body, _gemini_read),
    Model("small", "Mistral Small 4", "MISTRAL_API_KEY", 0.15, 0.60,
          "https://api.mistral.ai/v1/chat/completions", _bearer, _mistral_body, _mistral_read),
)}


MAX_AGENT_OUTPUT = 16_000  # Reasoning tokens count too, and a cut answer cannot be used.
CACHE_WRITE = 1.25  # Both vendors bill input written to the cache at this multiple of the input price.


@dataclass(frozen=True)
class Agent:
    """A model for the assistant. The trial app or the server fills in the instructions, the tools and the messages."""
    key: str  # The name that LEAP_ZERO_RETENTION approves.
    name: str
    price_in: float  # USD per million tokens
    price_read: float  # Input read from the cache
    price_out: float
    body: dict
    long: dict | None = None  # Multipliers for the whole request when its prompt is over this many tokens.

    def cost(self, fresh: int, read: int, written: int, out: int) -> float:
        """USD. `fresh` is input that was neither read from the cache nor written to it."""
        many = self.long if self.long and fresh + read + written > self.long["over"] else {"in": 1, "out": 1}
        paid_in = fresh * self.price_in + read * self.price_read + written * self.price_in * CACHE_WRITE
        return (paid_in * many["in"] + out * self.price_out * many["out"]) / 1e6


# The messages come last, so each request starts with the very bytes of the one before it.
def _claude_agent(model):
    return {
        "model": model, "max_tokens": MAX_AGENT_OUTPUT, "output_config": {"effort": "medium"},
        "cache_control": {"type": "ephemeral"}, "tools": "{{tools}}", "system": "{{instructions}}", "messages": "{{messages}}",
    }


def _openai_agent(model):
    return {
        "model": model, "store": False, "include": ["reasoning.encrypted_content"], "reasoning": {"effort": "medium"},
        "max_output_tokens": MAX_AGENT_OUTPUT, "parallel_tool_calls": True,
        "tools": "{{tools}}", "instructions": "{{instructions}}", "input": "{{messages}}",
    }


_GPT_LONG = {"over": 272_000, "in": 2, "out": 1.5}
# The default model first, then the careful one. Anthropic's prices are from its pricing page in December 2026.
# OpenAI's page could not be opened, so its prices are from search results that quote it.
AGENTS = {
    "luna": (Agent("luna", "GPT-6 Luna", 0.10, 0.01, 0.50, _openai_agent("gpt-6-luna"), _GPT_LONG),
             Agent("sol", "GPT-6.2 Sol", 2, 0.10, 10, _openai_agent("gpt-6.2-sol"), _GPT_LONG)),
    "haiku": (Agent("haiku", "Claude Haiku 5.5", 0.10, 0.01, 0.50, _claude_agent("claude-haiku-5-5"), {"over": 100_000, "in": 5, "out": 5}),
              Agent("sonnet", "Claude Sonnet 5.6", 2, 0.10, 10, _claude_agent("claude-sonnet-5-6"))),
}


def clean_key(raw: str) -> str:
    """Undo paste accidents that have only one possible reading: repeats, quotes, spaces, control characters."""
    parts = ["".join(c for c in part if c.isprintable() and c != "\ufeff").strip("\"'") for part in raw.split()]
    parts = [part for part in parts if part]
    # The same key on two lines, or twice in a row, is still one key. Different values are left for key_problem.
    key = parts[0] if len(set(parts)) == 1 else " ".join(parts)
    for size in range(20, len(key) // 2 + 1):
        if len(key) % size == 0 and key == key[:size] * (len(key) // size):
            return key[:size]
    return key


def key_problem(model: Model, key: str) -> str:
    """Name a mistake that clean_key cannot undo, without showing any part of the key."""
    if not all("!" <= c <= "~" for c in key):
        return "공백이나 보이지 않는 문자가 섞여 있음"
    if key.startswith("$env:") or "Read-Host" in key:
        return "키 대신 명령어가 들어감"
    if len(key) < 20:
        return "너무 짧음"
    if "admin" in key[:16]:
        return "관리자용 키임. 일반 API 키가 필요함"
    if not key.startswith(model.prefix) or (model.prefix == "sk-" and key.startswith("sk-ant-")):
        return f"{model.prefix}로 시작하는 {model.name} 키가 아님"
    return ""


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None  # A redirect must not carry the key to another host.


def https(url: str, headers: dict, body: bytes, timeout: float = 60, limit: int = MAX_BODY) -> bytes:
    request = urllib.request.Request(url, data=body, headers=headers, method="POST")
    with urllib.request.build_opener(_NoRedirect).open(request, timeout=timeout) as response:
        data = response.read(limit + 1)
    if len(data) > limit:
        raise VendorError("응답이 너무 큼", billed=True)
    return data


# Google answers 400, not 401, to an invalid key.
_HINTS = {400: "API 키, 모델 이름 또는 요청 형식 확인", 401: "키가 틀렸거나 폐기됐거나 권한이 부족함", 402: "API 크레딧이 없음. 콘솔에서 충전",
          403: "키 권한 또는 모델 접근 확인", 404: "모델 이름 확인", 422: "요청 형식 확인", 429: "호출 한도 또는 API 크레딧 부족"}


def error_code(error: urllib.error.HTTPError) -> str:
    """Letters and underscores only, so a key, a number or a sentence can never pass."""
    try:
        detail = json.loads(error.read(16 * 1024))["error"]
        found = [detail.get(name) for name in ("code", "type", "status")]
    except (OSError, ValueError, KeyError, TypeError, AttributeError):
        return ""
    return next((c for c in found if isinstance(c, str) and re.fullmatch(r"[A-Za-z_]{3,48}", c)), "")


def ask(model: Model, key: str, system: str, question: str, schema: dict, *,
        send=https, sleep=time.sleep, attempts: int = 3) -> tuple[Answer, float]:
    """Return the answer and the seconds taken by the successful attempt."""
    headers = {"Content-Type": "application/json", "User-Agent": "routing-eval/1", **model.headers(key)}
    body = json.dumps(model.body(system, question, schema), ensure_ascii=False).encode()
    for attempt in range(attempts):
        started = time.perf_counter()
        try:
            data = json.loads(send(model.url, headers, body))
            seconds = time.perf_counter() - started
            return model.read(data), seconds
        except urllib.error.HTTPError as error:
            detail = error_code(error)
            error.close()
            detail = f" [{detail}]" if detail else ""
            if error.code in RETRY and attempt < attempts - 1:
                wait = error.headers.get("Retry-After", "") if error.headers else ""
                sleep(min(int(wait), 30) if wait.isdigit() else 2 * 3 ** attempt)
                continue
            if error.code in _HINTS:
                raise VendorError(f"HTTP {error.code}: {_HINTS[error.code]}{detail}", fatal=True) from None
            raise VendorError(f"HTTP {error.code}{detail}") from None
        except (urllib.error.URLError, TimeoutError, ConnectionError) as error:
            # The vendor may have finished and billed a request that timed out here. Do not repeat it.
            timed_out = isinstance(error, TimeoutError) or isinstance(getattr(error, "reason", None), TimeoutError)
            raise VendorError("시간 초과" if timed_out else "연결 실패", billed=timed_out) from None
        except (KeyError, IndexError, TypeError, ValueError):
            raise VendorError("예상하지 못한 응답 형식", billed=True) from None
    raise AssertionError("unreachable")
