"""LEAP 웹사이트를 만든다. 표준 라이브러리만 쓴다.

소개와 지원은 site/의 글로, 처리방침은 docs/privacy-policy.md로 만든다. 운영자 정보는 site.json 한 곳에 적는다.

    python web/build.py            공개용. 빈칸 【 】이나 초안 표시가 남아 있으면 실패한다.
    python web/build.py --draft    검토용. 초안 표시를 붙이고 검색에 나오지 않게 한다.
    python web/build.py --next     금융 비서 AI를 넣은 다음 사이트의 검토용. next/의 글을 쓰며 공개용으로는 만들 수 없다.

앱도 같은 문서를 읽으므로(Policy.kt) 여기서 쓰는 표기도 그 범위만 다룬다.
"""
import argparse
import html
import json
import re
import shutil
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent
POLICY = ROOT.parent / "docs" / "privacy-policy.md"
NEXT_POLICY = ROOT.parent / "docs" / "privacy-policy-1.0.md"
SITE_DIR = ROOT / "site"
NEXT_DIR = ROOT / "next"
OPERATOR = ROOT / "site.json"
OUT = ROOT / "public"
ASSETS = (".css", ".js", ".webp", ".mp4", ".woff2")

# 파일 이름: (메뉴 이름, body의 class, 제목, 검색 결과에 나오는 설명)
PAGES = {
    "index": ("소개", "home", "LEAP: 매달 나가는 돈, 한눈에", "구독료, 고정비, 월급과 저축 일정을 휴대폰 안에서만 정리하는 통합 금융 앱 LEAP을 소개합니다."),
    "support": ("지원", "support", "LEAP 지원", "LEAP의 결제 알림, 백업, 기록 삭제에 관한 답과 문의처입니다."),
    "privacy": ("처리방침", "policy", "LEAP 개인정보 처리방침", "LEAP 앱이 이용자의 정보를 다루는 방법입니다."),
}

# 금융 비서 AI가 스토어 앱에 들어간 뒤에 쓸 제목과 설명.
NEXT = {"index": ("LEAP: 먼저 챙기는 금융 비서 AI", "나갈 돈을 먼저 살피고, 묻는 말에 계산해서 답하고, 기록까지 정리하는 금융 비서 AI LEAP을 소개합니다.")}

LINK = re.compile(r"\[([^\]]+)\]\(([^)]+)\)")
# 문의 이메일과 기관 주소는 눌러서 열 수 있어야 한다.
EMAIL = re.compile(r"(?<![\w.@/])([\w.+-]+@[\w-]+(?:\.[\w-]+)+)")
SITE = re.compile(r"(?<![\w.@/])((?:www|privacy|ecrm)\.[a-z0-9.-]+\.(?:kr|com))")


def inline(raw):
    """굵은 글씨와 링크만 해석하고 나머지는 글자 그대로 보여 준다."""
    links = []

    def keep(markup):
        links.append(markup)
        return f"\0{len(links) - 1}\0"

    def written(match):
        label, target = match.groups()
        # 저장소 안의 상대 경로는 밖에서 열 수 없다.
        if not target.startswith("https://"):
            return label
        return keep(f'<a href="{html.escape(target)}">{html.escape(label)}</a>')

    text = LINK.sub(written, raw)
    text = EMAIL.sub(lambda m: keep(f'<a href="mailto:{html.escape(m[1])}">{html.escape(m[1])}</a>'), text)
    text = SITE.sub(lambda m: keep(f'<a href="https://{m[1]}">{m[1]}</a>'), text)
    text = html.escape(text, quote=False)
    if text.count("**") % 2:
        raise ValueError(f"굵은 글씨 표시가 닫히지 않았습니다: {raw}")
    text = re.sub(r"\*\*(.+?)\*\*", r"<strong>\1</strong>", text)
    return re.sub("\0(\\d+)\0", lambda m: links[int(m[1])], text)


