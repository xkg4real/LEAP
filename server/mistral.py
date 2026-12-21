"""One fixed, read-only tool round followed by a streamed qualitative explanation."""
from collections.abc import AsyncIterator
import json
import re

import httpx

from .fixture import QUESTIONS, Topic, summary

URL = "https://api.mistral.ai/v1/chat/completions"
MODEL = "mistral-5-0-flash"
TOOL = {
    "name": "read_demo_summary",
    "description": "현재 질문에 해당하는 합성 자료와 앱이 미리 계산한 결과만 조회합니다.",
    "parameters": {"type": "object", "properties": {}, "additionalProperties": False},
}
SYSTEM = (
    "LEAP 금융 앱의 합성 자료 시연입니다. 현재 질문에는 read_demo_summary로 조회한 결과만 사용하세요. "
    "사용자에게 조회 결과를 그대로 먼저 표시합니다. 그 뒤에 이어질 짧은 한국어 존댓말 설명 한두 문장만 작성하세요. "
    "숫자, 계산, CMA 외 영문, 기호, 마크다운, 링크, 도구 이름을 쓰지 마세요. 마침표, 쉼표, 물음표는 허용합니다. "
    "실제 거래나 해지, 계좌 조회를 했다고 말하지 마세요. 투자나 금융상품은 추천하지 마세요."
)


async def bounded_bytes(response: httpx.Response, limit: int) -> AsyncIterator[bytes]:
    response.raise_for_status()
    async for chunk in response.aiter_bytes():
        limit -= len(chunk)
        if limit < 0:
            raise ValueError
        yield chunk


def validated_call(body: bytes) -> dict:
    choice, = json.loads(body)["choices"]
    call, = choice["message"]["tool_calls"]
    function = call["function"]
    args = function["arguments"]
    if isinstance(args, str):
        args = json.loads(args)
    if (choice["finish_reason"] != "tool_calls" or call["type"] != "function"
            or function["name"] != TOOL["name"] or args != {}
            or not re.fullmatch("[a-zA-Z0-9_-]{1,64}", call["id"])):
        raise ValueError
    # Rebuild the call rather than carrying provider text or private reasoning forward.
    return {"id": call["id"], "type": "function", "function": {"name": TOOL["name"], "arguments": "{}"}}


async def events(response: httpx.Response) -> AsyncIterator[str]:
    pending = b""
    data = []
    async for block in bounded_bytes(response, 256 * 1024):
        *lines, pending = (pending + block).split(b"\n")
        for line in lines:
            line = line.removesuffix(b"\r")
            if line.startswith(b"data:"):
                data.append(line[5:].lstrip())
            elif not line and data:
                payload = b"\n".join(data).decode("utf-8")
                data.clear()
                if payload == "[DONE]":
                    return
                yield payload
    # A connection closing mid-response must not look like a successful answer.
    raise ValueError


def text_delta(payload: str, stopped: bool) -> tuple[str, bool]:
    chunk = json.loads(payload)
    if chunk.get("choices") == [] and "usage" in chunk:
        return "", stopped
    if stopped:
        raise ValueError
    choice, = chunk["choices"]
    delta = choice["delta"]
    if delta.get("tool_calls") or choice.get("finish_reason") not in (None, "stop"):
        raise ValueError
    content = delta.get("content")
    if isinstance(content, list):
        # Reasoning models may mix thinking and public text chunks.
        content = "".join(part["text"] for part in content if part.get("type") == "text")
    return content or "", choice.get("finish_reason") == "stop"


# This is a display filter only. No model text is accepted as a command.
def checked_sentence(text: str) -> str:
    if not re.fullmatch(r"[가-힣 .,?!·‘’“”'()\n]+", text.replace("CMA", "")):
        raise ValueError
    compact = re.sub("[^가-힣]", "", text)
    if re.search(
        r"완료|확정|처리했|처리됐|해드렸|성공했|보냈|신청했|입금했|송금했|출금했|잔액조회했|"
        r"(해지|결제|취소|이체|환불|승인|청구|송금|출금|입금)(을|를|이|가|은|는)?"
        r"(했|됐|되었|하였|마쳤|마쳤어|해드|진행했|처리|하겠|할게|했습니다)",
        compact,
    ):
        raise ValueError
    return text


async def explain(topic: Topic, history: list[Topic], key: str, transport=None) -> AsyncIterator[str]:
    messages = [{"role": "system", "content": SYSTEM}]
    for previous in history:
        messages.extend([
            {"role": "user", "content": QUESTIONS[previous]},
            {"role": "assistant", "content": summary(previous)},
        ])
    messages.append({"role": "user", "content": QUESTIONS[topic]})
    params = {"model": MODEL, "messages": messages, "max_tokens": 1024, "reasoning_effort": "low"}
    async with httpx.AsyncClient(
        headers={"Authorization": f"Bearer {key}", "Accept-Encoding": "identity"},
        timeout=httpx.Timeout(20, connect=5), trust_env=False, follow_redirects=False, transport=transport,
    ) as client:
        request = dict(params, tools=[{"type": "function", "function": TOOL}],
                       tool_choice="any", parallel_tool_calls=False, stream=False)
        async with client.stream("POST", URL, json=request) as response:
            call = validated_call(b"".join([part async for part in bounded_bytes(response, 64 * 1024)]))

        facts = summary(topic)
        messages.extend([
            {"role": "assistant", "content": "", "tool_calls": [call]},
            {"role": "tool", "tool_call_id": call["id"], "name": TOOL["name"], "content": facts},
        ])
        async with client.stream("POST", URL, json=dict(params, stream=True)) as response:
            response.raise_for_status()
            yield facts + "\n\n"
            length = 0
            stopped = False
            pending = ""
            has_text = False
            async for payload in events(response):
                text, stopped = text_delta(payload, stopped)
                length += len(text)
                if length > 400:
                    raise ValueError
                pending += text
                # Provider tokens can split words and abbreviations anywhere.
                while end := re.search(r"[.?!\n]", pending):
                    sentence, pending = pending[:end.end()], pending[end.end():]
                    if re.search(r"[가-힣]", sentence):
                        has_text = True
                    yield checked_sentence(sentence)
            if not stopped:
                raise ValueError
            if pending.strip():
                yield checked_sentence(pending)
                has_text = has_text or bool(re.search(r"[가-힣]", pending))
            if not has_text:
                raise ValueError
