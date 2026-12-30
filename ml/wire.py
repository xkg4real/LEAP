"""The assistant's talk in the two vendors' own formats: messages and tools in, calls or an answer out.

AgentClient.kt builds the same requests on a tester's phone. talk.json holds one talk with the exact bodies, and
both sides are tested against it. What a vendor sent goes back to it unchanged, because it refuses a request
whose earlier turns were edited.
"""
import http.client
import json
import urllib.error
from dataclasses import dataclass
from typing import Callable

if __package__:
    from . import vendors
else:
    import vendors

MAX_REPLY = 1024 * 1024
MAX_UNIONS = 16  # Anthropic refuses a request with more nullable places than this in its strict tools.


@dataclass(frozen=True)
class Step:
    """Exactly one of the three. `stopped` is "refused" or "cut"."""
    calls: tuple[dict, ...] = ()
    says: str = ""
    stopped: str = ""


@dataclass(frozen=True)
class Wire:
    tools: Callable[[list[dict]], list[dict]]
    message: Callable[[bool, list[str]], dict]
    results: Callable[[list[dict], str | None], list[dict]]
    step: Callable[[dict], Step]
    received: Callable[[dict], list[dict]]
    used: Callable[[dict], tuple[int, int, int, int]]  # The arguments of Agent.cost.


def dumps(value) -> str:
    return json.dumps(value, ensure_ascii=False, separators=(",", ":"))


def _calls(calls):
    if not calls or not all(isinstance(value, str) for call in calls for value in call.values()):
        raise ValueError
    return Step(calls=tuple(calls))


def _says(text):
    if not text.strip():
        raise ValueError
    return Step(says=text)


def _unions(value) -> int:
    if isinstance(value, dict):
        return ("anyOf" in value or isinstance(value.get("type"), list)) + sum(map(_unions, value.values()))
    return sum(map(_unions, value)) if isinstance(value, list) else 0


def _claude_tools(specs):
    room, tools = MAX_UNIONS, []
    for spec in specs:
        tool = {"name": spec["name"], "description": spec["description"], "input_schema": spec["schema"]}
        unions = _unions(spec["schema"])
        if unions <= room:
            tool["strict"] = True
            room -= unions
        tools.append(tool)
    return tools


def _claude_message(mine, texts):
    return {"role": "user" if mine else "assistant", "content": [{"type": "text", "text": text} for text in texts]}


def _claude_results(results, note):
    blocks = [{"type": "tool_result", "tool_use_id": one["id"], "content": one["content"], **({"is_error": True} if one["failed"] else {})}
              for one in results]
    return [{"role": "user", "content": blocks + ([{"type": "text", "text": note}] if note is not None else [])}]


def _claude_step(data):
    def blocks(kind):
        return [block for block in data["content"] if block["type"] == kind]
    reason = data["stop_reason"]
    if reason == "tool_use":
        if not all(isinstance(block["input"], dict) for block in blocks("tool_use")):
            raise ValueError
        return _calls([{"id": block["id"], "name": block["name"], "arguments": dumps(block["input"])} for block in blocks("tool_use")])
    if reason == "end_turn":
        return _says("".join(block["text"] for block in blocks("text")))
    if reason == "refusal":
        return Step(stopped="refused")
    if reason in ("max_tokens", "model_context_window_exceeded"):
        return Step(stopped="cut")
    raise ValueError


def _claude_used(usage):
    return usage["input_tokens"], usage.get("cache_read_input_tokens") or 0, usage.get("cache_creation_input_tokens") or 0, usage["output_tokens"]


def _openai_tools(specs):
    return [{"type": "function", "name": spec["name"], "description": spec["description"], "parameters": spec["schema"], "strict": True}
            for spec in specs]


def _openai_message(mine, texts):
    return {"role": "user" if mine else "assistant", "content": "\n\n".join(texts)}


def _openai_results(results, note):
    items = [{"type": "function_call_output", "call_id": one["id"], "output": one["content"]} for one in results]
    return items + ([_openai_message(True, [note])] if note is not None else [])


def _openai_step(data):
    if data["status"] != "completed":
        reason = vendors.openai_reason(data)
        if reason != "max_output_tokens" and not vendors.declines(reason):
            raise ValueError
        return Step(stopped="cut" if reason == "max_output_tokens" else "refused")
    # A commentary message tells what the model is doing. It is not the answer.
    parts = [part for item in data["output"] if item["type"] == "message" and item.get("phase") != "commentary" for part in item["content"]]
    calls = [item for item in data["output"] if item["type"] == "function_call"]
    if any(part["type"] == "refusal" for part in parts):
        return Step(stopped="refused")
    if calls:
        return _calls([{"id": item["call_id"], "name": item["name"], "arguments": item["arguments"]} for item in calls])
    return _says("".join(part["text"] for part in parts if part["type"] == "output_text"))