def table(rows):
    head, body = rows[0], rows[2:]
    if any(len(row) != len(head) for row in body):
        raise ValueError(f"칸의 수가 다른 표가 있습니다: {head}")
    out = ['<div class="table" tabindex="0" role="group" aria-label="표">', '<table role="table">', '<thead role="rowgroup"><tr role="row">']
    out += [f'<th role="columnheader" scope="col">{inline(cell)}</th>' for cell in head]
    out.append('</tr></thead><tbody role="rowgroup">')
    for row in body:
        out.append('<tr role="row">')
        # 휴대폰에서는 표를 풀어 쓰므로 칸마다 제목을 함께 둔다.
        out.append(f'<th role="rowheader" scope="row">{inline(row[0])}</th>')
        for name, cell in zip(head[1:], row[1:]):
            # 두 칸짜리 표는 제목과 내용만으로 뜻이 통한다.
            label = f' data-name="{html.escape(name)}"' if len(head) > 2 else ""
            out.append(f'<td role="cell"{label}>{inline(cell)}</td>')
        out.append("</tr>")
    out.append("</tbody></table></div>")
    return "".join(out)


def convert(markdown):
    """(제목, 초안 안내, 머리말, [(번호, 제목, 본문)])"""
    title, notices, lead, sections = None, [], [], []
    rows, items, kind = [], [], None

    def target():
        return sections[-1][2] if sections else lead

    def flush():
        nonlocal kind
        if rows:
            target().append(table(rows))
            rows.clear()
        if items:
            target().append(f"<{kind}>" + "".join(f"<li>{inline(item)}</li>" for item in items) + f"</{kind}>")
            items.clear()
        kind = None

    for line in map(str.strip, markdown.splitlines()):
        numbered = re.match(r"[0-9]+\. (.+)", line)
        now = "table" if line.startswith("|") else "ul" if line.startswith("- ") else "ol" if numbered else None
        if now != kind:
            flush()
            kind = now
        if not line:
            continue
        if now == "table":
            rows.append([cell.strip() for cell in line.removeprefix("|").removesuffix("|").split("|")])
        elif now:
            items.append(numbered[1] if numbered else line[2:])
        elif line.startswith("# "):
            title = line[2:]
        elif line.startswith("## "):
            number, name = re.fullmatch(r"## ([0-9]+)\. (.+)", line).groups()
            sections.append((number, name, []))
        elif line.startswith("> "):
            notices.append(inline(line[2:]))
        elif line.startswith(("#", ">", "```", "* ")):
            raise ValueError(f"이 페이지가 읽지 못하는 표기입니다: {line}")
        else:
            target().append(f"<p>{inline(line)}</p>")
    flush()
    if not title or not sections:
        raise ValueError("제목이나 항목을 찾지 못했습니다.")
    return title, notices, lead, sections


def fill(template, values):
    for key, value in values.items():
        template = template.replace(f"@@{key}@@", value)
    left = re.search(r"@@[A-Z]+@@", template)
    if left:
        raise ValueError(f"채우지 않은 자리가 있습니다: {left[0]}")
    return template


def policy(markdown):
    """처리방침 문서의 본문."""
    title, notices, lead, sections = convert(markdown)
    return {
        "HEADING": html.escape(title.split(" (")[0].removeprefix("LEAP ")),
        "NOTICE": "".join(f'<p class="notice">{notice}</p>' for notice in notices),
        "LEAD": "".join(lead),
        "LINKS": "".join(f'<li><a href="#s{number}">{html.escape(heading)}</a></li>' for number, heading, _ in sections),
        "BODY": "".join(
            f'<section id="s{number}" aria-labelledby="h{number}"><h2 id="h{number}"><span>{number}.</span> {html.escape(heading)}</h2>{"".join(parts)}</section>'
            for number, heading, parts in sections
        ),
    }


def problems(markdown, operator):
    """공개하면 안 되는 까닭."""
    found = []
    if "【" in markdown or re.search(r"(?m)^> ", markdown):
        found.append("처리방침에 빈칸 【 】이나 초안 표시가 남아 있습니다.")
    blank = [key for key, value in operator.items() if "【" in value or not value.strip()]
    if blank:
        found.append(f"site.json에 채우지 않은 값이 있습니다: {', '.join(blank)}")
    elif operator["company"] not in markdown:
        found.append("처리방침의 운영자가 site.json의 상호와 다릅니다.")
    return found


