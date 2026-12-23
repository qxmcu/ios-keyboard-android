#!/usr/bin/env python3
"""
Builds the sentence converters for Japanese and Chinese (1.7.1), read by ime/SentenceConverter.kt.

  packs-v2/dictionaries/ja_sentences.bin
      Words, part-of-speech ids, costs and the connection table of Mozc
      (https://github.com/google/mozc, BSD 3-Clause; the dictionary comes from IPAdic / NAIST-jdic
      and is under their own licence, see THIRD_PARTY_NOTICES.md). Rare words are left out.
  packs-v2/dictionaries/zh_sentences.bin
      Words and pinyin of rime-ice (https://github.com/iDvel/rime-ice, GPL-3.0). How often words
      and word pairs come up is counted from the OPUS OpenSubtitles 2018 corpus.

Usage: python3 -I tools/build_cjk.py ja <mozc/src/data/dictionary_oss folder>
       python3 -I tools/build_cjk.py zh <rime-ice/cn_dicts folder> <OpenSubtitles zh_cn.txt.gz>

File: "KBS1", then zlib of (little endian): type, keys, entries, table size, pairs (int32 each);
keys sorted, each as shared-prefix length, rest length, rest (bytes; kana as code - 0x3040);
entries per key (uint8); costs (uint16, 500 = one nat); Japanese: left and right ids (uint16);
text lengths (uint8, 0 = the reading itself, 255 = the reading in katakana); texts (UTF-8);
Japanese: table (uint8, 64 = 1 unit), row = right id of the word before, column = left id;
Chinese: number of pairs per word before (uint16, one row more for the start of a sentence),
then the word after (int32) and the gain (uint8, 25 = 1 unit).
"""
import collections, glob, math, os, re, struct, sys, zlib
from multiprocessing import Pool

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
OUT = os.path.join(ROOT, "packs-v2", "dictionaries")

def le(fmt, xs):
    xs = list(xs)
    return struct.pack(f"<{len(xs)}{fmt}", *xs)

def write(name, kind, table, items, enc, conn=b"", pairs=None):
    """items: {key: [(text, cost, left, right)]} -> file; returns {text: [entry index]}"""
    keys = sorted(items, key=enc)
    kb = bytearray(); counts = []; ents = []; prev = b""
    for k in keys:
        b = enc(k); s = 0
        while s < min(len(b), len(prev), 255) and b[s] == prev[s]: s += 1
        kb += bytes((s, len(b) - s)) + b[s:]; prev = b
        es = sorted(items[k], key=lambda e: e[1])[:255]
        counts.append(len(es)); ents += [(k, *e) for e in es]
    lens = bytearray(); tb = bytearray(); at = collections.defaultdict(list)
    for i, (k, t, c, l, r) in enumerate(ents):
        if kind == 1 or not l: at[t].append(i)   # not for first-letter shortcuts
        if t == k: lens.append(0); continue
        if kind == 1 and t == "".join(chr(ord(x) + 0x60) if "ぁ" <= x <= "ゖ" else x for x in k): lens.append(255); continue
        u = t.encode(); assert len(u) < 255; lens.append(len(u)); tb += u
    n = 0; pb = b""
    if pairs is not None:
        rows = [[] for _ in range(len(ents) + 1)]
        for (a, b), g in pairs.items():
            for i in ([len(ents)] if a == "^" else at.get(a, ())):
                rows[i] += [(j, g) for j in at.get(b, ())]
        for r in rows: r.sort()
        n = sum(map(len, rows))
        pb = le("H", map(len, rows)) + le("i", (j for r in rows for j, _ in r)) + bytes(g for r in rows for _, g in r)
    body = struct.pack("<5i", kind, len(keys), len(ents), table, n) + bytes(kb) + bytes(counts) + le("H", (min(e[2], 65535) for e in ents))
    if kind == 1: body += le("H", (e[3] for e in ents)) + le("H", (e[4] for e in ents))
    body += struct.pack("<i", len(tb)) + bytes(lens) + bytes(tb) + conn + pb
    data = b"KBS1" + zlib.compress(body, 9)
    open(os.path.join(OUT, name), "wb").write(data)
    print(name, len(keys), "keys", len(ents), "words", n, "pairs", f"{len(data) / 1e6:.1f} MB")

