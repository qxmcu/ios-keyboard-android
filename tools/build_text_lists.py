#!/usr/bin/env python3
"""
1.7.1: bigger word lists and next-word data for the languages Tatoeba and the subtitle word counts
have little of, plus Hindi and Thai (new). Words are counted in

  sub/<code>.gz   OPUS OpenSubtitles 2018 (https://opus.nlpl.eu, http://www.opensubtitles.org)
  web/<code>.gz   OPUS NLLB (web sentences, ODC-BY / CC0), the first part of the file
  Tatoeba         (CC BY 2.0 FR); the held-out sentences (id % 50 == 0) are never counted,
                  nor every 997th subtitle line and 2003rd web line where Tatoeba has too few

and kept when the language's Hunspell dictionary knows them, or, without one, when they are common.
Every word of the list before stays. Needs the `hunspell` program.

    python3 -I tools/build_text_lists.py <data folder> <code> [more codes]

The data folder has web/, sub/, tato/<code>.bz2 (Tatoeba sentences), lex/<code>.dic + .aff, and for
Thai lex/words_th.txt, tnc_freq.txt and ttc_freq.txt (PyThaiNLP, CC0).
"""
import bz2, collections, json, math, os, re, subprocess, sys, zlib
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PACKS = ROOT / "packs-v2" / "dictionaries"
HELD = ROOT / "app/src/test/resources/pred"
INFO = json.loads((ROOT / "tools/imported_langs.json").read_text(encoding="utf-8"))
J = "\u200c\u200d"
# Letters of each language as they are written, whatever the keyboard needs to type them.
LETTERS = {
    "hi": "\\u0901-\\u0903\\u0905-\\u090b\\u090d\\u090f-\\u0911\\u0913-\\u0939\\u093c\\u093e-\\u0943\\u0945\\u0947-\\u0949\\u094b-\\u094d" + J,
    "bn": "\\u0981-\\u0983\\u0985-\\u098b\\u098f\\u0990\\u0993-\\u09b9\\u09bc\\u09be-\\u09c3\\u09c7\\u09c8\\u09cb-\\u09ce" + J,
    "th": "ก-ฮะ-ฺเ-์",
    "si": "ං-ෆ්-ෳ" + J, "ta": "ஃ-ஹா-்ௐ", "te": "ఁ-హా-్ౠ" + J, "ml": "ം-ഹാ-്ൗൺ-ൿ" + J, "ka": "ა-ჰ", "hy": "ա-և",
    "ur": "ء-غف-ٓٔٹپچڈڑژکگںھہۂۃیےۓٰ", "ar": "ء-غف-ي", "el": "α-ωΐάέήίΰϊϋόύώ", "ko": "가-힣",
    "vi": "a-zà-ỹăđơư", "af": "a-zàáâäèéêëìíîïòóôöùúûüý", "tl": "a-zñ",
    "kk": "а-яёәіңғүұқөһ",
    # 1.7.2
    "az": "a-zçəğıöşü", "be": "а-яёіў", "bs": "a-zčćđšž", "sq": "a-zçë", "cy": "a-zâêîôûŵŷäëïöüáéíóúàèìòùẁẃẅ",
    "ga": "a-záéíóú", "gd": "a-zàèìòùáéó", "lb": "a-zäëéöüèêôûâîïàç", "mt": "a-zċġħżàèìòùî", "oc": "a-zàáçèéíïòóúü",
    "mn": "а-яёөү", "ky": "а-яёңөү", "tg": "а-яёғӣқӯҳҷ", "tt": "а-яёәөүҗңһ", "uz": "a-z",
    "ug": "ئابپتجچخدرزژسشغفقكگڭلمنھوۇۆۈۋېىيە", "ps": "ء-غف-يپټځڅچډړژږښکګڼیېۍ", "sd": "ء-غف-يٺٻٽٿپڀڃڄچڇڊڌڍڏڙڦکڪگڳڱںڻھ۾",
    "gu": "ઁ-ઃઅ-હ઼ા-્ૐ", "mr": "ऀ-ःअ-ह़ा-्ॅ" + J, "ne": "ऀ-ःअ-ह़ा-्" + J, "pa": "ਁ-ਃਅ-ਹ਼ਾ-੍ੜੰੱੲੳ",
    "or": "ଁ-ଃଅ-ହ଼ା-୍ୟୱ" + J, "as": "ঁ-ঃঅ-হ়া-্ৎৰৱ" + J, "kn": "ಂ-ಃಅ-ಹ಼ಾ-್ೞ" + J,
    "km": "ក-ឳា-្ៗ", "lo": "ກ-ຮະ-ໍໜໝຯ", "my": "က-အဣ-ူေ-္်-ဿ၌-၏", "am": "ሀ-ፚ", "ti": "ሀ-ፚ",
    "sw": "a-z", "ha": "a-zɓɗƙƴ", "ig": "a-zịọụẹṅàáèéìíòóùúńǹ\u0300\u0301", "yo": "a-zẹọṣàáèéìíòóùúńǹ\u0300\u0301", "so": "a-z", "om": "a-z",
    "rw": "a-z", "mg": "a-zôàâñìòé", "ny": "a-zŵ", "sn": "a-z", "st": "a-zšô", "tn": "a-zšôê", "ts": "a-zṅ", "xh": "a-z", "zu": "a-z",
    "jv": "a-zéèêå", "su": "a-zé", "ceb": "a-zñ", "ht": "a-zèòàéùó", "mi": "a-zāēīōū", "sm": "a-zāēīōū",
}
NEW = set("az be bs sq cy ga gd lb mt oc mn ky tg tt uz ug ps sd gu mr ne pa or as kn km lo my am ti sw ha ig yo so om rw mg ny sn st tn ts xh zu jv su ceb ht mi sm".split())
# Written without spaces between words. Word lists: PyThaiNLP (Thai), ICU's laodict / khmerdict / burmesedict.
NAMES = {"tom", "tomek", "tomas", "toms", "tomi", "mary", "том", "мэри", "توم", "تام", "ٹام", "ټام", "ٽام", "ტომი", "டாம்", "டாமின்", "టామ్", "utom", "utomu", "burj", "tomu"}
NAME = re.compile("^(ટોમ|टॉम|टम|ਟੋਮ|ਟੌਮ|টম|ଟମ|ಟಾಮ್|ថម|ທອມ|ቶም|ທ້າວທອມ|томну|томду|томның|томнуң|томдын)")
PROBE = {"the", "which", "with", "that", "this", "from", "would", "their", "about", "there"}
SPACELESS = {"th": "words_th.txt", "lo": "laodict.txt", "km": "khmerdict.txt", "my": "burmesedict.txt"}
MARKS = re.compile("[՛՜՞]")
ENGLISH = set()
FORMS = {"hy", "ka", "te", "ta", "si", "kk"} | NEW