def render(markdown, operator, draft=False, next=False):
    """{파일 이름: HTML}"""
    draft = draft or next
    found = problems(markdown, operator)
    if found and not draft:
        raise SystemExit("\n".join(found) + "\n공개용 페이지를 만들지 않았습니다. 검토하려면 --draft를 붙이세요.")
    written = {key.upper(): html.escape(value) for key, value in operator.items()}
    if "@" in operator["email"]:
        written["EMAIL"] = f'<a href="mailto:{written["EMAIL"]}">{written["EMAIL"]}</a>'
    base = (SITE_DIR / "base.html").read_text(encoding="utf-8")
    pages = {}
    for name, (_, look, title, description) in PAGES.items():
        file = f"{'home' if name == 'index' else name}.html"
        folder = NEXT_DIR if next and (NEXT_DIR / file).exists() else SITE_DIR
        source = (folder / file).read_text(encoding="utf-8")
        if next:
            title, description = NEXT.get(name, (title, description))
        address = f"https://{operator['domain']}/{'' if name == 'index' else name + '.html'}"
        meta = '<meta name="robots" content="noindex">' if draft else "\n".join((
            f'<link rel="canonical" href="{html.escape(address)}">',
            f'<meta property="og:title" content="{html.escape(title)}">',
            f'<meta property="og:description" content="{html.escape(description)}">',
            f'<meta property="og:image" content="https://{html.escape(operator["domain"])}/feature.png">',
            '<meta property="og:type" content="website">',
        ))
        if next:
            meta += '\n<link rel="stylesheet" href="next.css">\n<script src="next.js" defer></script>'
        pages[f"{name}.html"] = fill(base, {
            "MAIN": fill(source, {**written, **(policy(markdown) if name == "privacy" else {})}),
            **written,
            "TITLE": html.escape(title),
            "DESCRIPTION": html.escape(description),
            "META": meta,
            "PAGE": look,
            "NAV": "".join(
                f'<a href="{to}.html"{" aria-current=" + chr(34) + "page" + chr(34) if to == name else ""}>{label}</a>' for to, (label, *_) in PAGES.items()
            ),
            "DRAFT": f'<p class="notice">검토용 초안입니다. {"금융 비서 AI가 스토어 앱에 들어간 뒤에 공개합니다." if next else "【 】는 공개하기 전에 채웁니다."}</p>' if draft else "",
        })
    return pages


def main():
    parser = argparse.ArgumentParser(description="LEAP 웹사이트 만들기")
    parser.add_argument("--draft", action="store_true", help="빈칸이 있어도 검토용으로 만든다")
    parser.add_argument("--next", action="store_true", help="금융 비서 AI를 넣은 다음 사이트를 검토용으로 만든다")
    args = parser.parse_args()
    draft = args.draft or args.next
    pages = render((NEXT_POLICY if args.next else POLICY).read_text(encoding="utf-8"), json.loads(OPERATOR.read_text(encoding="utf-8")), draft, args.next)
    if OUT.exists():
        shutil.rmtree(OUT)
    OUT.mkdir()
    for name, page in pages.items():
        (OUT / name).write_text(page, encoding="utf-8", newline="\n")
    for folder in (SITE_DIR, NEXT_DIR) if args.next else (SITE_DIR,):
        for file in folder.iterdir():
            if file.suffix in ASSETS:
                shutil.copy(file, OUT)
    shutil.copy(ROOT.parent / "docs" / "store" / "feature.png", OUT)
    shutil.copy(ROOT.parent / "androidApp" / "src" / "main" / "assets" / "Pretendard-LICENSE.txt", OUT)
    print(f"{'검토용' if draft else '공개용'} 사이트: {OUT}")


if __name__ == "__main__":
    sys.exit(main())
