"""docs/privacy-policy.md로 공개용 웹페이지 하나를 만든다. 표준 라이브러리만 쓴다.

    python web/build.py            공개용. 빈칸 【 】이나 초안 표시가 남아 있으면 실패한다.
    python web/build.py --draft    검토용. 초안 표시를 붙이고 검색에 나오지 않게 한다.

앱도 같은 문서를 읽으므로(Policy.kt) 여기서 쓰는 표기도 그 범위만 다룬다.
"""
import argparse
import html
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent
POLICY = ROOT.parent / "docs" / "privacy-policy.md"
OUT = ROOT / "public" / "index.html"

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


def render(markdown, draft=False):
    blank = "【" in markdown
    title, notices, lead, sections = convert(markdown)
    if (blank or notices) and not draft:
        raise SystemExit("빈칸 【 】이나 초안 표시가 남아 있어 공개용 페이지를 만들지 않았습니다. 검토하려면 --draft를 붙이세요.")
    name = title.split(" (")[0]
    links = "".join(f'<li><a href="#s{number}">{html.escape(heading)}</a></li>' for number, heading, _ in sections)
    body = "".join(
        f'<section id="s{number}" aria-labelledby="h{number}"><h2 id="h{number}"><span>{number}.</span> {html.escape(heading)}</h2>{"".join(parts)}</section>'
        for number, heading, parts in sections
    )
    page = (ROOT / "page.html").read_text(encoding="utf-8")
    for key, value in {
        "ROBOTS": '<meta name="robots" content="noindex">' if draft else "",
        "NAME": html.escape(name),
        "HEADING": html.escape(name.removeprefix("LEAP ")),
        "NOTICE": "".join(f'<p class="notice">{notice}</p>' for notice in notices),
        "LEAD": "".join(lead),
        "LINKS": links,
        "BODY": body,
    }.items():
        assert page.count(f"@@{key}@@") >= 1, key
        page = page.replace(f"@@{key}@@", value)
    return page


def main():
    parser = argparse.ArgumentParser(description="개인정보 처리방침 웹페이지 만들기")
    parser.add_argument("--draft", action="store_true", help="빈칸이 있어도 검토용으로 만든다")
    draft = parser.parse_args().draft
    page = render(POLICY.read_text(encoding="utf-8"), draft)
    OUT.parent.mkdir(exist_ok=True)
    OUT.write_text(page, encoding="utf-8", newline="\n")
    print(f"{'검토용' if draft else '공개용'} 페이지: {OUT}")


if __name__ == "__main__":
    sys.exit(main())