# Lines in something else: Burmese in the old Zawgyi font (the same characters in another order), Yoruba
# through a broken character set, Uzbek among the Tajik and Kyrgyz.
OTHER = {
    "my": re.compile("[\u1033\u1034\u1060-\u1097]|(?:^|[\\s။၊])[\u1031\u103b\u103c]|\u1039(?![\u1000-\u1021])|\u1031\u103b|\u1005\u103a\u102d"),
    "yo": re.compile("[ðñåëîêâäæþõãïöôûüÿ¿¡]"),
    "tg": re.compile("[ўңөү]|\\b(билан|учун|эди|эмас|лекин|керак|яшаш|мумкин эмас|\\w+лари|\\w+лар|\\w+нинг)\\b"),
    "ky": re.compile("[ўқғҳ]"),
}

def clean(code, s):
    s = s.lower().replace("’", "'")
    if code in OTHER and OTHER[code].search(s): return ""
    if code == "hy": s = MARKS.sub("", s).replace("եւ", "և")
    if code == "ur": s = s.replace("ي", "ی").replace("ك", "ک").replace("ى", "ی").replace("ه", "ہ").replace("إ", "ا").replace("ة", "ۃ")
    if code == "ml":   # chillu letters: the old spelling with a joiner -> the letter itself
        for a, b in zip("നണരലള", "ൻൺർൽൾ"): s = s.replace(a + "്\u200d", b)
    if code in ("uz", "mt", "sm", "ga", "gd", "cy", "oc", "ht", "lb"): s = s.replace("ʻ", "'").replace("‘", "'").replace("ʼ", "'").replace("`", "'")
    if code == "az": s = s.replace("i\u0307", "i")
    if code == "ps": s = s.replace("ي", "ي").replace("ك", "ک").replace("گ", "ګ")
    if code == "ug": s = s.replace("ی", "ى").replace("ک", "ك").replace("ه", "ھ")
    if code == "sd": s = s.replace("ی", "ي").replace("ہ", "ه").replace("ى", "ي")
    if code == "my": s = s.replace("\u200b", "")
    if code == "km": s = s.replace("\u200b", "").replace("ឤ", "អា").replace("ឣ", "អ")
    if code in NEW:
        import unicodedata
        s = unicodedata.normalize("NFC", s)
        for a, b in (("ਖ਼", "ਖ਼"),): s = s.replace(a, b)
    if code in ("vi", "bn", "hi", "si", "ta", "ml", "ur"):
        import unicodedata
        s = unicodedata.normalize("NFC", s)
    return s

