import argparse
from getpass import GetPassWarning, getpass
import os
import secrets
import sys
import warnings

if sys.version_info < (3, 11):
    raise SystemExit("LEAP 서버에는 Python 3.11 이상이 필요합니다.")

import uvicorn

from .gateway import create_app
from .mistral import Mistral
from .providers import options


def main() -> None:
    parser = argparse.ArgumentParser(allow_abbrev=False, description="LEAP 합성 데이터 전용 로컬 서버")
    profile = options(parser).profile
    provider = None
    if profile is not None:
        key = os.environ.get("MISTRAL_API_KEY")
        if not key and sys.stdin.isatty():
            try:
                with warnings.catch_warnings():
                    warnings.simplefilter("error", GetPassWarning)
                    key = getpass("Mistral API 키 (화면에 표시되지 않음) > ")
            except (EOFError, GetPassWarning):
                parser.error("안전하게 키를 읽을 수 없습니다.")
        try:
            provider = Mistral(profile, key or "")
        except ValueError:
            parser.error("--live 실행에는 MISTRAL_API_KEY가 필요합니다.")

    code = f"{secrets.randbelow(100_000_000):08d}"
    print(f"LEAP {profile.label if profile else '모의 응답'} · 연결 코드 {code}", flush=True)
    try:
        uvicorn.run(
            create_app(code, provider=provider), host="127.0.0.1", port=8787, proxy_headers=False,
            access_log=False, server_header=False, log_level="critical",
        )
    except SystemExit as error:
        if error.code:
            parser.error("서버를 시작하지 못했습니다. PC의 8787 포트를 확인해 주세요.")
        raise


if __name__ == "__main__":
    main()
