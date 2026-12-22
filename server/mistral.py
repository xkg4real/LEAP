"""One Mistral tool selection per request. No model-generated text is displayed."""
import sys

import httpx

from .providers import Profile, TipMenu
from .wire import parse_object

URL = "https://api.mistral.ai/v1/chat/completions"
MODELS = {
    Profile.FLASH: ("mistral-5-0-flash", "low"),
    Profile.SMALL: ("mistral-small-2603", "none"),
}
TOOL_NAME = "select_demo_tip"


def tool_result(body: bytearray, model: str) -> str:
    # Ignore all free text and reasoning, including any strings adjacent to a valid call.
    result = parse_object(body)
    if result.get("model") != model or "error" in result:
        raise ValueError
    choice, = result["choices"]
    message = choice["message"]
    call, = message["tool_calls"]
    function = call["function"]
    if (choice["finish_reason"] != "tool_calls" or message.get("role") != "assistant"
            or call["type"] != "function" or function["name"] != TOOL_NAME):
        raise ValueError
    args = function["arguments"]
    if isinstance(args, str):
        args = parse_object(args)
    if not isinstance(args, dict) or set(args) != {"tip"} or type(args["tip"]) is not str:
        raise ValueError
    return args["tip"]


class Mistral:
    def __init__(self, profile: Profile, key: str, *, transport: httpx.AsyncBaseTransport | None = None):
        if profile not in MODELS or not key or not key.isascii() or not key.isprintable() or " " in key:
            raise ValueError("잘못된 모델 설정입니다.")
        self.profile = profile
        self._key = key
        self._transport = transport

    async def choose(self, menu: TipMenu) -> str:
        model, effort = MODELS[self.profile]
        function = {
            "name": TOOL_NAME,
            "description": "목록에서 가장 도움이 될 안내 한 가지를 고르세요.",
            "parameters": {
                "type": "object",
                "properties": {"tip": {"type": "string", "enum": menu.options}},
                "required": ["tip"],
                "additionalProperties": False,
            },
        }
        payload = {
            "model": model,
            "messages": [{"role": "user", "content": menu.instruction}],
            "tools": [{"type": "function", "function": function}],
            "tool_choice": "any", "parallel_tool_calls": False, "stream": False,
            "reasoning_effort": effort, "max_tokens": 1024,
        }
        async with httpx.AsyncClient(
            headers={"Authorization": f"Bearer {self._key}", "Accept-Encoding": "identity"},
            timeout=httpx.Timeout(20, connect=5), trust_env=False,
            follow_redirects=False, transport=self._transport,
        ) as client:
            async with client.stream("POST", URL, json=payload) as response:
                if response.is_error:
                    print(f"Mistral HTTP {response.status_code}", file=sys.stderr)
                response.raise_for_status()
                if response.headers.get("content-type", "").partition(";")[0].strip().lower() != "application/json":
                    raise ValueError
                body = bytearray()
                async for block in response.aiter_bytes():
                    if len(body) + len(block) > 64 * 1024:
                        raise ValueError
                    body.extend(block)
                return tool_result(body, model)
