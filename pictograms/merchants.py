"""카드 알림의 가맹점명을 카테고리로 나눈다. 규칙은 merchant_rules.json에 있다.

사용법: python merchants.py "이름" ...          카테고리를 보여 준다
        python merchants.py --test <표.tsv>    이름과 정답이 적힌 표로 정확도를 잰다
"""
import collections, json, pathlib, re, sys

HERE = pathlib.Path(__file__).parent
RULES = json.loads((HERE / "merchant_rules.json").read_text(encoding="utf-8"))
SQUASH = re.compile(r"[\s·_]+")
COMPANY = re.compile(r"\(주\)|㈜|주식회사|\(유\)|유한(?:책임)?회사")
BRANCH = re.compile(r"(?:\s*[\(\[][^)\]]{1,20}[\)\]]|\s+[가-힣A-Za-z0-9]{1,12}(?:점|지점|본점|DMC점)|(?<=[가-힣A-Z])\s*\d+호점|\s*(?:본점|직영점))$")


def flat(text):
    return SQUASH.sub("", text.upper())


def _pairs(kind):
    pairs = [(flat(word), cat) for cat, words in RULES[kind].items() for word in words]
    twice = [word for word, n in collections.Counter(word for word, _ in pairs).items() if n > 1]
    if twice:
        raise ValueError(f"{kind}에 두 번 적힌 말: {twice}")
    return sorted(pairs, key=lambda p: -len(p[0]))


EXACT = dict(_pairs("exact"))
ENDS, BRANDS, WORDS = _pairs("ends"), _pairs("brands"), _pairs("words")


def _brand(name):
    """이름이 상표로 시작하면 (카테고리, 상표 뒤가 띄어졌는지)를 준다."""
    upper = name.upper()
    for word, cat in BRANDS:
        found = re.match(r"[\s·_]*".join(map(re.escape, word)), upper)
        if not found:
            continue
        rest = upper[found.end():]
        apart = not rest or not rest[0].isalnum()
        # "CU"가 CURTAIN에, "자라"가 "자라나는"에 걸리지 않게 영문 상표와 두 글자 이하 상표는 뒤가 끊겨야 한다.
        joined = word[-1].isascii() and word[-1].isalpha() and rest[:1].isascii() or len(word) < 3 and word[-1] > "~"
        if apart or not joined:
            return cat, apart
    return None, False


def _end(name):
    """끝말로 업종을 찾는다. "웨이브서프샵 양양"처럼 뒤에 지명이 붙으면 뒤 낱말부터 하나씩 떼고 다시 본다."""
    parts = name.split()
    for size in range(len(parts), 0, -1):
        whole = flat("".join(parts[:size]))
        for word, cat in ENDS:
            if whole.endswith(word) and (len(word) > 1 or len(whole) > 2):
                return cat
    return None


def classify(name):
    name = COMPANY.sub(" ", name).strip()
    if flat(name) in EXACT:
        return EXACT[flat(name)]
    stem = name
    while (short := BRANCH.sub("", stem).strip()) and short != stem:
        stem = short
    whole = flat(stem)
    if whole in EXACT:
        return EXACT[whole]
    brand, apart = _brand(stem)
    end = _end(stem)
    # 상표에 다른 업종이 붙은 이름은 끝말이 맞다. "현대해상횟집"은 횟집이고 "농협은행"은 은행이다.
    if brand and (apart or not end):
        return brand
    return end or next((cat for word, cat in WORDS if word in whole), "other")


def main(args):
    if args[:1] != ["--test"]:
        for name in args:
            print(f"{name}\t{classify(name)}")
        return 0
    rows = [line.split("\t") for line in pathlib.Path(args[1]).read_text(encoding="utf-8").splitlines() if line and not line.startswith("# ")]
    wrong = [(n, want, classify(n)) for n, want in rows if classify(n) != want]
    missed = sum(got == "other" for _, _, got in wrong)
    known = sum(want != "other" for _, want in rows)
    print(f"{len(rows)}개 중 {len(rows) - len(wrong)}개 맞음({1 - len(wrong) / len(rows):.1%}). 다른 업종으로 잘못 고름 {len(wrong) - missed}, 업종이 있는데 기타로 둠 {missed}/{known}")
    for n, want, got in wrong:
        print(f"  {n}\t정답 {want}\t결과 {got}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
