#!/usr/bin/env python3
"""
Next-word prediction data for every language with a word list (1.6.0), built the same
way as English's Tatoeba part: two- and three-word contexts from Tatoeba sentences
(CC BY 2.0 FR, https://tatoeba.org), 2% held out (id % 50 == 0) for the benchmark.
Also writes the Arabic word list (FrequencyWords, OpenSubtitles 2018, CC BY-SA 4.0).

    python3 tools/build_ngrams_multi.py /path/to/download/cache

Outputs packs-v2/dictionaries/<code>_ngrams.txt (downloaded on demand by the app) and
app/src/test/resources/pred/<code>.txt (held-out sentences for MultiLanguageReport).
"""
import bz2, os, re, sys, urllib.request
from collections import defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PACKS = ROOT / "packs-v2" / "dictionaries"
HELD = ROOT / "app/src/test/resources/pred"
LANGS = {"es": "spa", "fr": "fra", "de": "deu", "ru": "rus", "it": "ita", "pt": "por", "nl": "nld", "pl": "pol",
         "sv": "swe", "no": "nob", "da": "dan", "tr": "tur", "id": "ind", "uk": "ukr", "ar": "ara",
         "vi": "vie", "fa": "pes", "ko": "kor"}
# 1.7.0: the keyboards imported from HeliBoard (tools/imported_langs.json).
import json as _json
LANGS.update({c: v["tatoeba"] for c, v in _json.loads((Path(__file__).resolve().parent / "imported_langs.json")
                                                      .read_text(encoding="utf-8")).items()})
# Tatoeba's stock characters are far more common there than in real messages.
NAMES = {"tom", "mary", "john", "sami", "layla", "ziri", "rima", "yanni", "skura", "mennad", "baya", "taninna", "alice",
         "тому", "том", "мэри", "томом", "тома", "мері", "томові"}
# The same names as each language writes them: kept in the word lists, never offered as a next word.
STOCK = NAMES | set("""tomek tomas tomás toms tomi tomo tomasz mária mari marija marie maria maría meri mērija marío mariya
توم تام ٹام ماري مری میری টম মেরি তম תום מרי ტომი ტომმა ტომს მერი мери мэри том том мери டாம் மேரி టామ్ మేరీ ടോം മേരി
тому томът томның томға томды томнан томмен мэриге мэридің ටොම් මේරි թոմը թոմն թոմ թոմի մերին մերի μαίρη τομ""".split())
# "tom" is also an ordinary word here ("o tom", "tom" = volume): only dropped as the first word.
TOM_IS_A_WORD = {"cs", "sk", "hr", "sl", "sr", "pl", "mk", "sv", "bg", "ru", "uk"}

def strip_names(code):
    """Takes the stock names out of the predictions of an already built file."""
    p = PACKS / f"{code}_ngrams.txt"
    if not p.exists(): p = ROOT / "packs" / "dictionaries" / p.name
    out = []
    for line in p.read_text(encoding="utf-8").splitlines():
        ctx, rest = line.split("\t")
        drop = STOCK if ctx.split()[0] == "<s>" or code not in TOM_IS_A_WORD else STOCK - {"tom", "том", "tomo", "тому"}
        keep = [e for e in rest.split(" ") if e.rsplit(":", 1)[0] not in drop]
        if keep: out.append(ctx + "\t" + " ".join(keep))
    p.write_text("\n".join(out) + "\n", encoding="utf-8")

# Letters plus combining marks (vowel signs in Indic scripts are marks, not letters).
_MARKS = "".join(chr(c) for c in range(0x300, 0x2000) if __import__("unicodedata").category(chr(c)).startswith("M"))
_L = r"(?:[^\W\d_]|[" + re.escape(_MARKS) + r"])"
TOK = re.compile(_L + r"(?:" + _L + r"|['’\-](?=" + _L + r"))*", re.UNICODE)
TRI_MIN, TRI_TOP, MINCOUNT = 6, 8, 2