# --- Japanese -----------------------------------------------------------------
def numbers():
    """(reading, "3時", "三時", right id): times, dates, ages and counts, which Mozc makes with code of its own."""
    ones = ["", "いち", "に", "さん", "よん", "ご", "ろく", "なな", "はち", "きゅう"]; kan = " 一二三四五六七八九"
    def read(n): return ("" if n < 10 else ("" if n < 20 else ones[n // 10]) + "じゅう") + ones[n % 10]
    def kanji(n): return ("" if n < 10 else (kan[n // 10] if n >= 20 else "") + "十") + (kan[n % 10] if n % 10 else "")
    def ends(n, change):   # the reading with its last digit said another way
        r = read(n)
        for old, new in change:
            if r.endswith(old): return r[:-len(old)] + new
        return r
    four = [("よん", "よ")]; hard = [("いち", "いっ"), ("ろく", "ろっ"), ("はち", "はっ"), ("じゅう", "じゅっ")]
    for n in range(1, 100):
        if n > 9: yield read(n), str(n), kanji(n), 2046
        if n <= 24:
            hour = ends(n, four + [("なな", "しち"), ("きゅう", "く")]) + "じ"
            for r, t in (("", ""), ("ごぜん", "午前"), ("ごご", "午後")): yield r + hour, f"{t}{n}時", t + kanji(n) + "時", 2015
        if n <= 12: yield ends(n, [("よん", "し"), ("なな", "しち"), ("きゅう", "く")]) + "がつ", f"{n}月", kanji(n) + "月", 2016
        if n <= 59:
            p = ends(n, hard); yield p + ("ぷん" if p[-1] in "っん" else "ふん"), f"{n}分", kanji(n) + "分", 2011
        if 11 <= n <= 31 and n not in (14, 20, 24): yield ends(n, [("なな", "しち"), ("きゅう", "く")]) + "にち", f"{n}日", kanji(n) + "日", 2011
        if n >= 3: yield ends(n, four) + "にん", f"{n}人", kanji(n) + "人", 2011
        yield ends(n, hard) + "さい", f"{n}歳", kanji(n) + "歳", 2011
        yield ends(n, hard) + "こ", f"{n}個", kanji(n) + "個", 2011
        yield ends(n, hard) + "かい", f"{n}回", kanji(n) + "回", 2014
        yield ends(n, four) + "ねん", f"{n}年", kanji(n) + "年", 2011
    for r, n in zip("ついたち ふつか みっか よっか いつか むいか なのか ようか ここのか とおか".split(), range(1, 11)): yield r, f"{n}日", kanji(n) + "日", 2011
    for r, n in (("じゅうよっか", 14), ("はつか", 20), ("にじゅうよっか", 24)): yield r, f"{n}日", kanji(n) + "日", 2011
    for r, n in (("ひとり", 1), ("ふたり", 2)): yield r, f"{n}人", kanji(n) + "人", 2011

def japanese(folder):
    items = collections.defaultdict(dict)
    for f in sorted(glob.glob(os.path.join(folder, "d*[0-9].txt"))):
        for line in open(f, encoding="utf-8"):
            fields = line.rstrip("\n").split("\t")
            if len(fields) != 5: continue   # common misspellings, marked as such
            key, l, r, cost, text = fields; cost = int(cost)
            if not re.fullmatch("[ぁ-ゖー]+", key) or len(key) > 24: continue
            if cost < 6500 or (len(key) <= 4 and cost < 7400): items[key][(text, int(l), int(r))] = cost
    for key, digits, kanji, right in numbers():
        d = items[key]; base = 3600 if len(key) > 3 or right in (2015, 2016) else 4700
        for text, cost in ((digits, base), (kanji, base + 500)):
            if not any(t == text and c <= cost for (t, _, _), c in d.items()): d[(text, 2046, right)] = cost
    with open(os.path.join(folder, "connection_single_column.txt")) as f:
        n = int(f.readline()); conn = bytes(min(255, round(int(x) / 64)) for x in f)
    assert len(conn) == n * n
    write("ja_sentences.bin", 1, n, {k: [(t, c, l, r) for (t, l, r), c in d.items()] for k, d in items.items()},
          lambda k: bytes(ord(c) - 0x3040 for c in k), conn)

# --- Chinese ------------------------------------------------------------------
WORDS = {}   # word -> {pinyin: weight}
CHARS = {}
COST = {}
CAP = 300_000   # a few names carry made-up weights

def load_zh(folder):
    han = re.compile("[一-鿿〇]+")
    for name in ("base", "ext"):
        for line in open(os.path.join(folder, name + (".yaml" if os.path.exists(os.path.join(folder, name + ".yaml")) else ".dict.yaml")), encoding="utf-8"):
            p = line.rstrip("\n").split("\t")
            if len(p) == 3 and p[2].isdigit() and re.fullmatch("[a-zü ]+", p[1]) and han.fullmatch(p[0]):
                d = WORDS.setdefault(p[0], {}); py = p[1].replace("ü", "v"); d[py] = max(d.get(py, 0), int(p[2]))
    f = os.path.join(folder, "8105.yaml")
    for line in open(f if os.path.exists(f) else os.path.join(folder, "8105.dict.yaml"), encoding="utf-8"):
        p = line.rstrip("\n").split("\t")
        if len(p) >= 2 and len(p[0]) == 1 and re.fullmatch("[a-zü]+", p[1]):
            CHARS.setdefault(p[0], {})[p[1].replace("ü", "v")] = int(p[2]) if len(p) > 2 and p[2] else 1
    n = {w: min(max(d.values()), CAP) + 1 for w, d in WORDS.items()}
    for c, d in CHARS.items(): n[c] = min(max(d.values()) / 20, CAP) + 1
    total = math.log(sum(n.values()))
    COST.update({w: total - math.log(c) for w, c in n.items()})

def split(s):
    """The likeliest words of a sentence."""
    n = len(s); best = [0.0] + [1e9] * n; back = [0] * (n + 1)
    for i in range(n):
        for j in range(i + 1, min(n, i + 7) + 1):
            c = COST.get(s[i:j], 20 if j == i + 1 else None)
            if c is not None and best[i] + c < best[j]: best[j] = best[i] + c; back[j] = i
    out = []
    while n: out.append(s[back[n]:n]); n = back[n]
    return out[::-1]

def count(lines):
    one = collections.Counter(); two = collections.Counter()
    for line in lines:
        for run in re.findall("[一-鿿]+", line):
            if len(run) > 30: continue
            w = split(run); one.update(w); two.update(zip(["^"] + w, w))
    return one, collections.Counter({k: v for k, v in two.items() if v > 1})

def batches(path):
    d = zlib.decompressobj(31); rest = b""; lines = []
    with open(path, "rb") as f:
        while block := f.read(1 << 20):
            parts = (rest + d.decompress(block)).split(b"\n"); rest = parts.pop()
            lines += [x.decode("utf-8", "ignore") for x in parts]
            while len(lines) > 100_000: yield lines[:100_000]; lines = lines[100_000:]
    yield lines

def chinese(folder, corpus):
    load_zh(folder)
    one = collections.Counter(); two = collections.Counter()
    with Pool(3) as p:
        for a, b in p.imap(count, batches(corpus)):
            one.update(a); two.update(b)
    total = sum(one.values()); weights = sum(min(max(d.values()), CAP) for d in WORDS.values())
    prob = {}
    for w, d in WORDS.items():
        t = sum(d.values()); q = .75 * one.get(w, 0) / total + .25 * min(max(d.values()), CAP) / weights
        for py, x in d.items(): prob[(py.replace(" ", ""), w)] = max(q * (x + .5) / (t + .5 * len(d)), 1e-10)
    tc = sum(sum(d.values()) for d in CHARS.values())
    for c, d in CHARS.items():
        t = sum(d.values()) + 1
        for py, x in d.items():
            prob[(py, c)] = max(prob.get((py, c), 0), (.75 * one.get(c, 0) / total + .02 * x / tc) * (x + .5) / t, 1e-10)
    ranked = sorted(prob.items(), key=lambda x: (-x[1], x[0]))
    keep = ranked[:300_000] + [x for x in ranked[300_000:] if len(x[0][1]) == 1]
    items = collections.defaultdict(list); top = {}
    for (py, w), q in keep:
        items[py].append((w, round(-500 * math.log(q)), 0, 0)); top[w] = max(top.get(w, 0), q)
    # First letters only ("nh" -> 你好, "w" -> 我): the commonest few, and dearer than the full spelling.
    short = collections.defaultdict(list)
    for (py, w), q in ranked[:40_000]:
        for full in (WORDS.get(w) or CHARS.get(w) or {}):
            s = full.split(" ")
            if full.replace(" ", "") != py or len(s) > 4: continue
            for k in {"".join(x[0] for x in s), "".join(re.match("[zcs]h|.", x)[0] for x in s)}:
                if len(short[k]) < 8 and k not in ("a", "o", "e") and k != py: short[k].append((w, round(-500 * math.log(q)) + 1200 + 900 * len(s), 1, 0))
    for k, es in short.items():
        have = {e[0] for e in items[k]}
        items[k] += [e for e in es if e[0] not in have]
    # How much likelier a word is after another one than on its own.
    lam = .8; one["^"] = sum(c for (a, _), c in two.items() if a == "^"); pairs = {}
    for (a, b), c in sorted(two.items(), key=lambda x: (-x[1], x[0])):
        if c < 4 or len(pairs) >= 500_000: break
        if b not in top or (a != "^" and a not in top): continue
        g = round(20 * math.log((lam * c / one[a] + (1 - lam) * top[b]) / top[b]))
        if g > 2: pairs[(a, b)] = min(g, 255)
    write("zh_sentences.bin", 2, 0, items, lambda k: k.encode(), pairs=pairs)

if __name__ == "__main__":
    if sys.argv[1:2] == ["ja"]: japanese(sys.argv[2])
    elif sys.argv[1:2] == ["zh"]: chinese(sys.argv[2], sys.argv[3])
    else: sys.exit(__doc__)
