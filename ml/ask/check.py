"""앱에 넣은 뜻 모델이 이 폴더의 자료와 스크립트에서 나온 것인지 본다. 표준 라이브러리만 쓴다.
  python3 ml/ask/check.py               자료, 앱에 넣은 가중치, 대조 자료가 made.json 과 같고, 가중치로 다시 계산한 점수가 대조 자료와 같은지
  python3 ml/ask/check.py --built 폴더   run.sh 가 만든 결과가 앱에 넣은 것과 바이트까지 같은지
  python3 ml/ask/check.py --adopt 폴더   run.sh 가 만든 결과를 앱에 넣고 made.json 을 고친다
"""
import base64, hashlib, json, math, re, shutil, struct, sys
from pathlib import Path

ASK = Path(__file__).resolve().parent
SHARED = ASK.parents[1] / "shared/src"
APP = SHARED / "commonMain/kotlin/io/github/xkg4real/leap/assistant"
GOLDEN = SHARED / "jvmTest/data/ask-golden.tsv"
MADE = ASK / "made.json"
DATA = {"intent.bin": "AskIntentData.kt", "names.bin": "AskNamesData.kt"}
sys.path.insert(0, str(ASK / "steps"))
import common, feat, s1_clean  # noqa: E402


def sha(data): return hashlib.sha256(data).hexdigest()


def embedded(name):
    """Kotlin 상수로 적은 가중치를 바이트로 되돌린다."""
    text = (APP / DATA[name]).read_text(encoding="utf-8")
    parts = dict(re.findall(r'const val (P\d+) = "([^"]*)"', text))
    order = re.search(r"listOf\(([^)]*)\)", text).group(1).split(", ")
    if sorted(order) != sorted(parts): raise ValueError(f"{DATA[name]}: 적어 둔 상수와 잇는 순서가 다르다")
    return base64.b64decode("".join(parts[p] for p in order), validate=True)


class Intent:
    def __init__(self, data):
        self.bits, self.codes = data[4], data[5]
        if data[:4] != b"LQI2" or len(data) != 8 + 8 * self.codes + (self.codes << self.bits) // 2: raise ValueError("intent.bin 형식이 다르다")
        self.scale, self.bias = (struct.unpack_from(f"<{self.codes}f", data, 8 + 4 * self.codes * k) for k in (0, 1))
        self.data, self.at = data, 8 + 8 * self.codes

    def weight(self, i):
        byte = self.data[self.at + i // 2]
        return (byte >> 4 if i % 2 else byte & 15) - 7

    def read(self, said):
        found = feat.features(said, self.bits)
        sums = [sum(self.weight(f * self.codes + c) for f in found) for c in range(self.codes)]
        scores = [b + s * v / math.sqrt(max(1, len(found))) for b, s, v in zip(self.bias, self.scale, sums)]
        total = sum(math.exp(s - max(scores)) for s in scores)
        return found, sums, scores, [math.exp(s - max(scores)) / total for s in scores]


class Names:
    def __init__(self, data):
        self.bits = data[4]
        if data[:4] != b"LQN1" or len(data) != 20 + (1 << self.bits): raise ValueError("names.bin 형식이 다르다")
        self.scale, self.bias, self.switch = struct.unpack_from("<3f", data, 8)
        self.weights = struct.unpack_from(f"<{1 << self.bits}b", data, 20)

    def read(self, said):
        chars = feat.clean_(said)
        gains = [self.bias + self.scale * sum(self.weights[f] for f in feat.feats(chars, i, self.bits)) for i in range(len(chars))]
        return feat.spans(feat.path(gains, self.switch), said) if chars else []


def rows():
    """자료의 모양: 코드는 codes.tsv 에 있고, 이름은 문장에 그대로 나온다."""
    known, wrong = set(common.CODES), []
    for writer, line, said, code, names, _ in common.raw():
        if code not in known: wrong.append(f"data/{writer}.tsv {line}번째 줄: 모르는 코드 {code}")
        wrong += [f"data/{writer}.tsv {line}번째 줄: 문장에 없는 이름 {name}" for name in names if name not in said]
    return wrong


def golden(intent, names):
    """대조 자료의 모든 줄을 앱에 넣은 가중치로 다시 계산한다."""
    wrong = []
    for line in GOLDEN.read_text(encoding="utf-8").split("\n")[1:]:
        if not line: continue
        said, features, sums, top, spans = line.split("\t")
        found, added, scores, shares = intent.read(said)
        if features != " ".join(map(str, found)): wrong.append(f"특징이 다르다: {said}")
        if sums != " ".join(map(str, added)): wrong.append(f"합이 다르다: {said}")
        for shown, i in zip(top.split(" "), sorted(range(len(scores)), key=lambda c: -scores[c])):
            code, score, share = shown.split(":")
            if code != common.CODES[i] or abs(float(score) - scores[i]) > .001 or abs(float(share) - shares[i]) > .001: wrong.append(f"점수가 다르다: {said} {shown}")
        if spans != ("|".join(names.read(said)) or "-"): wrong.append(f"이름이 다르다: {said}")
    return wrong


def check():
    made = json.loads(MADE.read_text(encoding="utf-8"))
    weights = {name: embedded(name) for name in DATA}
    now = {"clean.tsv": s1_clean.made().encode(), **weights, "golden.tsv": GOLDEN.read_bytes()}
    wrong = rows() + [f"{name}: made.json 에 적은 값과 다르다" for name, data in now.items() if sha(data) != made[name]]
    return wrong + golden(Intent(weights["intent.bin"]), Names(weights["names.bin"]))


def built(folder):
    ours = {**{name: embedded(name) for name in DATA}, "golden.tsv": GOLDEN.read_bytes(), "clean.tsv": s1_clean.made().encode(),
            **{f"kotlin/{file}": (APP / file).read_bytes() for file in DATA.values()}}
    return [f"{name}: 다시 만든 것이 앱에 넣은 것과 다르다" for name, data in ours.items() if (folder / name).read_bytes() != data]


def adopt(folder):
    for file in DATA.values(): shutil.copyfile(folder / "kotlin" / file, APP / file)
    shutil.copyfile(folder / "golden.tsv", GOLDEN)
    MADE.write_text(json.dumps({name: sha((folder / name).read_bytes()) for name in ("clean.tsv", "pool.tsv.gz", "intent.bin", "names.bin", "golden.tsv")}, indent=2) + "\n", encoding="utf-8")


def main(args):
    if args and (len(args) != 2 or args[0] not in ("--built", "--adopt")): sys.exit(__doc__)
    if args and args[0] == "--adopt": adopt(Path(args[1]))
    wrong = check() + (built(Path(args[1])) if args else [])
    print("\n".join(wrong) or "모두 같다")
    return 1 if wrong else 0


if __name__ == "__main__": sys.exit(main(sys.argv[1:]))
