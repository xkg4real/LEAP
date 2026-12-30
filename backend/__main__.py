"""Start the server, or explain which release condition is missing.

  python -m backend --mock                 Local server with fixed answers. No key, no vendor, loopback only.
  python -m backend --try luna             Type questions here. The whole server runs with a real model and your key.
  python -m backend --try luna --agent     The same for the assistant, which gets the example records of the app.
  python -m backend                        Refuses to start until every condition below is met.
"""
import argparse
import getpass
import json
import logging
import os
import re
import sys
import time
import uuid
import warnings
from dataclasses import dataclass
from datetime import datetime

from ml import agent, vendors

from .app import create_app
from .assistant import PAGES, Assistant
from .integrity import GoogleAccess, PlayIntegrity
from .limits import KST, Ledger
from .sessions import Refused, Sessions, digest


@dataclass(frozen=True)
class AgentSettings:
    secret: bytes
    monthly_usd: float
    everyone_usd: float | None
    engines: list[tuple[vendors.Model, str]]


@dataclass(frozen=True)
class Settings:
    secret: bytes
    database: str
    monthly_usd: float
    engines: list[tuple[vendors.Model, str]]
    package: str
    certificate: str
    agent: AgentSettings | None


def usd(env, name: str) -> float:
    """0 when it is missing or out of range."""
    try:
        value = float(env.get(name, ""))
    except ValueError:
        return 0.0
    return value if 0 < value <= 1000 else 0.0


def names(env, name: str) -> list[str]:
    return list(dict.fromkeys(one.strip() for one in env.get(name, "").split(",") if one.strip()))


def agent_settings(env, approved: set[str], missing: list[str]) -> AgentSettings | None:
    """The assistant stays closed when none of its settings is there. One of them means that it should open, so the rest must follow."""
    if not any(env.get(name) for name in ("LEAP_AGENT_MODELS", "LEAP_AGENT_MONTHLY_USD", "LEAP_AGENT_DAILY_USD", "LEAP_STATE_SECRET")):
        return None
    secret = env.get("LEAP_STATE_SECRET", "").encode()
    if len(secret) < 32 or secret == env.get("LEAP_SESSION_SECRET", "").encode():
        missing.append("LEAP_STATE_SECRET: LEAP_SESSION_SECRET과 다른 32바이트 이상의 무작위 값")
    monthly = usd(env, "LEAP_AGENT_MONTHLY_USD")
    if not monthly:
        missing.append("LEAP_AGENT_MONTHLY_USD: 비서의 월 비용 상한 (0보다 크고 1000 이하)")
    # Empty means a tenth of the month. A mistyped value must not quietly mean the same.
    everyone = usd(env, "LEAP_AGENT_DAILY_USD") if env.get("LEAP_AGENT_DAILY_USD") else None
    if everyone == 0:
        missing.append("LEAP_AGENT_DAILY_USD: 모두의 하루 비용 상한 (0보다 크고 1000 이하). 비우면 월 상한의 10분의 1")
    engines = []
    wanted = names(env, "LEAP_AGENT_MODELS")
    if not wanted:
        missing.append("LEAP_AGENT_MODELS: 비서가 쓸 회사를 우선순위대로 (예: haiku,luna)")
    for name in wanted:
        if name not in vendors.AGENTS:
            missing.append(f"LEAP_AGENT_MODELS: 알 수 없는 모델 {name[:20]}")
            continue
        model = vendors.MODELS[name]
        # Pages go to another model of the same company, which needs its own approval.
        for used in {one.key: one for one in (vendors.AGENTS[name][0], vendors.AGENTS[name][PAGES[name]])}.values():
            if used.key not in approved:
                missing.append(f"LEAP_ZERO_RETENTION: 비서가 쓰는 {used.name}의 무보관 승인 확인 뒤 {used.key} 추가")
        key = vendors.clean_key(env.get(model.env, ""))
        if not key or vendors.key_problem(model, key):
            missing.append(f"{model.env}: {model.name} API 키")
        engines.append((model, key))
    return AgentSettings(secret, monthly, everyone, engines)


