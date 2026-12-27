"""주소로 알 수 없는 결제처를 약관 본문으로 나눈다.

사용법: python classify_text.py <목록.csv> <주소 분류.csv> <parquet 폴더> <결과 폴더>
주소에 업종이 뚜렷한 곳을 정답으로 삼아 본문의 낱말을 학습한다. 정답을 주소에서 얻었으므로
본문에서 그 주소의 낱말은 지우고 학습한다. 확신이 낮으면 '기타'로 남긴다.
"""
import collections, csv, glob, json, multiprocessing as mp, os, pathlib, random, re, sys, time

import numpy as np
import pyarrow.parquet as pq
import scipy.sparse as sp
from sklearn.feature_extraction.text import HashingVectorizer, TfidfTransformer
from sklearn.linear_model import SGDClassifier

CHARS, PAGES, BITS = 9000, 2, 18
ROWS = {}
VECTOR = HashingVectorizer(n_features=1 << BITS, alternate_sign=False, norm=None, lowercase=True,
                           token_pattern=r"(?u)\b[^\W\d_]{3,}\b", dtype=np.float32)


def row_of(host):
    """parquet의 호스트를 목록의 도메인에 맞춘다. shop.example.com은 example.com이다."""
    while host:
        if host in ROWS:
            return ROWS[host]
        host = host.partition(".")[2]


def read(path):
    ids, texts, seen = [], [], collections.Counter()
    for batch in pq.ParquetFile(path).iter_batches(batch_size=4096, columns=["h", "text"]):
        for host, text in zip(batch["h"].to_pylist(), batch["text"].to_pylist()):
            row = row_of(host or "")
            if row is None or not text or seen[row] >= PAGES:
                continue
            seen[row] += 1
            ids.append(row)
            texts.append((host, text[:CHARS]))
    if not ids:
        return None
    clean = []
    for host, text in texts:
        names = [w for w in re.split(r"[^a-z]+", host.lower()) if len(w) > 3]
        clean.append(re.sub("|".join(map(re.escape, names)), " ", text.lower()) if names else text)
    counts = VECTOR.transform(clean)
    return np.array(ids, dtype=np.int32), counts, [(i, t[:260]) for i, (_, t) in zip(ids, texts) if i % 997 == 0]


def main(listing, domain, folder, target):
    start = time.time()
    with open(listing, encoding="utf-8-sig", newline="") as f:
        hosts = [r[0] for r in csv.reader(f)][1:]
    ROWS.update({h: i for i, h in enumerate(hosts)})
    with open(domain, encoding="utf-8-sig", newline="") as f:
        first = [(r[1], r[2]) for r in csv.reader(f)][1:]
    assert len(first) == len(hosts)
    ids, blocks, snippets = [], [], {}
    with mp.Pool(max(1, os.cpu_count() - 1)) as pool:
        for part in pool.imap_unordered(read, sorted(glob.glob(folder + "/*.parquet"))):
            if part:
                ids.append(part[0]); blocks.append(part[1])
                for i, text in part[2]:
                    snippets.setdefault(i, re.sub(r"\s+", " ", text))
    ids, counts = np.concatenate(ids), sp.vstack(blocks, format="csr")
    rows, inverse = np.unique(ids, return_inverse=True)
    merge = sp.csr_matrix((np.ones(len(ids), np.float32), (inverse, np.arange(len(ids)))), (len(rows), len(ids)))
    counts = TfidfTransformer(sublinear_tf=True).fit_transform(merge @ counts)
    print(f"본문이 있는 곳 {len(rows):,} / {len(hosts):,}, {time.time() - start:.0f}초", flush=True)

    label = np.array([first[r][0] if first[r][1] in ("strong", "known") else "" for r in rows])
    index = np.flatnonzero(label != "")
    np.random.default_rng(7).shuffle(index)
    test, train = index[:len(index) // 10], index[len(index) // 10:]
    model = SGDClassifier(loss="log_loss", alpha=2e-6, class_weight="balanced", max_iter=12, n_jobs=-1, random_state=7)
    model.fit(counts[train], label[train])

    def predict(x):
        out, sure = [], []
        for a in range(0, x.shape[0], 20000):
            p = model.predict_proba(x[a:a + 20000])
            out.append(p.argmax(1)); sure.append(p.max(1))
        return model.classes_[np.concatenate(out)], np.concatenate(sure)

    guess, sure = predict(counts[test])
    curve = []
    for cut in (0, .2, .3, .4, .5, .6, .7, .8):
        keep = sure >= cut
        curve.append((cut, float(keep.mean()), float((guess[keep] == label[test][keep]).mean())))
        print("기준 %.1f  남김 %.1f%%  주소 분류와 일치 %.1f%%" % (cut, 100 * curve[-1][1], 100 * curve[-1][2]), flush=True)
    cut = next((c for c, _, hit in curve if hit >= .8), .6)

    guess, sure = predict(counts)
    final, source = [c for c, _ in first], [s for _, s in first]
    for r, g, s in zip(rows, guess, sure):
        if source[r] in ("none", "weak") and s >= cut:
            final[r], source[r] = str(g), "text"
    names = sorted(json.loads((pathlib.Path(__file__).parent / "web_keywords.json").read_text(encoding="utf-8"))) + ["convenience", "other"]
    names = list(dict.fromkeys(names))
    code = {n: chr(65 + i) for i, n in enumerate(names)}
    how = {"known": "k", "strong": "d", "weak": "w", "text": "t", "none": "n"}
    out = pathlib.Path(target); out.mkdir(parents=True, exist_ok=True)
    (out / "codes.txt").write_text("".join(code[c] for c in final) + "\n" + "".join(how[s] for s in source) + "\n", encoding="ascii")
    count = collections.Counter(final)
    (out / "summary.json").write_text(json.dumps({
        "rows": len(hosts), "with_text": int(len(rows)), "cut": cut, "agreement": curve, "codes": code,
        "categories": dict(count.most_common()), "how": dict(collections.Counter(source))}, ensure_ascii=False, indent=1), encoding="utf-8")
    picks = sorted(snippets); random.Random(7).shuffle(picks)
    with open(out / "sample.tsv", "w", encoding="utf-8") as f:
        for i in picks[:200]:
            f.write(f"{hosts[i]}\t{final[i]}\t{source[i]}\t{snippets[i][:220]}\n")
    print(count.most_common(), f"{time.time() - start:.0f}초")


if __name__ == "__main__":
    main(*sys.argv[1:])