def tokenizer(code):
    if code == "th": return thai_tokenizer
    if code in SPACELESS: return run_tokenizer(code)
    a = LETTERS[code]
    pat = re.compile(f"[{a}]+(?:['-][{a}]+)*" if code in ("af", "tl", "vi") or code in NEW and a.startswith("a-z") else f"[{a}]+")
    # A sentence is cut where something else stands between two words (digits, another script).
    # Joiners only mean something after a vowel killer ("ශ්‍රී"); elsewhere they are typing accidents.
    stray = re.compile(f"(?<![\u0dca\u094d\u09cd\u0c4d\u0d4d{J}])[{J}]+|(?<=[{J}])[{J}]+")
    def tokens(s): return [t for t in (x.strip(J) for x in pat.findall(stray.sub("", s))) if t]
    return tokens

# --- Thai: no spaces between words, so they are found first -----------------------
THAI = {}
def thai_load(folder):
    n = collections.Counter()
    for f in ("tnc_freq.txt", "ttc_freq.txt"):
        for line in open(folder / "lex" / f, encoding="utf-8"):
            p = line.rstrip("\n").split("\t")
            if len(p) == 2 and p[1].isdigit(): n[p[0]] += int(p[1])
    good = re.compile("^[ก-ฮเ-ไ][ก-ฮะ-ฺเ-์]*$"); words = {}
    for line in open(folder / "lex" / "words_th.txt", encoding="utf-8"):
        w = line.strip()
        if good.match(w) and (len(w) > 1 or w == "ณ"): words[w] = n[w] + 1
    for w, c in n.items():
        if good.match(w) and len(w) > 1 and c > 200: words.setdefault(w, c)
    t = math.log(sum(words.values()))
    THAI.update({w: t - math.log(c) for w, c in words.items()})

def thai_tokenizer(s):
    out = []
    for run in re.findall("[ก-ฺเ-๎]+", s):
        n = len(run); best = [0.0] + [1e9] * n; back = [0] * (n + 1)
        for i in range(n):
            if best[i] >= 1e9: continue
            for j in range(i + 1, min(n, i + 20) + 1):
                c = THAI.get(run[i:j])
                if c is None:
                    if j > i + 1: continue
                    c = 25
                if best[i] + c < best[j]: best[j] = best[i] + c; back[j] = i
        ws = []; j = n
        while j: ws.append(run[back[j]:j]); j = back[j]
        out += [w for w in ws[::-1] if len(w) > 1 or w == "ณ"]
    return out

