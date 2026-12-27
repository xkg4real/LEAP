"""목록에 놓인 모습을 실제 크기로 보여 주는 HTML을 만든다. 이름, 날짜, 금액은 모두 지어냈다.

사용법: python preview.py <저장할 폴더>    themes.html, badge.html, all.html이 생긴다.
"""
import json, pathlib, sys

HERE = pathlib.Path(__file__).parent
FONT = HERE.parent / "androidApp/src/main/res/font/pretendard.ttf"
NAMES = json.loads((HERE / "categories.json").read_text(encoding="utf-8"))
LOGOS = json.loads((HERE / "logos.json").read_text(encoding="utf-8"))
# Design.kt의 색: 글자, 보조 글자, 카드, 선, 바탕, 강조
THEMES = {
    "화이트 글래스": ("#12243B", "#465872", "rgba(255,255,255,.72)", "#D4E1EE", "linear-gradient(165deg,#F6FAFF,#DDEBFB 42%,#F1F6FC 75%,#E3EEF8)", "#1055BF"),
    "라이트": ("#191F28", "#5F6978", "#FFFFFF", "#E7EAF0", "#FFFFFF", "#1761D3"),
    "그레이": ("#151E2A", "#323E4D", "#C3CAD3", "#A0ABBA", "#A1ABB7", "#103A85"),
    "다크": ("#F4F5F7", "#A7ACB8", "#1C1D21", "#33363C", "#101114", "#75AEFF"),
}
ROWS = [
    ("ai", "ChatGPT", "정기 결제", "29,000원"), ("figma", "Figma", "정기 결제", "22,000원"), ("dining", "달빛정육식당", "음식점", "42,000원"), ("cafe", "하늘정원카페", "카페·간식", "6,300원"),
    ("convenience", "별빛편의점", "편의점", "4,800원"), ("transit", "새벽택시", "대중교통·택시", "13,400원"), ("health", "푸른솔약국", "병원·약국", "8,500원"),
    ("grocery", "더착한과일", "장보기", "21,900원"), ("utility", "관리비", "공과금·관리비", "184,000원"), ("fashion", "바른신발가게", "옷·잡화", "79,000원"),
    ("other", "모루", "기타", "15,000원"),
]
CSS = """@font-face{font-family:P;src:url('%s');font-weight:45 920}
*{box-sizing:border-box;margin:0}body{font-family:P;display:flex;background:#fff;letter-spacing:-.023em;font-feature-settings:'tnum'}
section{width:360px;padding:22px 16px 26px}h2{font-size:14px;font-weight:600;margin:0 4px 12px}
.card{border-radius:24px;padding:10px 20px}.row{display:flex;align-items:center;min-height:68px;gap:12px}
.mark{position:relative;width:42px;height:42px;flex:none}.mark img{width:100%%;height:100%%;border-radius:36%%;display:block}
.name{flex:1;min-width:0;padding:9px 0}.name b{display:block;font-size:17px;line-height:24px;font-weight:600}
.name span{font-size:14px;line-height:20px;font-weight:500}.won{font-size:16px;font-weight:600;white-space:nowrap}
.big .name b{font-size:27px;line-height:36px}.big .name span{font-size:21px;line-height:29px}.big .won{font-size:22px;display:block;margin-top:2px}
.badge{position:absolute;right:-6px;bottom:-5px;min-width:22px;height:18px;border-radius:9px;padding:0 5px;font-size:11px;line-height:18px;font-weight:800;text-align:center;letter-spacing:0;}""" % FONT.as_uri()


def mark(key, badge=None, dark=False):
    # 카드와 같은 색 테두리로 타일에서 떼어 놓고, 카드에 묻히지 않게 바탕은 반대로 쓴다.
    look = "background:#fff;color:#12243B;box-shadow:0 0 0 2px #1C1D21" if dark else "background:#12243B;color:#fff;box-shadow:0 0 0 2px #fff"
    note = f'<i class="badge" style="font-style:normal;{look}">{badge}</i>' if badge else ""
    if key in LOGOS:  # 허락받은 로고는 원본 파일을 여백까지 그대로 두고, 규정이 허용한 바탕색 타일에 놓는다.
        logo = LOGOS[key]
        return f'<div class="mark"><img style="object-fit:contain;background:{logo["tile"]};box-shadow:inset 0 0 0 1px #0001,0 0 0 1px #0001" src="{(HERE / logo["file"]).as_uri()}"></div>'
    return f'<div class="mark"><img src="{(HERE / "svg" / (key + ".svg")).as_uri()}">{note}</div>'


def section(title, theme, rows, big=False, badges=None):
    ink, muted, paper, line, base, _ = THEMES[theme]
    html = f'<section class="{"big" if big else ""}" style="background:{base};color:{ink}"><h2>{title}</h2><div class="card" style="background:{paper};border:1px solid {line}">'
    for key, name, note, won in rows:
        price = f'<span class="won" style="color:{ink}">{won}</span>'
        html += (f'<div class="row">{mark(key, (badges or {}).get(name), theme == "다크")}<div class="name"><b>{name}</b><span style="color:{muted}">{note}</span>{price if big else ""}</div>'
                 f'{"" if big else price}</div>')
    return html + "</div></section>"


def page(body, extra=""):
    return f'<!doctype html><meta charset="utf-8"><style>{CSS}{extra}</style>{body}'


def main(folder):
    out = pathlib.Path(folder)
    out.mkdir(parents=True, exist_ok=True)
    (out / "themes.html").write_text(page("".join(section(t, t, ROWS) for t in THEMES) + section("라이트, 큰 글자", "라이트", ROWS[:6], big=True)), encoding="utf-8")
    robots = [("ai", n, "정기 결제", w) for n, w in (("ChatGPT", "29,000원"), ("Claude", "28,000원"), ("Gemini", "29,000원"), ("Perplexity", "27,000원"))]
    letters = {"ChatGPT": "Ch", "Claude": "Cl", "Gemini": "Ge", "Perplexity": "Pe"}
    (out / "badge.html").write_text(page("".join(section(f"{'가' if b is None else '나'}. {'로봇만' if b is None else '로봇 + 글자'}", t, robots, badges=b) for t in ("라이트", "다크") for b in (None, letters))), encoding="utf-8")
    tiles = "".join(f'<figure>{mark(k)}<figcaption>{v["name"]}</figcaption></figure>' for k, v in NAMES.items())
    (out / "all.html").write_text(page(f"<main>{tiles}</main>", "main{display:grid;grid-template-columns:repeat(7,1fr);gap:26px 14px;padding:34px;width:1000px;color:#191F28}"
                                       "figure{text-align:center}figure .mark{width:92px;height:92px;margin:0 auto 9px}figcaption{font-size:14px;font-weight:600}"), encoding="utf-8")


if __name__ == "__main__":
    main(sys.argv[1])