def settings(env) -> tuple[Settings | None, list[str]]:
    """Everything that is missing at once, never a value of a secret."""
    missing = []
    secret = env.get("LEAP_SESSION_SECRET", "").encode()
    if len(secret) < 32:
        missing.append("LEAP_SESSION_SECRET: 32바이트 이상의 무작위 값")
    database = env.get("LEAP_DATABASE", "")
    if not database:
        missing.append("LEAP_DATABASE: 횟수와 비용을 저장할 파일 경로")
    monthly = usd(env, "LEAP_MONTHLY_USD")
    if not monthly:
        missing.append("LEAP_MONTHLY_USD: 월 비용 상한 (0보다 크고 1000 이하)")
    approved = set(names(env, "LEAP_ZERO_RETENTION"))
    engines = []
    wanted = names(env, "LEAP_MODELS")
    if not wanted:
        missing.append("LEAP_MODELS: 쓸 모델을 우선순위대로 (예: luna,haiku)")
    for name in wanted:
        model = vendors.MODELS.get(name)
        if model is None:
            missing.append(f"LEAP_MODELS: 알 수 없는 모델 {name[:20]}")
            continue
        key = vendors.clean_key(env.get(model.env, ""))
        if name not in approved:
            missing.append(f"LEAP_ZERO_RETENTION: {model.name}의 무보관 승인 확인 뒤 {name} 추가")
        if not key or vendors.key_problem(model, key):
            missing.append(f"{model.env}: {model.name} API 키")
        engines.append((model, key))
    package = env.get("LEAP_PACKAGE", "")
    if not re.fullmatch(r"[a-z][a-z0-9_]*([.][a-z][a-z0-9_]*)+", package):
        missing.append("LEAP_PACKAGE: Play에 등록한 앱의 패키지 이름")
    certificate = env.get("LEAP_CERTIFICATE", "")
    try:
        digest(certificate)
    except ValueError:
        missing.append("LEAP_CERTIFICATE: Play Console의 앱 서명 키 인증서 SHA-256 지문")
    if not env.get("GOOGLE_APPLICATION_CREDENTIALS"):
        missing.append("GOOGLE_APPLICATION_CREDENTIALS: Play Integrity를 쓸 서비스 계정 파일의 경로")
    if env.get("LEAP_LEGAL_REVIEW") != "done":
        missing.append("LEAP_LEGAL_REVIEW: 국외 이전 법률 검토와 처리방침 시행을 마친 뒤 done")
    helper = agent_settings(env, approved, missing)
    return (None if missing else Settings(secret, database, monthly, engines, package, certificate, helper)), missing


def mock_ask(model, key, system, question, schema):
    """One fixed route, so the phone can be tried without a model. It says nothing about accuracy."""
    text = '{"intent": "SUBSCRIPTIONS", "service": "netflix", "period": "last_month"}'
    return vendors.Answer(text, 1000, 30), 0.1


def mock_send(url, headers, body, seconds, limit):
    """The assistant without a model, in the format of GPT-6 Luna: one tool, then the end of the talk."""
    asked = json.loads(body)
    tools, last = [tool["name"] for tool in asked["tools"]], asked["input"][-1]
    call = (tools[0], "{}")
    if last.get("type") == "function_call_output":
        ends = {"report_today": '{"items":[]}', "finish": '{"result":"stopped","seen":null,"until":null,"note":null}'}
        call = next(((name, ends[name]) for name in tools if name in ends), None)
    item = {"type": "message", "content": [{"type": "output_text", "text": "시험용 서버의 답이에요."}]} if call is None else \
        {"type": "function_call", "call_id": f"mock-{len(asked['input'])}", "name": call[0], "arguments": call[1]}
    return json.dumps({"status": "completed", "output": [item], "usage": {"input_tokens": 1000, "output_tokens": 30}}).encode()


