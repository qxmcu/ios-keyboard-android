#!/usr/bin/env python3
"""1.7.0: Russian, Ukrainian and Arabic word lists checked by Hunspell (1.7.0: and the imported keyboards).

FrequencyWords full counts (OpenSubtitles 2018, count >= 3), keeping only words the
LibreOffice Hunspell dictionary for the language accepts, up to 100,000 words.
Needs `pip install spylls` (MIT). Usage: tools/build_hunspell_lists.py <cache dir> [codes of imported keyboards…]
"""
import re, sys, urllib.request
from pathlib import Path
from spylls.hunspell import Dictionary

PACKS = Path(__file__).resolve().parent.parent / "packs-v2" / "dictionaries"
FW = "https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/{c}/{c}_full.txt"
LO = "https://raw.githubusercontent.com/LibreOffice/dictionaries/master/{p}.{e}"
LANGS = {"ru": ("ru_RU/ru_RU", r"^[а-яё]+(-[а-яё]+)*$"), "uk": ("uk_UA/uk_UA", r"^[а-щьюяєіїґ']+(-[а-щьюяєіїґ']+)*$"), "ar": ("ar/ar", r"^[ء-يٱ-ۓ]+$")}


def arabic_spellings(w):
    """Spellings people type without hamza (انا, الى, فى) → the forms Hunspell knows (أنا, إلى, في)."""
    out = set()
    starts = [w] + ([h + w[1:] for h in "أإآ"] if w[:1] == "ا" else []) \
        + ([w[:2] + h + w[3:] for h in "أإآ"] if w.startswith("ال") and w[2:3] == "ا" else []) \
        + ([w[:1] + h + w[2:] for h in "أإ"] if w[:1] in "وفبل" and w[1:2] == "ا" else [])
    for x in starts:
        out.add(x)
        if x.endswith("ى"): out.add(x[:-1] + "ي")
        if x.endswith("ي"): out.add(x[:-1] + "ى")
        if x.endswith("ه"): out.add(x[:-1] + "ة")
        if x.endswith("ئ"): out.add(x[:-1] + "ء")
        if x.endswith("ىء"): out.add(x[:-2] + "يء")
    out.discard(w)
    return out


def fetch(url, dest):
    if not dest.exists(): urllib.request.urlretrieve(url, dest)
    return dest


def build(code, cache):
    path, pat = LANGS[code]
    for e in ("dic", "aff"): fetch(LO.format(p=path, e=e), cache / f"{code}_hun.{e}")
    d = Dictionary.from_files(str(cache / f"{code}_hun"))
    src = fetch(FW.format(c=code), cache / f"{code}_full.txt")
    pat = re.compile(pat)
    rows, start = [], __import__("time").time()
    for n, line in enumerate(open(src, encoding="utf-8")):
        # Some Hunspell files are very slow to check: keep the most common words found in 15 minutes.
        if d and __import__("time").time() - start > 900: print(code, "time budget reached at line", n, flush=True); break
        p = line.split()
        if len(p) != 2 or not p[1].isdigit() or int(p[1]) < 3 or not pat.match(p[0]): continue
        def accepted(w):
            try: return d.lookup(w) or d.lookup(w.capitalize())
            except Exception: return False
        # Hyphenated words (что-то, по-моему) count when the whole or every part is accepted.
        ok = accepted(p[0]) or ("-" in p[0] and all(accepted(x) for x in p[0].split("-"))) \
            or (code == "ar" and any(accepted(v) for v in arabic_spellings(p[0])))
        if ok: rows.append((p[0], p[1]))
        if len(rows) >= 100_000: break
    (PACKS / f"{code}_words.txt").write_text("".join(f"{w}\t{c}\n" for w, c in rows), encoding="utf-8")
    print(f"{code}_words.txt", len(rows))


def imported(code, cache):
    """1.7.0 keyboards (tools/imported_langs.json): Hunspell where LibreOffice has one; else a word
    counts if Tatoeba has it in that language, or if it is common there and not an English word."""
    import bz2, json
    info = json.loads((Path(__file__).resolve().parent / "imported_langs.json").read_text(encoding="utf-8"))[code]
    a = re.escape(info["alphabet"])
    pat = re.compile(f"^[{a}]+(['’-][{a}]+)*$")
    d = None
    if info["hunspell"]:
        for e in ("dic", "aff"): fetch(LO.format(p=info["hunspell"], e=e), cache / f"{code}_hun.{e}")
        try: d = Dictionary.from_files(str(cache / f"{code}_hun"))
        except Exception as e: print(code, "Hunspell files not readable by spylls:", type(e).__name__, flush=True)
    tat, english = set(), set()
    if not d:
        t = fetch(f"https://downloads.tatoeba.org/exports/per_language/{info['tatoeba']}/{info['tatoeba']}_sentences.tsv.bz2",
                  cache / f"{info['tatoeba']}_sentences.tsv.bz2")
        with bz2.open(t, "rt", encoding="utf-8") as f:
            for line in f:
                p = line.rstrip("\n").split("\t")
                if len(p) >= 3: tat.update(re.findall(r"[^\W\d_]+", p[2].lower()))
        en = PACKS.parent.parent / "app/src/main/assets/dictionaries/en_words.txt"
        english = {l.split("\t")[0] for l in en.read_text(encoding="utf-8").splitlines()[:5000]}
    src = fetch(FW.format(c=code), cache / f"{code}_full.txt")
    rows, start = [], __import__("time").time()
    for n, line in enumerate(open(src, encoding="utf-8")):
        # Some Hunspell files are very slow to check: keep the most common words found in 15 minutes.
        if d and __import__("time").time() - start > 900: print(code, "time budget reached at line", n, flush=True); break
        p = line.split()
        if len(p) != 2 or not p[1].isdigit() or int(p[1]) < 3: continue
        w = p[0].lower() if info["cased"] else p[0]
        if not pat.match(w): continue
        if d:
            def accepted(x):
                try: return d.lookup(x) or d.lookup(x.capitalize())
                except Exception: return False
            ok = accepted(w) or ("-" in w and all(accepted(x) for x in w.split("-")))
        else:
            ok = w in tat or (int(p[1]) >= 8 and w not in english)
        if ok: rows.append((w, p[1]))
        if len(rows) >= 100_000: break
    (PACKS / f"{code}_words.txt").write_text("".join(f"{w}\t{c}\n" for w, c in rows), encoding="utf-8")
    print(f"{code}_words.txt", len(rows), "hunspell" if d else "tatoeba", flush=True)

if __name__ == "__main__":
    cache = Path(sys.argv[1] if len(sys.argv) > 1 else "/tmp/wordcache"); cache.mkdir(parents=True, exist_ok=True)
    only = sys.argv[2:]
    if only:
        for c in only: imported(c, cache)
    else:
        for c in LANGS: build(c, cache)
