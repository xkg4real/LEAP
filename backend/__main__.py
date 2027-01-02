"""Start the server, or explain which release condition is missing.

  python -m backend --mock                 Local server with fixed answers. No key, no vendor, loopback only.
  python -m backend --try luna             Type questions here. The whole server runs with a real model and your key.
  python -m backend --try luna --agent     The same for the assistant, which gets the example records of the app.
  python -m backend                        Refuses to start until every condition below is met.
  python -m backend --block <number>       Stop the user whom an AI company named by this number, for 30 days or --days. The server may be running.
  python -m backend --unblock <number>     Let that user in again.
"""
import argparse
import getpass
import json
import logging
import os
import re
import sqlite3
import sys
import time
import uuid
import warnings
from dataclasses import dataclass
from datetime import datetime, timedelta
from pathlib import Path

from ml import agent, vendors

from .app import create_app
from .assistant import FRESH, PAGES, Assistant
from .integrity import GoogleAccess, PlayIntegrity
from .limits import COST_DAYS, KST, Ledger, Tally, cost_report, date_of, talking, today
from .sessions import COMPANIES, Refused, Sessions, digest

NAMES = {"openai": "OpenAI", "anthropic": "Anthropic"}  # As leap.provider writes them, which the user reads and consents to.
MAX_DAYS = 30  # The longest block that the app's terms tell the user about.
# With so many connections, or requests that have not quite ended, uvicorn turns away whoever comes next. One connection can have two of those.
# deploy/Caddyfile opens less than half as many, so that a crowd waits for its turn there.
CONNECTIONS = 500
log = logging.getLogger("leap.backend")


@dataclass(frozen=True)
class AgentSettings:
    secret: bytes
    monthly_usd: float
    everyone_usd: float | None
    engines: list[tuple[vendors.Model, str]]
    cancel: bool
    fresh_share: float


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


def random_secret(env, name: str) -> str:
    """Empty unless it has the shape of `openssl rand -hex 32`. Whoever has a session could try out words that somebody thought of."""
    value = env.get(name, "").lower()
    return value if re.fullmatch("[0-9a-f]{64}", value) else ""


def engines_of(env, name: str, known, approved: set[str], needs, missing: list[str]) -> list[tuple[vendors.Model, str]]:
    """The models of one setting with their keys. A value is never repeated: a key pasted into the wrong line would end up in the log."""
    engines = []
    for n, one in enumerate(names(env, name), 1):
        if one not in known or vendors.MODELS[one].company not in COMPANIES:
            missing.append(f"{name}: {n}번째 이름은 쓸 수 있는 모델이 아님")
            continue
        model = vendors.MODELS[one]
        for key, title in needs(model):
            if key not in approved:
                missing.append(f"LEAP_ZERO_RETENTION: {title}의 무보관 승인 확인 뒤 {key} 추가")
        key = vendors.clean_key(env.get(model.env, ""))
        mistake = vendors.key_problem(model, key)
        if mistake:
            missing.append(f"{model.env}: {model.name} API 키" + (f" ({mistake})" if key else ""))
        engines.append((model, key))
    return engines


