import asyncio
from collections import deque
import json
import secrets
import time

from fastapi import FastAPI, Request, Response
from fastapi.responses import StreamingResponse
from pydantic import BaseModel, ConfigDict, Field

from .fixture import Topic, approved_tip, mock_tip, summary, tip_menu
from .providers import Profile, TipProvider
from .wire import parse_object

HOSTS = {"127.0.0.1:8787", "localhost:8787", "10.0.2.2:8787"}
BODY_LIMIT = 512


class Demo(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    topic: Topic
    history: list[Topic] = Field(max_length=3)


async def read_demo(request: Request) -> Demo:
    body = bytearray()
    async with asyncio.timeout(4):
        async for chunk in request.stream():
            if len(body) + len(chunk) > BODY_LIMIT:
                raise OverflowError
            body.extend(chunk)
    return Demo.model_validate(parse_object(body))


def limited(times: deque, maximum: int, *, record: bool = True) -> bool:
    now = time.monotonic()
    while times and now - times[0] >= 60:
        times.popleft()
    if len(times) >= maximum:
        return True
    if record:
        times.append(now)
    return False


def event(kind: str, **data) -> bytes:
    return (json.dumps({"type": kind, **data}, ensure_ascii=False) + "\n").encode()


def create_app(code: str, *, provider: TipProvider | None = None) -> FastAPI:
    if provider is not None and not isinstance(provider.profile, Profile):
        raise ValueError("허용되지 않은 모델입니다.")
    source = provider.profile.source if provider is not None else "mock"
    app = FastAPI(docs_url=None, redoc_url=None, openapi_url=None, redirect_slashes=False)
    failures, calls = deque(), deque()
    slots = asyncio.Semaphore(2)

    @app.middleware("http")
    async def local_only(request: Request, call_next):
        hosts = request.headers.getlist("host")
        if len(hosts) != 1 or hosts[0] not in HOSTS or "origin" in request.headers:
            return Response(status_code=403)
        if request.scope["query_string"]:
            return Response(status_code=400)
        response = await call_next(request)
        response.headers["Cache-Control"] = "no-store"
        return response

    @app.get("/health")
    async def health():
        return {"status": "ok"}

    async def stream(demo: Demo):
        yield event("start", source=source)
        if provider is not None:
            try:
                # No provider receives the request, pairing code, history or summary.
                menu = tip_menu(demo.topic)
                async with asyncio.timeout(45), slots:
                    selection = await provider.choose(menu)
                tip = approved_tip(demo.topic, selection)
            except Exception:
                # Credentials and provider responses must never reach a client or log.
                yield event("error", code="upstream")
                return
        else:
            tip = mock_tip(demo.topic, demo.history)
        # No partial answer can escape if the upstream response is invalid.
        yield event("delta", text=summary(demo.topic))
        yield event("delta", text="\n\n" + tip)
        yield event("done")

    @app.post("/v1/demo")
    async def demo(request: Request):
        if limited(failures, 6, record=False):
            return Response(status_code=429)
        auth = request.headers.getlist("authorization")
        if len(auth) != 1 or not secrets.compare_digest(auth[0].encode("latin1"), f"Bearer {code}".encode()):
            failures.append(time.monotonic())
            return Response(status_code=401)
        if limited(calls, 12):
            return Response(status_code=429)
        mime = request.headers.getlist("content-type")
        if len(mime) != 1 or mime[0].partition(";")[0].strip().lower() != "application/json":
            return Response(status_code=415)
        try:
            data = await read_demo(request)
        except OverflowError:
            return Response(status_code=413)
        except (ValueError, TimeoutError):
            return Response(status_code=400)
        return StreamingResponse(stream(data), media_type="application/x-ndjson")

    return app