def fetch(url, dest):
    if not dest.exists():
        print("downloading", url)
        req = urllib.request.Request(url, headers={"User-Agent": "ios-keyboard-android build"})
        with urllib.request.urlopen(req, timeout=120) as r, open(dest, "wb") as f:
            f.write(r.read())
    return dest


def words_of(code):
    f = PACKS / f"{code}_words.txt"
    if not f.exists(): f = ROOT / "packs" / "dictionaries" / f.name
    out = {}
    for i, line in enumerate(f.read_text(encoding="utf-8").splitlines()):
        w = line.split("\t")[0].lower()
        if w and w not in out: out[w] = i
    return out


def build(code, cache):
    tat = fetch(f"https://downloads.tatoeba.org/exports/per_language/{LANGS[code]}/{LANGS[code]}_sentences.tsv.bz2",
                cache / f"{code}_sentences.tsv.bz2")
    vocab = words_of(code)
    top = {w for w, r in vocab.items() if r < 80000}
    bi = defaultdict(lambda: defaultdict(int)); tri = defaultdict(lambda: defaultdict(int))
    held, n = [], 0
    with bz2.open(tat, "rt", encoding="utf-8") as f:
        for line in f:
            parts = line.rstrip("\n").split("\t")
            if len(parts) < 3 or not parts[0].isdigit(): continue
            raw = parts[2]
            if code == "tr": raw = raw.replace("İ", "i").replace("I", "ı")
            # Armenian puts ՞ ՛ ՜ inside the word ("որտե՞ղ").
            if code == "hy": raw = re.sub("[՛՜՞]", "", raw)
            text = raw.lower().replace("’", "'")
            if code == "fa": text = text.replace("ي", "ی").replace("ك", "ک")
            if code == "vi":
                import unicodedata
                text = unicodedata.normalize("NFC", text)
            toks = TOK.findall(text)
            if not toks: continue
            if int(parts[0]) % 50 == 0:
                if len(held) < 300 and 3 <= len(toks) <= 14 and all(t in vocab for t in toks) and not NAMES.intersection(toks) \
                        and not (code == "ko" and any(t.startswith(("톰", "메리")) for t in toks)):
                    held.append(" ".join(toks))
                continue
            if NAMES.intersection(toks) and int(parts[0]) % 10: continue
            # Korean attaches particles to names (톰은, 메리가).
            if code == "ko" and any(t.startswith(("톰", "메리")) for t in toks) and int(parts[0]) % 10: continue
            n += 1
            seq = ["<s>"] + toks
            for i in range(1, len(seq)):
                bi[seq[i - 1]][seq[i]] += 1
                if i >= 2: tri[seq[i - 2] + " " + seq[i - 1]][seq[i]] += 1
    def ok(y): return y in vocab
    rows = []
    for x in sorted(bi):
        if x != "<s>" and x not in top: continue
        c = bi[x]; tot = sum(c.values())
        if tot < 2: continue
        best = [(y, k / tot) for y, k in sorted(c.items(), key=lambda r: -r[1]) if ok(y)][:10]
        best = [(y, p) for y, p in best if p >= 0.004]
        if best: rows.append((x, best))
    n_tri = 0
    for ctx in sorted(tri):
        c = tri[ctx]; tot = sum(c.values())
        if tot < TRI_MIN: continue
        best = [(y, k / tot) for y, k in sorted(c.items(), key=lambda r: -r[1]) if ok(y) and k >= MINCOUNT][:TRI_TOP]
        best = [(y, p) for y, p in best if p >= 0.03]
        if best: rows.append((ctx, best)); n_tri += 1
    with open(PACKS / f"{code}_ngrams.txt", "w", encoding="utf-8") as f:
        for ctx, best in rows:
            f.write(ctx + "\t" + " ".join(f"{y}:{max(1, round(p * 10000))}" for y, p in best) + "\n")
    strip_names(code)
    HELD.mkdir(parents=True, exist_ok=True)
    (HELD / f"{code}.txt").write_text("\n".join(held) + "\n", encoding="utf-8")
    print(f"{code}: {n} sentences, {len(rows) - n_tri} word + {n_tri} two-word contexts, {len(held)} held out")


