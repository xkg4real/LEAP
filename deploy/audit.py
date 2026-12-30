"""서버 이미지에 잠근 꾸러미에 알려진 취약점이 있는지 PyPI에 묻는다. Dependabot은 requirements.lock을 읽지 못한다.

고친 판이 나온 취약점이 있으면 실패한다. 아직 없거나 PyPI가 답하지 않으면 알리기만 한다. 이름과 버전만 보낸다."""
import json
import re
import sys
import urllib.request
from pathlib import Path

LOCK = Path(__file__).parent.parent / "backend" / "requirements.lock"


def known(name: str, version: str) -> list[dict]:
    with urllib.request.urlopen(f"https://pypi.org/pypi/{name}/{version}/json", timeout=20) as reply:
        return [one for one in json.load(reply)["vulnerabilities"] if not one.get("withdrawn")]


def audit(text: str, ask=known) -> tuple[list[str], int]:
    """알릴 줄과 종료 코드."""
    lines, code = [], 0
    packages = re.findall(r"^([A-Za-z0-9_.-]+)==([^ ;\\]+)", text, re.M)
    if not packages:
        return ["::error::requirements.lock에 꾸러미가 없습니다."], 1
    for name, version in packages:
        try:
            found = ask(name, version)
        except (OSError, ValueError, KeyError) as error:
            lines.append(f"::warning::{name} {version}: PyPI에 묻지 못함 ({type(error).__name__})")
            continue
        for one in found:
            fixed = ", ".join(one.get("fixed_in") or [])
            code = 1 if fixed else code
            lines.append(f"::{'error' if fixed else 'warning'}::{name} {version}: {one['id']} " + (f"고친 판 {fixed}. sh deploy/lock.sh로 올리세요." if fixed else "아직 고친 판이 없음"))
    return lines + [f"{len(packages)}개를 확인했습니다."], code


if __name__ == "__main__":
    lines, code = audit(LOCK.read_text())
    print(*lines, sep="\n")
    sys.exit(code)