def mock_verify(integrity: str, install: str):
    if integrity != "local-trial":
        raise Refused("trial")


def show(text: str):
    print(text, flush=True)


def own_key(model: vendors.Model, secret) -> str | None:
    key = vendors.clean_key(os.environ.get(model.env, "") or secret(f"{model.name} API 키 (화면에 보이지 않음): "))
    mistake = vendors.key_problem(model, key)
    if mistake:
        show(f"{model.env}: {mistake}")
    return None if mistake else key


def local(app):
    """A client of the app inside this process, and the header of its session. No port is opened."""
    with warnings.catch_warnings():
        warnings.simplefilter("ignore")  # A notice for developers about the test client's own dependency.
        from fastapi.testclient import TestClient
    client = TestClient(app)
    token = client.post("/v1/session", json={"install": str(uuid.uuid4()), "integrity": "local-trial"}).json()["token"]
    return client, {"Authorization": f"Bearer {token}"}


def try_model(name: str, read=input, secret=getpass.getpass, ask=None) -> int:
    """Send typed questions through the real server code: session, limits, cost, vendor and code check."""
    model = vendors.MODELS[name]
    key = own_key(model, secret)
    if key is None:
        return 2
    ledger, cap = Ledger(":memory:"), 0.05
    client, headers = local(create_app(sessions=Sessions(os.urandom(32)), ledger=ledger, monthly_usd=cap, daily=100, engines=[(model, key)],
                                       verify=mock_verify, **({"ask": ask} if ask else {})))
    show(f"{model.name}에 문장을 그대로 보냅니다. 개인정보는 적지 마세요. 이번 실행의 비용 상한은 ${cap}이고, 빈 줄을 넣으면 끝납니다.")
    while True:
        try:
            question = read("질문> ").strip()
        except (EOFError, KeyboardInterrupt):
            question = ""
        if not question:
            return 0
        reply = client.post("/v1/route", json={"question": question}, headers=headers)
        body = reply.json()
        show(f"  {body['intent']}, {body['service']}, {body['period']}" if reply.status_code == 200 else
             f"  답하지 못함: {body['code']} (HTTP {reply.status_code})")
        show(f"  지금까지 최대 약 ${ledger.total() / 1e6:.4f}")


def try_agent(name: str, read=input, secret=getpass.getpass, send=vendors.https) -> int:
    """Talk with the assistant through the real server code. The app's example records answer its tools."""
    model = vendors.MODELS[name]
    key = own_key(model, secret)
    if key is None:
        return 2
    samples = json.loads((agent.FOLDER / "agent_samples.json").read_text(encoding="utf-8"))
    ledger, cap = Ledger(":memory:"), 0.05
    # The examples have a date of their own, and the server only takes the date of its clock.
    noon, started = datetime.fromisoformat(samples["today"]).replace(hour=12, tzinfo=KST).timestamp(), time.monotonic()
    helper = Assistant(ledger=ledger, secret=os.urandom(32), engines=[(model, key)], monthly_usd=cap, daily_usd=cap, everyone_usd=cap, send=send)
    client, headers = local(create_app(sessions=Sessions(os.urandom(32)), ledger=ledger, monthly_usd=cap, engines=[], verify=mock_verify,
                                       now=lambda: noon + time.monotonic() - started, helper=helper))
    show(f"{vendors.AGENTS[name][0].name}에 문장과 앱의 예시 내역을 보냅니다. 개인정보는 적지 마세요. 이번 실행의 비용 상한은 ${cap}이고, 빈 줄을 넣으면 끝납니다.")
    before = []
    while True:
        try:
            question = read("질문> ").strip()
        except (EOFError, KeyboardInterrupt):
            question = ""
        if not question:
            return 0
        body = {"kind": "chat", "edition": samples["edition"], "today": samples["today"], "demo": True, "shops": False, "before": before[-6:], "say": question}
        while True:
            reply = client.post("/v1/agent", json=body, headers=headers)
            step = reply.json()
            if "calls" not in step:
                break
            show("  조회: " + ", ".join(call["name"] for call in step["calls"]))
            body = {"state": step["state"], "results": [example(samples["results"], call) for call in step["calls"]]}
        if "says" in step:
            show("  " + step["says"].replace("\n", "\n  "))
            before += [{"mine": True, "text": question}, {"mine": False, "text": step["says"]}]
        else:
            show(f"  답하지 못함: {step.get('code') or step['stopped']} (HTTP {reply.status_code})")
        show(f"  지금까지 최대 약 ${ledger.total() / 1e6:.4f}")


