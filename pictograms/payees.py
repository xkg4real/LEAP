"""classify_text.py의 결과(codes.txt)를 결제처 목록과 다시 합쳐 표와 그래프를 만든다.

사용법: python payees.py <목록.csv> <결과 폴더> <저장할 폴더>
결제처별 표에는 조사한 주소가 그대로 들어가므로 저장소에 올리지 않는다.
"""
import collections, csv, gzip, json, pathlib, sys

HERE = pathlib.Path(__file__).parent
# 직접 적은 주소. 저장소에는 올리지 않으므로 없으면 건너뛴다.
OWN = HERE / "web_hosts.json"
HOSTS = json.loads(OWN.read_text(encoding="utf-8")) if OWN.exists() else {}
NAMES = {k: v["name"] for k, v in json.loads((HERE / "categories.json").read_text(encoding="utf-8")).items()}
HOW = {"k": "잘 알려진 서비스", "d": "주소의 업종 낱말", "w": "주소의 약한 낱말", "t": "이용약관 본문", "n": "알 수 없음"}
FONT = HERE.parent / "androidApp/src/main/res/font/pretendard.ttf"


def main(listing, result, target):
    result, target = pathlib.Path(result), pathlib.Path(target)
    target.mkdir(parents=True, exist_ok=True)
    packed = result / "codes.txt.gz"
    text = gzip.open(packed, "rt").read() if packed.exists() else (result / "codes.txt").read_text()
    codes, how = text.split("\n")[:2]
    letter = {v: k for k, v in json.loads((result / "summary.json").read_text(encoding="utf-8"))["codes"].items()}
    with open(listing, encoding="utf-8-sig", newline="") as f:
        hosts = [row[0] for row in list(csv.reader(f))[1:]]
    if not len(hosts) == len(codes) == len(how):
        raise SystemExit(f"줄 수가 다르다: 목록 {len(hosts)}, 카테고리 {len(codes)}, 근거 {len(how)}")
    # 주소 목록은 본문 분류를 돌린 뒤에 늘렸으므로 여기서 덮어쓴다.
    rows = [(h, HOSTS[h], "k") if h in HOSTS else (h, letter[c], w) for h, c, w in zip(hosts, codes, how)]
    with open(target / "결제처_카테고리.csv", "w", encoding="utf-8-sig", newline="") as f:
        out = csv.writer(f)
        out.writerow(["결제처(주소)", "카테고리", "픽토그램", "근거"])
        out.writerows((h, NAMES[cat], cat, HOW[w]) for h, cat, w in rows)
    count = collections.Counter(cat for _, cat, _ in rows)
    (target / "summary.json").write_text(json.dumps({"rows": len(rows), "categories": dict(count.most_common()), "how": {HOW[w]: n for w, n in collections.Counter(w for *_, w in rows).most_common()}}, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    chart(count, target / "counts.html")
    print(f"{len(hosts):,}개를 저장했다. 기타 {count['other']:,}개({count['other'] / len(hosts):.1%})")


def chart(count, path):
    total, other = sum(count.values()), count["other"]
    ranked = [(k, n) for k, n in count.most_common() if k != "other"]
    top, half = ranked[0][1], (len(ranked) + 1) // 2

    def rows(part):
        return "".join(f'<div class="r"><img src="{(HERE / "svg" / (k + ".svg")).as_uri()}"><span class="n">{NAMES[k]}</span>'
                       f'<span class="b"><i style="width:{max(n / top * 76, .4):.2f}%"></i><em>{n:,}</em></span></div>' for k, n in part)

    done = (total - other) / total * 100
    path.write_text(f"""<!doctype html><meta charset="utf-8"><style>@font-face{{font-family:P;src:url('{FONT.as_uri()}');font-weight:45 920}}
*{{box-sizing:border-box;margin:0}}body{{font-family:P;width:1200px;padding:40px 44px 34px;color:#191F28;background:#fff;letter-spacing:-.02em}}
h1{{font-size:26px;line-height:36px}}p{{font-size:15px;line-height:23px;color:#5F6978;margin-top:6px}}
.all{{display:flex;gap:2px;height:16px;margin:26px 0 8px}}.all i{{border-radius:4px}}.key{{display:flex;justify-content:space-between;font-size:15px;font-weight:600;margin-bottom:30px}}
main{{display:grid;grid-template-columns:1fr 1fr;gap:0 48px}}.r{{display:flex;align-items:center;height:36px;gap:10px}}.r img{{width:26px;height:26px;border-radius:36%}}
.n{{width:124px;font-size:14px;font-weight:600;white-space:nowrap}}.b{{flex:1;display:flex;align-items:center;gap:8px}}.b i{{height:14px;background:#257DE0;border-radius:0 4px 4px 0;flex:none}}
em{{font-style:normal;font-size:14px;color:#5F6978;font-feature-settings:'tnum'}}</style>
<h1>결제처 {total:,}개 가운데 {total - other:,}개에 카테고리를 붙였다</h1>
<p>주소의 업종 낱말로 먼저 나누고, 남은 곳은 이용약관 본문으로 나눴다. 카테고리별 개수이고 모든 막대의 눈금은 같다.</p>
<div class="all"><i style="width:{done:.2f}%;background:#257DE0"></i><i style="flex:1;background:#C9D0D9"></i></div>
<div class="key"><span>카테고리를 붙인 곳 {total - other:,}개({done:.1f}%)</span><span>기타 {other:,}개({100 - done:.1f}%)</span></div>
<main><div>{rows(ranked[:half])}</div><div>{rows(ranked[half:])}</div></main>""", encoding="utf-8")


if __name__ == "__main__":
    main(*sys.argv[1:])
