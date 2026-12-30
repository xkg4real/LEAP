"""서버 이미지에 잠근 꾸러미에 알려진 취약점이 있는지 PyPI에 묻는다. Dependabot은 requirements.lock을 읽지 못한다.

고친 판이 나온 취약점이 있으면 실패한다. 아직 없거나 PyPI가 답하지 않으면 알리기만 한다. 답이 없는 일이 이어지면 나머지는 묻지 않는다. 이름과 버전만 보낸다."""
import http.client
import json
import re
import sys
import urllib.request
from pathlib import Path

BACKEND = Path(__file__).parent.parent / "backend"
LOCK, DIRECT = BACKEND / "requirements.lock", BACKEND / "requirements.txt"
SILENT = 3  # 하나에 20초까지 기다린다.


def known(name: str, version: str) -> list[dict]:
    with urllib.request.urlopen(f"https://pypi.org/pypi/{name}/{version}/json", timeout=20) as reply:
        return [one for one in json.load(reply)["vulnerabilities"] if not one.get("withdrawn")]


def packages_of(text: str) -> list[tuple[str, str]]:
    return re.findall(r"^([A-Za-z0-9_.-]+)==([^\s;\\]+)", text, re.M)


def audit(text: str, ask=known, direct: str = "") -> tuple[list[str], int]:
    """알릴 줄과 종료 코드. lock.sh는 [direct]에 적힌 버전을 올리지 않는다."""
    lines, code, silent = [], 0, 0
    packages, written = packages_of(text), {name for name, _ in packages_of(direct)}
    if not packages:
        return ["::error::requirements.lock에 꾸러미가 없습니다."], 1
    for n, (name, version) in enumerate(packages):
        if silent == SILENT:
            return lines + [f"::warning::PyPI가 이어서 답하지 않아 {len(packages) - n}개는 묻지 않았습니다."], code
        try:
            found = ask(name, version)
        except (OSError, http.client.HTTPException, ValueError, KeyError) as error:
            lines.append(f"::warning::{name} {version}: PyPI에 묻지 못함 ({type(error).__name__})")
            silent += 1
            continue
        silent = 0
        for one in found:
            fixed = ", ".join(one.get("fixed_in") or [])
            code = 1 if fixed else code
            way = "backend/requirements.txt의 버전을 먼저 고친 뒤 sh deploy/lock.sh로 올리세요." if name in written else "sh deploy/lock.sh로 올리세요."
            lines.append(f"::{'error' if fixed else 'warning'}::{name} {version}: {one['id']} " + (f"고친 판 {fixed}. {way}" if fixed else "아직 고친 판이 없음"))
    return lines + [f"{len(packages)}개를 확인했습니다."], code


if __name__ == "__main__":
    lines, code = audit(LOCK.read_text(), direct=DIRECT.read_text())
    print(*lines, sep="\n")
    sys.exit(code)