def example(results: dict, call: dict) -> dict:
    if call["name"] in results and call["name"] != "calculate":
        return {"id": call["id"], "content": results[call["name"]]}
    return {"id": call["id"], "content": "예시에서는 쓸 수 없는 도구예요. 지금까지 조회한 값으로 답하세요.", "failed": True}


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(prog="python -m backend")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--mock", action="store_true", help="내 컴퓨터에서만 고정된 답으로 시험")
    mode.add_argument("--try", dest="model", choices=("luna", "haiku"), help="본인 키로 실제 모델까지 시험 (유료)")
    parser.add_argument("--agent", action="store_true", help="--try와 함께 쓰면 질문 해석 대신 비서와 대화")
    parser.add_argument("--host", default="127.0.0.1", help="컨테이너 안에서만 0.0.0.0")
    parser.add_argument("--port", type=int, default=8790)
    options = parser.parse_args(argv)
    logging.basicConfig(level=logging.INFO, format="%(message)s")
    logging.getLogger("httpx").setLevel(logging.WARNING)
    if options.agent and not options.model:
        parser.error("--agent는 --try와 함께 씁니다.")
    if options.model:
        return (try_agent if options.agent else try_model)(options.model)
    if options.mock:
        if options.host != "127.0.0.1":
            parser.error("--mock은 이 컴퓨터에서만 쓸 수 있습니다.")
        ledger, engines = Ledger(":memory:"), [(vendors.MODELS["luna"], "")]
        app = create_app(sessions=Sessions(os.urandom(32)), ledger=ledger, monthly_usd=1, engines=engines, verify=mock_verify, ask=mock_ask,
                         helper=Assistant(ledger=ledger, secret=os.urandom(32), engines=engines, monthly_usd=1, everyone_usd=1, send=mock_send))
    else:
        ready, missing = settings(os.environ)
        if ready is None:
            # There is no flag to skip this. An open endpoint would let anyone spend the monthly budget.
            print("아직 시작할 수 없습니다. 남은 조건:", *[f"- {item}" for item in missing], sep="\n", file=sys.stderr)
            return 2
        try:
            access = GoogleAccess()
        except Exception:  # google-auth raises several kinds. The file's content must not reach the log.
            print("GOOGLE_APPLICATION_CREDENTIALS의 서비스 계정 파일을 읽지 못했습니다.", file=sys.stderr)
            return 2
        ledger = Ledger(ready.database)
        helper = ready.agent and Assistant(ledger=ledger, secret=ready.agent.secret, engines=ready.agent.engines, monthly_usd=ready.agent.monthly_usd,
                                             everyone_usd=ready.agent.everyone_usd)
        app = create_app(sessions=Sessions(ready.secret), ledger=ledger, monthly_usd=ready.monthly_usd, engines=ready.engines,
                         verify=PlayIntegrity(ready.package, ready.certificate, access), helper=helper)
    import uvicorn
    # The access log would record the address of every request.
    uvicorn.run(app, host=options.host, port=options.port, access_log=False, server_header=False)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
