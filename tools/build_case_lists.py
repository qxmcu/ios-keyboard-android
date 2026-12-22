#!/usr/bin/env python3
"""
Capital letters and accents the word lists can't hold (1.7.0, package 9 change 4), from
Tatoeba sentences (CC BY 2.0 FR, https://tatoeba.org), 2% held out (id % 50 == 0):

- German nouns: words written with a capital in the middle of a sentence in more than 90%
  of their uses ("zeit" -> "Zeit").
- Spanish, Portuguese, French and Italian names: words nearly always capitalised whose
  accented spelling is more common than the plain one ("maria" -> "María").

    python3 tools/build_case_lists.py /path/to/download/cache [codes]

Writes packs-v2/dictionaries/<code>_case.txt: "typed<TAB>Proper" lines, downloaded with the
word list. Run tools/packs_index.py afterwards.
"""
import bz2, re, sys, unicodedata
from collections import Counter, defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PACKS = ROOT / "packs-v2" / "dictionaries"


def words_file(code):
    f = PACKS / f"{code}_words.txt"
    return f if f.exists() else ROOT / "packs" / "dictionaries" / f.name
LANGS = {"de": "deu", "es": "spa", "pt": "por", "fr": "fra", "it": "ita"}
TOK = re.compile(r"[^\W\d_]+", re.UNICODE)
# Tatoeba's stock characters: far more common there than in real messages.
SKIP = {"tom", "mary", "john", "sami", "layla", "ziri", "rima", "yanni", "skura", "mennad", "baya", "taninna", "alice"}


def fold(w):
    return "".join(c for c in unicodedata.normalize("NFD", w) if unicodedata.category(c) != "Mn")


def words_of(code):
    out = {}
    for line in words_file(code).read_text(encoding="utf-8").splitlines():
        p = line.split("\t")
        if p and p[0]:
            out[p[0]] = int(p[1]) if len(p) > 1 and p[1].isdigit() else 1
    return out


def tokens(cache, tat):
    with bz2.open(Path(cache) / f"{tat}_sentences.tsv.bz2", "rt", encoding="utf-8") as f:
        for line in f:
            p = line.rstrip("\n").split("\t")
            if len(p) < 3 or int(p[0]) % 50 == 0:
                continue
            # Sentence starts (and starts after . ! ? : or a quote) are capitalised anyway.
            for part in re.split(r"[.!?:;\"«»“”„]+", p[2]):
                ws = TOK.findall(part)
                yield ws


def build(cache, code):
    known = words_of(code)
    cap = Counter(); low = Counter(); forms = defaultdict(Counter)
    for ws in tokens(cache, LANGS[code]):
        for i, w in enumerate(ws):
            if i == 0 or len(w) < 2 or (w.isupper() and len(w) > 1):
                continue
            l = w.lower()
            if w[0].isupper():
                cap[l] += 1; forms[l][w] += 1
            else:
                low[l] += 1
    out = {}
    if code == "de":
        for l, c in cap.items():
            n = c + low[l]
            if n >= 3 and c / n > 0.9 and l in known and l not in SKIP and len(l) >= 3:
                out[l] = forms[l].most_common(1)[0][0]
    else:
        # Names: capitalised > 90% of the time; the accented spelling beats the plain one.
        by_fold = defaultdict(list)
        for l in set(cap) | set(low):
            by_fold[fold(l)].append(l)
        for plain, group in by_fold.items():
            accented = [g for g in group if g != plain]
            if not accented:
                continue
            best = max(accented, key=lambda g: cap[g] + low[g])
            n = cap[best] + low[best]
            plain_n = cap[plain] + low[plain]
            if n >= 3 and cap[best] / n > 0.9 and n > plain_n and plain not in SKIP and len(plain) >= 3:
                # The plain spelling must not be an ordinary word of its own (es "papa" vs "papá").
                if plain in known and known[plain] > known.get(best, 0):
                    continue
                out[plain] = forms[best].most_common(1)[0][0]
    lines = [f"{k}\t{v}" for k, v in sorted(out.items())]
    (PACKS / f"{code}_case.txt").write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(code, len(lines), "entries,", (PACKS / f"{code}_case.txt").stat().st_size // 1024, "KB")


if __name__ == "__main__":
    cache = sys.argv[1]
    for code in (sys.argv[2:] or list(LANGS)):
        build(cache, code)
