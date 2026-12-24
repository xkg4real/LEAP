"""Start the routing server, or explain which release condition is missing.

  python -m backend --mock         Local server with a fixed answer. No key, no vendor, loopback only.
  python -m backend --try luna     Type questions here. The whole server runs with a real model and your key.
  python -m backend                Refuses to start until every condition below is met.
"""
import argparse
import getpass
import logging
import os
import re
import sys
import uuid
import warnings
from dataclasses import dataclass

from ml import vendors

from .app import create_app
from .integrity import GoogleAccess, PlayIntegrity
from .limits import Ledger
from .sessions import Refused, Sessions, digest


@dataclass(frozen=True)
class Settings:
    secret: bytes
    database: str
    monthly_usd: float
    engines: list[tuple[vendors.Model, str]]
    package: str
    certificate: str


def settings(env) -> tuple[Settings | None, list[str]]:
    """Everything that is missing at once, never a value of a secret."""
    missing = []
    secret = env.get("LEAP_SESSION_SECRET", "").encode()
    if len(secret) < 32:
        missing.append("LEAP_SESSION_SECRET: 32바이트 이상의 무작위 값")
    database = env.get("LEAP_DATABASE", "")
    if not database:
        missing.append("LEAP_DATABASE: 횟수와 비용을 저장할 파일 경로")
    try:
        monthly = float(env.get("LEAP_MONTHLY_USD", ""))
    except ValueError:
        monthly = 0.0
    if not 0 < monthly <= 1000:
        missing.append("LEAP_MONTHLY_USD: 월 비용 상한 (0보다 크고 1000 이하)")
    approved = {name.strip() for name in env.get("LEAP_ZERO_RETENTION", "").split(",")}
    engines = []
    names = [name.strip() for name in env.get("LEAP_MODELS", "").split(",") if name.strip()]
    if not names:
        missing.append("LEAP_MODELS: 쓸 모델을 우선순위대로 (예: luna,haiku)")
    for name in dict.fromkeys(names):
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
    return (None if missing else Settings(secret, database, monthly, engines, package, certificate)), missing


def mock_ask(model, key, system, question, schema):
    """One fixed route, so the phone can be tried without a model. It says nothing about accuracy."""
    text = '{"intent": "SUBSCRIPTIONS", "service": "netflix", "period": "last_month"}'
    return vendors.Answer(text, 1000, 30), 0.1


def mock_verify(integrity: str, install: str):
    if integrity != "local-trial":
        raise Refused("trial")


def show(text: str):
    print(text, flush=True)


def try_model(name: str, read=input, secret=getpass.getpass, ask=None) -> int:
    """Send typed questions through the real server code: session, limits, cost, vendor and code check."""
    with warnings.catch_warnings():
        warnings.simplefilter("ignore")  # A notice for developers about the test client's own dependency.
        from fastapi.testclient import TestClient  # Runs the app inside this process. No port is opened.
    model = vendors.MODELS[name]
    key = vendors.clean_key(os.environ.get(model.env, "") or secret(f"{model.name} API 키 (화면에 보이지 않음): "))
    mistake = vendors.key_problem(model, key)
    if mistake:
        show(f"{model.env}: {mistake}")
        return 2
    ledger, cap = Ledger(":memory:"), 0.05
    app = create_app(sessions=Sessions(os.urandom(32)), ledger=ledger, monthly_usd=cap, daily=100, engines=[(model, key)],
                     verify=mock_verify, **({"ask": ask} if ask else {}))
    client = TestClient(app)
    token = client.post("/v1/session", json={"install": str(uuid.uuid4()), "integrity": "local-trial"}).json()["token"]
    show(f"{model.name}에 문장을 그대로 보냅니다. 개인정보는 적지 마세요. 이번 실행의 비용 상한은 ${cap}이고, 빈 줄을 넣으면 끝납니다.")
    while True:
        try:
            question = read("질문> ").strip()
        except (EOFError, KeyboardInterrupt):
            question = ""
        if not question:
            return 0
        reply = client.post("/v1/route", json={"question": question}, headers={"Authorization": f"Bearer {token}"})
        body = reply.json()
        show(f"  {body['intent']}, {body['service']}, {body['period']}" if reply.status_code == 200 else
             f"  답하지 못함: {body['code']} (HTTP {reply.status_code})")
        show(f"  지금까지 최대 약 ${ledger.total() / 1e6:.4f}")


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(prog="python -m backend")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--mock", action="store_true", help="내 컴퓨터에서만 고정된 답으로 시험")
    mode.add_argument("--try", dest="model", choices=("luna", "haiku"), help="본인 키로 실제 모델까지 시험 (유료)")
    parser.add_argument("--host", default="127.0.0.1", help="컨테이너 안에서만 0.0.0.0")
    parser.add_argument("--port", type=int, default=8790)
    options = parser.parse_args(argv)
    logging.basicConfig(level=logging.INFO, format="%(message)s")
    logging.getLogger("httpx").setLevel(logging.WARNING)
    if options.model:
        return try_model(options.model)
    if options.mock:
        if options.host != "127.0.0.1":
            parser.error("--mock은 이 컴퓨터에서만 쓸 수 있습니다.")
        app = create_app(sessions=Sessions(os.urandom(32)), ledger=Ledger(":memory:"), monthly_usd=1,
                         engines=[(vendors.MODELS["luna"], "")], verify=mock_verify, ask=mock_ask)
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
        app = create_app(sessions=Sessions(ready.secret), ledger=Ledger(ready.database), monthly_usd=ready.monthly_usd,
                         engines=ready.engines, verify=PlayIntegrity(ready.package, ready.certificate, access))
    import uvicorn
    # The access log would record the address of every request.
    uvicorn.run(app, host=options.host, port=options.port, access_log=False, server_header=False)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