# --- Lao, Khmer, Burmese: the same, but their word lists have no counts. The first pass takes the
# fewest words, the second the most common ones of the first.
def run_load(folder, code, sample):
    good = re.compile(f"^[{LETTERS[code]}]+$"); words = set()
    for line in open(folder / "lex" / SPACELESS[code], encoding="utf-8-sig"):
        w = clean(code, line.split("#")[0].split("\t")[0].strip())
        if good.match(w) and len(w) > 1: words.add(w)
    THAI.clear(); THAI.update({w: 10.0 for w in words}); tok = run_tokenizer(code)
    for _ in range(3):
        n = collections.Counter()
        for s in sample: n.update(tok(clean(code, s)))
        t = math.log(sum(n.values()) + len(words)); THAI.update({w: t - math.log(n[w] + 0.3) for w in words})

def run_tokenizer(code):
    pat = re.compile(f"[{LETTERS[code]}]+"); marks = MARK_OF[code]
    def tokens(s):
        out = []
        for run in pat.findall(s):
            n = len(run); best = [0.0] + [1e9] * n; back = [0] * (n + 1)
            for i in range(n):
                if best[i] >= 1e9: continue
                for j in range(i + 1, min(n, i + 24) + 1):
                    c = THAI.get(run[i:j])
                    if c is None:
                        if j > i + 1: continue
                        c = 25
                    # A word never starts with a vowel sign or leaves one behind.
                    if j < n and (run[j] in marks or run[j - 1] in "\u17d2\u1039"): c += 30
                    if best[i] + c < best[j]: best[j] = best[i] + c; back[j] = i
            ws = []; j = n
            while j: ws.append(run[back[j]:j]); j = back[j]
            out += [w for w in ws[::-1] if len(w) > 1]
        return out
    return tokens
MARK_OF = {"lo": set("ະັາຳິີຶືຸູົຼຽ່້໊໋໌ໍ"), "km": {chr(c) for c in range(0x17b6, 0x17d4)}, "my": {chr(c) for c in range(0x102b, 0x103f)}}

def lines(path):
    if not path.exists(): return
    d = zlib.decompressobj(31); rest = b""
    with open(path, "rb") as f:
        while block := f.read(1 << 20):
            parts = (rest + d.decompress(block)).split(b"\n"); rest = parts.pop()
            for x in parts: yield x.decode("utf-8", "ignore")

def old(code, what):
    for base in (PACKS, ROOT / "packs" / "dictionaries"):
        f = base / f"{code}_{what}.txt"
        if f.exists(): return f.read_text(encoding="utf-8").splitlines()
    return []

def spelled(folder, code, words):
    """The words Hunspell accepts, as they are or with a capital; None without a dictionary."""
    dic = folder / "lex" / f"{code}.dic"
    if not dic.exists(): return None
    def bad(ws):
        r = subprocess.run(["hunspell", "-l", "-i", "UTF-8", "-d", str(dic)[:-4]], input="\n".join(ws) + "\n", capture_output=True, text=True)
        if r.returncode: raise SystemExit(r.stderr)
        return set(r.stdout.split("\n"))
    b = bad(words); caps = [w.capitalize() for w in b if w and w.capitalize() != w]
    b2 = bad(caps) if caps else set()
    return {w for w in words if w not in b or (w.capitalize() != w and w.capitalize() not in b2)}

