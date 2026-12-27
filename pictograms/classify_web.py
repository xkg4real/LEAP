"""결제처 주소를 카테고리로 나눈다.

사용법: python classify_web.py <목록.csv> <결과.csv>
목록은 docs/logo-survey.md의 조사표다. 첫 열이 주소이고, 원본은 저장소에 넣지 않는다.
주소에 드러난 낱말만 본다. 낱말이 없거나 뜻이 엇갈리면 '기타'로 남기고 추측하지 않는다.
"""
import collections, csv, json, pathlib, re, sys

import wordninja

HERE = pathlib.Path(__file__).parent
WORDS = json.loads((HERE / "web_keywords.json").read_text(encoding="utf-8"))
RULES = json.loads((HERE / "web_rules.json").read_text(encoding="utf-8"))
WEAK = set(RULES["weak"])
SKIP = set(RULES["skip"])
KNOWN = RULES["known"]
# 주소에 업종 낱말이 없는 국내 결제처. 이름이 같은 해외 사이트와 섞이지 않게 주소 전체로 찾는다. 저장소에는 올리지 않으므로 없으면 건너뛴다.
OWN = HERE / "web_hosts.json"
HOSTS = json.loads(OWN.read_text(encoding="utf-8")) if OWN.exists() else {}
STEMS = {stem: cat for cat, stems in RULES["stems"].items() for stem in stems}
STEM = re.compile("|".join(sorted(map(re.escape, STEMS), key=len, reverse=True)))
PAIRS = {tuple(pair.split()): cat for cat, pairs in RULES["pairs"].items() for pair in pairs}
LOOK = collections.defaultdict(list)
for cat, sets in WORDS.items():
    for word in sets["domain"]:
        LOOK[word].append(cat)
SUFFIX = re.compile(r"\.(?:(?:co|com|org|net|gov|edu|ac|gob|or|go|ne)\.[a-z]{2}|[a-z0-9-]+)$")
TLD = RULES["tld"]


def tokens(host):
    name = SUFFIX.sub("", host.removeprefix("www."))
    words = []
    for part in re.split(r"[^a-z0-9]+", name):
        if part in LOOK or part in SKIP:
            words.append(part)
        else:
            words += [w.lower() for w in wordninja.split(part)]
    return name, words


def classify(host):
    """(카테고리, 확신). 확신은 known, strong, weak, none 가운데 하나다."""
    host = host.lower()
    if host.removeprefix("www.") in HOSTS:
        return HOSTS[host.removeprefix("www.")], "known"
    name, words = tokens(host)
    if name in KNOWN:
        return KNOWN[name], "known"
    score = collections.Counter()
    strong = set()
    used = set()
    for i in range(len(words) - 1):
        cat = PAIRS.get((words[i], words[i + 1]))
        if cat:
            score[cat] += 5
            strong.add(cat)
            used |= {i, i + 1}
    for i, word in enumerate(words):
        if i in used or word in SKIP:
            continue
        for cat in LOOK.get(word, ()):
            if word in WEAK:
                score[cat] += 1
            else:
                # 영어 복합어는 뒤 낱말이 뜻을 정한다. coffeemachines는 기계다.
                score[cat] += 3 + 0.5 * i / max(1, len(words) - 1)
                strong.add(cat)
    if not strong:
        found = STEM.search(name.replace("-", ""))
        if found:
            score[STEMS[found.group()]] += 3
            strong.add(STEMS[found.group()])
    tail = TLD.get(host.rsplit(".", 1)[-1])
    if tail:
        score[tail] += 2
        strong.add(tail)
    if not score:
        return "other", "none"
    (cat, top), *rest = score.most_common(2)
    if rest and rest[0][1] == top:
        return "other", "none"
    return cat, "strong" if cat in strong else "weak"


def main(source, target):
    count, sure, by_lang = collections.Counter(), collections.Counter(), collections.defaultdict(collections.Counter)
    with open(source, encoding="utf-8-sig", newline="") as src, open(target, "w", encoding="utf-8-sig", newline="") as out:
        rows, table = csv.reader(src), csv.writer(out)
        next(rows)
        table.writerow(["결제처(주소)", "카테고리", "확신", "로고", "문서 언어"])
        for row in rows:
            cat, sureness = classify(row[0])
            count[cat] += 1
            sure[sureness] += 1
            by_lang[row[3]][cat != "other"] += 1
            table.writerow([row[0], cat, sureness, row[1], row[3]])
    total = sum(count.values())
    for cat, n in count.most_common():
        print(f"{cat:12}{n:8,}{n / total:7.1%}")
    print(dict(sure), {k: f"{v[True] / sum(v.values()):.0%} of {sum(v.values())}" for k, v in by_lang.items()})


if __name__ == "__main__":
    main(*sys.argv[1:])