def agent_settings(env, approved: set[str], missing: list[str]) -> AgentSettings | None:
    """The assistant stays closed when none of its settings is there. One of them means that it should open, so the rest must follow."""
    if not any(env.get(name) for name in ("LEAP_AGENT_MODELS", "LEAP_AGENT_MONTHLY_USD", "LEAP_AGENT_DAILY_USD", "LEAP_STATE_SECRET")):
        return None
    secret = random_secret(env, "LEAP_STATE_SECRET")
    if not secret or secret == random_secret(env, "LEAP_SESSION_SECRET"):
        missing.append("LEAP_STATE_SECRET: openssl rand -hex 32로 만든 값. LEAP_SESSION_SECRET과 달라야 함")
    monthly = usd(env, "LEAP_AGENT_MONTHLY_USD")
    if not monthly:
        missing.append("LEAP_AGENT_MONTHLY_USD: 비서의 월 비용 상한 (0보다 크고 1000 이하)")
    # Empty means a tenth of the month. A mistyped value must not quietly mean the same.
    everyone = usd(env, "LEAP_AGENT_DAILY_USD") if env.get("LEAP_AGENT_DAILY_USD") else None
    if everyone == 0:
        missing.append("LEAP_AGENT_DAILY_USD: 모두의 하루 비용 상한 (0보다 크고 1000 이하). 비우면 월 상한의 10분의 1")
    switch = env.get("LEAP_AGENT_CANCEL", "")
    if switch not in ("", "on", "off"):
        missing.append("LEAP_AGENT_CANCEL: 해지를 받으려면 on, 아니면 비움")
    share = usd(env, "LEAP_AGENT_FRESH_SHARE") if env.get("LEAP_AGENT_FRESH_SHARE") else FRESH
    if not 0 < share <= 1:
        missing.append("LEAP_AGENT_FRESH_SHARE: 처음 온 지 7일이 안 된 설치들이 쓸 수 있는 하루 비용의 몫 (0보다 크고 1 이하). 비우면 0.5")
    if not names(env, "LEAP_AGENT_MODELS"):
        missing.append("LEAP_AGENT_MODELS: 비서가 쓸 회사를 우선순위대로 (예: haiku,luna)")

    def needs(model):
        # Pages go to another model of the same company, which needs its own approval.
        used = (vendors.AGENTS[model.key][0], *([vendors.AGENTS[model.key][PAGES[model.key]]] if switch == "on" else []))
        return {one.key: one.name for one in used}.items()
    engines = engines_of(env, "LEAP_AGENT_MODELS", vendors.AGENTS, approved, needs, missing)
    return AgentSettings(secret.encode(), monthly, everyone, engines, switch == "on", share)


def settings(env) -> tuple[Settings | None, list[str]]:
    """Everything that is missing at once, never a value of a secret."""
    missing = []
    secret = random_secret(env, "LEAP_SESSION_SECRET")
    if not secret:
        missing.append("LEAP_SESSION_SECRET: openssl rand -hex 32로 만든 값 (16진수 64자)")
    database = env.get("LEAP_DATABASE", "")
    if not database:
        missing.append("LEAP_DATABASE: 횟수와 비용을 저장할 파일 경로")
    approved = set(names(env, "LEAP_ZERO_RETENTION"))
    # Without models for the questions there is no /v1/route, and the assistant can open alone.
    monthly, wanted = usd(env, "LEAP_MONTHLY_USD"), names(env, "LEAP_MODELS")
    if wanted and not monthly:
        missing.append("LEAP_MONTHLY_USD: 월 비용 상한 (0보다 크고 1000 이하)")
    if not wanted and not names(env, "LEAP_AGENT_MODELS"):
        missing.append("LEAP_MODELS나 LEAP_AGENT_MODELS: 쓸 모델을 우선순위대로 (예: luna,haiku)")
    engines = engines_of(env, "LEAP_MODELS", vendors.MODELS, approved, lambda model: [(model.key, model.name)], missing)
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
    return (None if missing else Settings(secret.encode(), database, monthly, engines, package, certificate, helper)), missing


def mock_ask(model, key, system, question, schema, user=""):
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


def mock_verify(integrity: str, install: str, known: str | None):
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
    token = client.post("/v1/session", json={"install": str(uuid.uuid4()), "integrity": "local-trial", "companies": list(COMPANIES)}).json()["token"]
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
    helper = Assistant(ledger=ledger, secret=os.urandom(32), engines=[(model, key)], monthly_usd=cap, daily_usd=cap, everyone_usd=cap, fresh_share=1, send=send)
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


def companies(engines) -> str:
    return ", ".join(dict.fromkeys(NAMES[model.company] for model, _ in engines)) or "-"


def opening(ready: Settings, ledger: Ledger, now: float) -> str:
    """One line to compare with leap.provider of the app, and with the bills of the companies."""
    month = date_of(now)[:7]
    parts = [f"route={companies(ready.engines)}", f"agent={companies(ready.agent.engines if ready.agent else [])}", f"cancel={'on' if ready.agent and ready.agent.cancel else 'off'}",
             f"month={month}", f"route_usd={ledger.spent(month) / 1e6:.4f}", f"agent_usd={ledger.spent(talking(month)) / 1e6:.4f}"]
    return "start " + " ".join(parts)