def arabic_words(cache):
    src = fetch("https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/ar/ar_50k.txt", cache / "ar_50k.txt")
    arabic = re.compile(r"^[ء-يٱ-ۓ]+$")
    rows = []
    for line in src.read_text(encoding="utf-8").splitlines():
        p = line.split(" ")
        if len(p) == 2 and arabic.match(p[0]) and p[1].isdigit(): rows.append((p[0], int(p[1])))
    with open(PACKS / "ar_words.txt", "w", encoding="utf-8") as f:
        for w, c in rows: f.write(f"{w}\t{c}\n")
    print("ar_words.txt", len(rows))


def korean_words(cache):
    """1.7.0: Korean words (eojeol) for predictions and fixes on the keys typed (FrequencyWords, count >= 3, 100k)."""
    src = fetch("https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/ko/ko_full.txt", cache / "ko_full.txt")
    hangul = re.compile(r"^[가-힣]+$")
    rows = []
    with open(src, encoding="utf-8") as f:
        for line in f:
            p = line.split(" ")
            if len(p) != 2 or not p[1].strip().isdigit(): continue
            if int(p[1]) < 3: break
            if hangul.match(p[0]): rows.append((p[0], int(p[1])))
            if len(rows) >= 100_000: break
    with open(PACKS / "ko_words.txt", "w", encoding="utf-8") as f:
        for w, c in rows: f.write(f"{w}\t{c}\n")
    print("ko_words.txt", len(rows))


VI_LETTERS = re.compile(r"^[a-zàáảãạăằắẳẵặâầấẩẫậđèéẻẽẹêềếểễệìíỉĩịòóỏõọôồốổỗộơờớởỡợùúủũụưừứửữựỳýỷỹỵ]+$")


def vietnamese_words(cache):
    """Vietnamese syllables (FrequencyWords vi, OpenSubtitles 2018, CC BY-SA 4.0)."""
    import unicodedata
    src = fetch("https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/vi/vi_50k.txt", cache / "vi_50k.txt")
    rows, seen = [], set()
    for line in src.read_text(encoding="utf-8").splitlines():
        p = line.split(" ")
        if len(p) != 2 or not p[1].isdigit(): continue
        w = unicodedata.normalize("NFC", p[0].lower())
        if w in seen or not VI_LETTERS.match(w) or int(p[1]) < 3: continue
        seen.add(w); rows.append((w, int(p[1])))
    with open(PACKS / "vi_words.txt", "w", encoding="utf-8") as f:
        for w, c in rows: f.write(f"{w}\t{c}\n")
    print("vi_words.txt", len(rows))


def persian_words(cache):
    """Persian words (FrequencyWords fa, CC BY-SA 4.0), Arabic ي / ك written as Persian ی / ک."""
    src = fetch("https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/fa/fa_50k.txt", cache / "fa_50k.txt")
    persian = re.compile(r"^[ء-يٱ-ۓیکگپچژ]+$")
    counts = {}
    for line in src.read_text(encoding="utf-8").splitlines():
        p = line.split(" ")
        if len(p) != 2 or not p[1].isdigit(): continue
        w = p[0].replace("ي", "ی").replace("ك", "ک").strip("\u200c")
        if not w or not persian.match(w) or int(p[1]) < 3: continue
        counts[w] = counts.get(w, 0) + int(p[1])
    rows = sorted(counts.items(), key=lambda r: -r[1])
    with open(PACKS / "fa_words.txt", "w", encoding="utf-8") as f:
        for w, c in rows: f.write(f"{w}\t{c}\n")
    print("fa_words.txt", len(rows))


WORD_LISTS = {"ar": arabic_words, "vi": vietnamese_words, "fa": persian_words, "ko": korean_words}

if __name__ == "__main__":
    cache = Path(sys.argv[1]); cache.mkdir(parents=True, exist_ok=True)
    codes = [c for c in sys.argv[2:] if c != "--names"] or list(LANGS)
    if "--names" in sys.argv:
        for code in codes: strip_names(code)
        sys.exit()
    for code in codes:
        if code in WORD_LISTS: WORD_LISTS[code](cache)
    for code in codes:
        build(code, cache)