def _openai_used(usage):
    details = usage.get("input_tokens_details") or {}
    read, written = details.get("cached_tokens") or 0, details.get("cache_write_tokens") or 0
    return max(usage["input_tokens"] - read - written, 0), read, written, usage["output_tokens"]


WIRES = {
    "luna": Wire(_openai_tools, _openai_message, _openai_results, _openai_step, lambda data: data["output"], _openai_used),
    "haiku": Wire(_claude_tools, _claude_message, _claude_results, _claude_step,
                  lambda data: [{"role": "assistant", "content": data["content"]}], _claude_used),
}


def _cards(said):
    lines = ["앞의 답에 붙은 확인 카드. 앱이 쓴 내용이에요."]
    lines += [f"- {card['title']}" + "".join(f", {name} {value}" for name, value in card["rows"]) for card in said["cards"]]
    return "\n".join(lines + ([f"상태: {said['state']}"] if said.get("state") is not None else []))


def opening(wire: Wire, before: list[dict], say: str) -> list[dict]:
    """Earlier words and the new ones. A vendor only takes a talk that starts with the user."""
    messages, aside = [], []
    for said in before:
        if said["mine"]:
            messages.append(wire.message(True, aside + [said["text"]]))
            aside = []
            continue
        text = said["text"] if said["text"].strip() else "앱이 답함"
        if messages:
            messages.append(wire.message(False, [text]))
        else:
            aside.append(f"앞서 보여 준 답: {text}")
        if said.get("cards"):
            aside.append(_cards(said))  # The app wrote the cards, so the model must not take them for its own words.
    return messages + [wire.message(True, aside + [say])]


def body(agent: vendors.Agent, instructions: str, tools: list[dict], messages: list[dict], user: dict | None = None) -> dict:
    """[user] is the vendor's field for the number of the person who asks. The trial app has none: its key is the user's own."""
    blanks = {"{{instructions}}": instructions, "{{tools}}": tools, "{{messages}}": messages}
    return {**(user or {}), **{name: blanks.get(value, value) if isinstance(value, str) else value for name, value in agent.body.items()}}


def ask(model: vendors.Model, key: str, body: bytes, *, seconds: float, send=vendors.https) -> dict:
    """The vendor's reply, asked for once. A failure says whether it may cost money, may pass soon or is about these very words."""
    headers = {"Content-Type": "application/json", "User-Agent": "LEAP", **model.headers(key)}
    try:
        data = json.loads(send(model.url, headers, body, seconds, MAX_REPLY))
    except urllib.error.HTTPError as error:
        code = vendors.error_code(error)
        error.close()
        busy = error.code >= 500 or error.code == 429 and code != "insufficient_quota"
        raise vendors.VendorError(f"HTTP {error.code}" + (f" [{code}]" if code else ""), busy=busy, refused=error.code in (400, 403, 413, 422),
                                  declined=error.code == 400 and vendors.declines(code)) from None
    except urllib.error.URLError as error:  # The request was not sent in full, unless it was slow.
        late = isinstance(error.reason, TimeoutError)
        raise vendors.VendorError("시간 초과" if late else "연결 실패", billed=late, busy=not late) from None
    except (OSError, http.client.HTTPException) as error:  # The vendor had the whole request and may have answered it.
        raise vendors.VendorError("시간 초과" if isinstance(error, TimeoutError) else "연결 끊김", billed=True) from None
    except (ValueError, RecursionError):
        raise strange() from None
    if not isinstance(data, dict):
        raise strange()
    return data


def strange() -> vendors.VendorError:
    return vendors.VendorError("예상하지 못한 응답 형식", billed=True)


def used(model: vendors.Model, data: dict) -> tuple[int, int, int, int] | None:
    """Tokens in the order of Agent.cost, or None when the reply does not tell."""
    try:
        tokens = WIRES[model.key].used(data["usage"])
        return tokens if all(isinstance(count, int) and count >= 0 for count in tokens) else None
    except (KeyError, TypeError, AttributeError):
        return None


def read(model: vendors.Model, data: dict) -> tuple[Step, list[dict]]:
    """What the model did, and the items to send back with the next request."""
    wire = WIRES[model.key]
    try:
        step = wire.step(data)
        items = [] if step.stopped else wire.received(data)
        dumps([step.calls, step.says, items]).encode()  # Half of a character pair cannot be sent on.
        return step, items
    except (KeyError, TypeError, AttributeError, ValueError, RecursionError):
        raise strange() from None
