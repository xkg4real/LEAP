"""Start the routing server, or explain which release condition is missing.

  python -m backend --mock     Local trial with a fixed answer. No key, no vendor, loopback only.
  python -m backend            Refuses to start until every condition below is met.
"""
import argparse
import logging
import os
import sys
from dataclasses import dataclass

from ml import vendors

from .app import create_app
from .limits import Ledger
from .sessions import Refused, Sessions


@dataclass(frozen=True)
class Settings:
    secret: bytes
    database: str
    monthly_usd: float
    engines: list[tuple[vendors.Model, str]]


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
    return (None if missing else Settings(secret, database, monthly, engines)), missing


def mock_ask(model, key, system, question, schema):
    """One fixed route, so the phone can be tried without a model. It says nothing about accuracy."""
    text = '{"intent": "SUBSCRIPTIONS", "service": "netflix", "period": "last_month"}'
    return vendors.Answer(text, 1000, 30), 0.1


def mock_verify(integrity: str, install: str):
    if integrity != "local-trial":
        raise Refused("trial")


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(prog="python -m backend")
    parser.add_argument("--mock", action="store_true", help="내 컴퓨터에서만 고정된 답으로 시험")
    parser.add_argument("--port", type=int, default=8790)
    options = parser.parse_args(argv)
    if options.mock:
        app = create_app(sessions=Sessions(os.urandom(32)), ledger=Ledger(":memory:"), monthly_usd=1,
                         engines=[(vendors.MODELS["luna"], "")], verify=mock_verify, ask=mock_ask)
    else:
        _, missing = settings(os.environ)
        # There is no flag to skip this. An open endpoint would let anyone spend the monthly budget.
        missing.append("Play Integrity: Play Console 프로젝트를 만든 뒤 토큰 확인을 연결해야 함 (미구현)")
        print("아직 시작할 수 없습니다. 남은 조건:", *[f"- {item}" for item in missing], sep="\n", file=sys.stderr)
        return 2
    import uvicorn
    logging.basicConfig(level=logging.INFO, format="%(message)s")
    # The access log would record the address of every request.
    uvicorn.run(app, host="127.0.0.1", port=options.port, access_log=False, server_header=False)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