def switch_user(database: str, number: str, days: int | None, now: float) -> int:
    """Block the user behind a number that LEAP sent to a company, or let them in again when [days] is None."""
    if not re.fullmatch("[0-9a-f]{32}", number):
        print("AI 회사에 보낸 이용자 번호는 0~9와 a~f로 된 32자입니다.", file=sys.stderr)
        return 2
    if not database or not Path(database).is_file():
        print("LEAP_DATABASE에 서버가 쓰는 파일이 없습니다. 서버와 같은 곳에서 실행하세요.", file=sys.stderr)
        return 2
    ledger = Ledger(database)
    if days is None:
        show("막은 것을 풀었습니다." if ledger.unblock(number) else "막혀 있지 않은 번호입니다.")
        return 0
    until = (today(now) + timedelta(days=days)).strftime("%Y-%m-%d")
    ledger.block(number, until)
    show(f"막았습니다. {until}부터 다시 쓸 수 있습니다.")
    return 0


class Grouped(logging.Filter):
    """uvicorn warns about every connection that it turns away. Those lines are counted like the other refusals."""

    def __init__(self, refusals: Tally):
        super().__init__()
        self._refusals = refusals

    def filter(self, record: logging.LogRecord) -> bool:
        if record.levelno != logging.WARNING:
            return True
        self._refusals.add(logging.WARNING, record.getMessage())
        return False


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(prog="python -m backend")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--costs", action="store_true", help=f"최근 {COST_DAYS}일간 업무와 모델별 호출 수, 토큰, 사용료를 JSON으로 조회")
    mode.add_argument("--mock", action="store_true", help="내 컴퓨터에서만 고정된 답으로 시험")
    mode.add_argument("--block", metavar="번호", help="AI 회사가 알려 준 번호의 이용자를 막음")
    mode.add_argument("--unblock", metavar="번호", help="막은 이용자를 풂")
    mode.add_argument("--try", dest="model", choices=("luna", "haiku"), help="본인 키로 실제 모델까지 시험 (유료)")
    parser.add_argument("--agent", action="store_true", help="--try와 함께 쓰면 질문 해석 대신 비서와 대화")
    parser.add_argument("--days", type=int, help=f"--block으로 막을 날 수. 1~{MAX_DAYS}, 적지 않으면 {MAX_DAYS}")
    parser.add_argument("--host", default="127.0.0.1", help="컨테이너 안에서만 0.0.0.0")
    parser.add_argument("--port", type=int, default=8790)
    options = parser.parse_args(argv)
    logging.basicConfig(level=logging.INFO, format="%(message)s")
    logging.getLogger("httpx").setLevel(logging.WARNING)
    if options.agent and not options.model:
        parser.error("--agent는 --try와 함께 씁니다.")
    if options.days is not None and (options.block is None or not 1 <= options.days <= MAX_DAYS):
        parser.error(f"--days는 --block과 함께 1부터 {MAX_DAYS}까지 씁니다.")
    if options.costs:
        try:
            records = cost_report(os.environ.get("LEAP_DATABASE", ""), time.time())
        except (OSError, sqlite3.Error):
            print("LEAP_DATABASE에서 업무별 집계를 읽지 못했습니다. 파일 경로와 서버 버전을 확인하세요.", file=sys.stderr)
            return 2
        print(json.dumps({"timezone": "Asia/Seoul", "days": COST_DAYS, "rows": records}, indent=2))
        return 0
    if options.block is not None:
        return switch_user(os.environ.get("LEAP_DATABASE", ""), options.block, options.days or MAX_DAYS, time.time())
    if options.unblock is not None:
        return switch_user(os.environ.get("LEAP_DATABASE", ""), options.unblock, None, time.time())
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
        ledger.carry()
        log.info(opening(ready, ledger, time.time()))
        helper = ready.agent and Assistant(ledger=ledger, secret=ready.agent.secret, engines=ready.agent.engines, monthly_usd=ready.agent.monthly_usd,
                                             everyone_usd=ready.agent.everyone_usd, cancel=ready.agent.cancel, fresh_share=ready.agent.fresh_share)
        app = create_app(sessions=Sessions(ready.secret), ledger=ledger, monthly_usd=ready.monthly_usd, engines=ready.engines,
                         verify=PlayIntegrity(ready.package, ready.certificate, access), helper=helper)
    import uvicorn
    # The access log would record the address of every request.
    logging.getLogger("uvicorn.error").addFilter(Grouped(app.state.refusals))
    uvicorn.run(app, host=options.host, port=options.port, access_log=False, server_header=False, limit_concurrency=CONNECTIONS)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