EN = {}
def strays(one, code):
    """English words that are in the text only because some of its sentences are English."""
    if not LETTERS[code].startswith("a-z"): return set()
    n = sum(one.values()); total = sum(EN.values())
    # How much of the text is English: judged by common words no other language here has.
    probe = sorted(PROBE)
    e = sorted((one[w] / n) / (EN[w] / total) for w in probe)[len(probe) // 2]
    return {w for w, c in EN.items() if w in probe or one[w] / n < 6 * max(e, 1e-5) * c / total + 2e-6 and len(w) > 1}

def plausible(code, w):
    if len(w) > 28 or LETTERS[code].startswith("a-z") and w in PROBE or re.search(r"(.)\1\1", w): return False
    if LETTERS[code].startswith("a-z"): return not re.search(r"^(www|http|com$)", w)
    return True

def build(folder, code):
    tokens = tokenizer(code)
    if code == "th": thai_load(folder)
    elif code in SPACELESS:
        import itertools
        run_load(folder, code, list(itertools.islice(lines(folder / "web" / f"{code}.gz"), 0, 600_000, 60)))
    held, held_set, tat = [], set(), []
    f = folder / "tato" / f"{code}.bz2"
    if f.exists():
        for line in bz2.open(f, "rt", encoding="utf-8"):
            p = line.rstrip("\n").split("\t")
            if len(p) < 3 or not p[0].isdigit(): continue
            t = tokens(clean(code, p[2]))
            if int(p[0]) % 50 == 0: held_set.add(" ".join(t)); held.append(t)
            else: tat.append(t)
    few = sum(3 <= len(t) <= 14 for t in held) < 60
    one = collections.Counter(); two = collections.Counter(); three = collections.Counter(); start = collections.Counter()
    seen = collections.Counter()
    def add(t, w, whole):
        if not t or len(t) > 40 or " ".join(t) in held_set: return
        for x in (t if whole else t[1:]): one[x] += w
        seen.update(set(t))
        if whole: start[t[0]] += w; two[("<s>", t[0])] += w
        for a, b in zip(t, t[1:]): two[(a, b)] += w
        if whole and len(t) > 1: three[("<s>", t[0], t[1])] += w
        for a, b, c in zip(t, t[1:], t[2:]): three[(a, b, c)] += w
    def trim():
        if len(three) > 6_000_000:
            for k in [k for k, v in three.items() if v <= 3]: del three[k]
        if len(two) > 5_000_000:
            for k in [k for k, v in two.items() if v <= 1]: del two[k]
    # Everyday sentences count more than web text.
    for t in tat: add(t, 6, True)
    last = ""
    for i, s in enumerate(lines(folder / "sub" / f"{code}.gz")):
        if few and i % 997 == 0:
            t = tokens(clean(code, s.lstrip("- "))); held.append(t); held_set.add(" ".join(t))
        if s != last: add(tokens(clean(code, s.lstrip("- "))), 3, True)
        last = s
        if i % 200_000 == 0: trim()
        if i > 3_500_000: break
    n_sub = sum(one.values())
    for i, s in enumerate(lines(folder / "web" / f"{code}.gz")):
        if few and i % 2003 == 0 and len(held) < 700 and 12 < len(s) < 90:
            t = tokens(clean(code, s))
            if 3 <= len(t) <= 14: held.append(t); held_set.add(" ".join(t)); continue
        # The file is in alphabetical order, so its first words say nothing.
        if len(s) < 300: add(tokens(clean(code, s)), 1, False)
        if i % 200_000 == 0: trim()
        if i > 1_500_000: break
    # --- the words
    before = {}
    for l in [] if code in NEW else old(code, "words"):
        p = l.split("\t")
        if len(p) > 1 and p[1].isdigit(): before[clean(code, p[0])] = int(p[1])
    if code == "ml":   # words the old list has with the joiner cut off
        for a, b in zip("നണരലള", "ൻൺർൽൾ"):
            for w in [w for w in before if w.endswith(a + "്") and one[w[:-2] + b] > one[w]]: del before[w]
    common = [w for w, c in one.most_common(400_000) if c >= 3 and seen[w] >= 2 and (len(w) > 1 or w in before or code in ("vi", "th", "ur", "ka", "hy", "el"))]
    ok = spelled(folder, code, common)
    if code in SPACELESS: ok = set(THAI)
    if ok is not None and len(ok) < 0.35 * len(common) and code in NEW and code not in SPACELESS: print(f"{code}: Hunspell knows {len(ok)} of {len(common)}")
    most = 100_000 if ok is not None else 60_000
    if code in NEW:
        most = 80_000; ENGLISH.clear(); ENGLISH.update(strays(one, code))
        common = [w for w in common if plausible(code, w)]
    if code in ("ar", "el"): most = 140_000
    need = 3 if ok is not None else 12
    picked = {}
    for w in common:
        # Hunspell doesn't know all the forms of these languages: common ones stay too.
        if w in before or code in FORMS and one[w] >= 10 and w not in ENGLISH or (w in ok if ok is not None else one[w] >= need and w not in ENGLISH): picked[w] = one[w]
        if len(picked) >= most: break
    scale = sum(one.values()) / max(1, sum(before.values()))
    for w, c in before.items(): picked[w] = max(picked.get(w, 0), round(c * scale) if w not in one else 0, 1)
    rows = sorted(picked.items(), key=lambda x: (-x[1], x[0]))
    (PACKS / f"{code}_words.txt").write_text("".join(f"{w}\t{c}\n" for w, c in rows), encoding="utf-8")
    # --- what comes next
    vocab = {w for w, _ in rows}; top = {w for w, _ in rows[:60_000]}
    after = collections.defaultdict(list)
    for (a, b), c in two.items():
        if (a == "<s>" or a in top) and b in vocab and c >= 3: after[a].append((c, b))
    pairs = sorted(after, key=lambda a: -one[a] if a != "<s>" else -1e12)[:16_000 if code in NEW else 24_000]
    n = collections.Counter()
    for (a, b, _), c in three.items(): n[(a, b)] += c
    out = []
    def share(x): return f"{x[1]}:{max(1, round(x[0] * 10000))}"
    if code in NEW and sum(start.values()) < 900:
        # Too few everyday sentences to know how one starts: the commonest words.
        start = collections.Counter(); after["<s>"] = [(one[w], w) for w, _ in rows[:60] if len(w) > 1][:7]
        start["<s>"] = sum(one.values())
        if "<s>" not in pairs: pairs.append("<s>")
    for a in pairs:
        t = sum(start.values()) if a == "<s>" else one[a]
        best = [(c / t, b) for c, b in sorted(after[a], key=lambda x: (-x[0], x[1]))[:7]]
        best = [(min(p, 1), b) for p, b in best if p >= 0.006]
        if best: out.append((a, " ".join(map(share, best))))
    tri = collections.defaultdict(list)
    keep = {k for k, c in n.most_common(20_000 if code in NEW else 30_000) if c >= 12}
    for (a, b, c), k in three.items():
        if (a, b) in keep and c in vocab and k >= 4: tri[(a, b)].append((k, c))
    for (a, b), xs in tri.items():
        best = [(k / n[(a, b)], c) for k, c in sorted(xs, key=lambda x: (-x[0], x[1]))[:3]]
        best = [(p, c) for p, c in best if p >= 0.05]
        if best: out.append((f"{a} {b}", " ".join(map(share, best))))
    if code in ("ar", "el"):   # plenty of Tatoeba sentences: the smaller tools/build_ngrams_multi.py data predicts as well
        print(f"{code}: words only"); return
    out.sort()
    # Tatoeba's stock names ("Tom") are no way to start a sentence.
    out = [(a, b) for a, b in ((a, " ".join(x for x in b.split(" ") if x.rsplit(":", 1)[0] not in NAMES and not (code in NEW and NAME.match(x)))) for a, b in out) if b]
    (PACKS / f"{code}_ngrams.txt").write_text("".join(f"{a}\t{b}\n" for a, b in out), encoding="utf-8")
    if (few or not (HELD / f"{code}.txt").exists()) and held:
        good = [" ".join(t) for t in held if 3 <= len(t) <= 14 and all(x in vocab for x in t)][:300]
        (HELD / f"{code}.txt").write_text("\n".join(good) + "\n", encoding="utf-8")
    print(f"{code}: {len(before)} -> {len(rows)} words, {len(out)} contexts, {n_sub} everyday and {sum(one.values()) - n_sub} web words;"
          f" {os.path.getsize(PACKS / f'{code}_words.txt') / 1e6:.1f} + {os.path.getsize(PACKS / f'{code}_ngrams.txt') / 1e6:.1f} MB", flush=True)

if __name__ == "__main__":
    for l in (ROOT / "app/src/main/assets/dictionaries/en_words.txt").read_text(encoding="utf-8").splitlines()[:20_000]:
        a, b = l.split("\t")[:2]; EN[a] = int(b)
    ENGLISH |= {l.split("\t")[0] for l in (ROOT / "app/src/main/assets/dictionaries/en_words.txt").read_text(encoding="utf-8").splitlines()[:5000]}
    for c in sys.argv[2:]: build(Path(sys.argv[1]), c)
