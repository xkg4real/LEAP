"""Start a private USB test session from a source checkout or the standalone server bundle."""
import argparse
import os
from pathlib import Path
import shutil
import subprocess
import sys

if __package__:
    from .providers import options
else:
    from providers import options

ROOT = Path(__file__).resolve().parent.parent
PORT = "tcp:8787"


def main() -> int:
    parser = argparse.ArgumentParser(description="예전 LEAP AI Lab 앱의 USB 시험", allow_abbrev=False)
    args = options(parser)
    if sys.version_info < (3, 11):
        parser.error("Python 3.11 이상이 필요합니다.")
    executable = "adb.exe" if os.name == "nt" else "adb"
    bundled = ROOT / "platform-tools" / executable
    adb = shutil.which(executable) or (str(bundled) if bundled.is_file() else None)
    if not adb:
        parser.error("Android Platform Tools를 설치하고 platform-tools 폴더를 server 폴더 옆에 놓아 주세요.")
    # Keep the provider key out of child tools, even if it was set before launching this script.
    env = os.environ.copy()
    env.pop("MISTRAL_API_KEY", None)
    env["PYTHONUTF8"] = "1"
    python = ROOT / ".venv" / ("Scripts/python.exe" if os.name == "nt" else "bin/python")

    def run(*cmd):
        subprocess.run(cmd, cwd=ROOT, env=env, check=True)

    try:
        run(adb, "-d", "get-state")
        if not python.is_file():
            run(sys.executable, "-m", "venv", str(ROOT / ".venv"))
        run(str(python), "-m", "pip", "install", "--disable-pip-version-check", "-q",
            "-r", "server/requirements.txt")
        run(adb, "-d", "reverse", "--no-rebind", PORT, PORT)
    except (OSError, subprocess.CalledProcessError):
        parser.error("USB 디버깅 승인, 연결된 휴대폰 수, Python 설치 및 8787 포트를 확인하세요.")

    live = ["--live"] if args.live else []
    if args.provider:
        live.extend(["--provider", args.provider])
    if args.live and "MISTRAL_API_KEY" in os.environ:
        env = dict(env, MISTRAL_API_KEY=os.environ["MISTRAL_API_KEY"])
    try:
        print("LEAP AI Lab 0.10.0 → 내 정보 → AI 모델 체험 → 이전 시험 방식 열기 → PC 서버로 질문하기", flush=True)
        return subprocess.run([str(python), "-m", "server", *live], cwd=ROOT, env=env).returncode
    except KeyboardInterrupt:
        return 0
    finally:
        env.pop("MISTRAL_API_KEY", None)
        subprocess.run([adb, "-d", "reverse", "--remove", PORT], cwd=ROOT, env=env)


if __name__ == "__main__":
    raise SystemExit(main())
