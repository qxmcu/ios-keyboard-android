#!/usr/bin/env python3
"""
1.7.0: keyboard layouts and long-press letters for more languages, taken from HeliBoard
(https://github.com/Helium314/HeliBoard, GPL-3.0): its layouts/main files and
locale_key_texts (popup keys and extra keys). Writes
  app/src/main/java/org/iosclone/keyboard/layout/ImportedLayouts.kt  (rows, shift rows, long-press letters)
  tools/imported_langs.json                                          (alphabets, for the word lists)
and the generated entries of LanguageLayout.kt (between the IMPORTED markers).

    git clone --depth 1 https://github.com/Helium314/HeliBoard.git /tmp/hb
    python3 -I tools/import_heliboard.py /tmp/hb
"""
import json, re, sys, unicodedata
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OUT_KT = ROOT / "app/src/main/java/org/iosclone/keyboard/layout/ImportedLayouts.kt"
ENUM_KT = ROOT / "app/src/main/java/org/iosclone/keyboard/layout/LanguageLayout.kt"
OUT_JSON = ROOT / "tools/imported_langs.json"

# code: (enum name, display name, locale, HeliBoard layout, HeliBoard key texts, Hunspell path, Tatoeba code)
LANGS = {
    "af": ("AFRIKAANS", "Afrikaans", "af_ZA", "qwerty", "af", "af_ZA/af_ZA", "afr"),
    "bg": ("BULGARIAN", "Bulgarian (Български)", "bg_BG", "bulgarian", "bg", "bg_BG/bg_BG", "bul"),
    "bn": ("BENGALI", "Bengali (বাংলা)", "bn_BD", "bengali_inscript", "bn-IN", "bn_BD/bn_BD", "ben"),
    "ca": ("CATALAN", "Catalan (Català)", "ca_ES", "qwerty", "ca", "ca/dictionaries/ca", "cat"),
    "cs": ("CZECH", "Czech (Čeština)", "cs_CZ", "qwertz", "cs", "cs_CZ/cs_CZ", "ces"),
    "el": ("GREEK", "Greek (Ελληνικά)", "el_GR", "greek", "el", "el_GR/el_GR", "ell"),
    "eo": ("ESPERANTO", "Esperanto", "eo", "esperanto", "eo", "eo/eo", "epo"),
    "et": ("ESTONIAN", "Estonian (Eesti)", "et_EE", "qwerty", "et", "et_EE/et_EE", "est"),
    "eu": ("BASQUE", "Basque (Euskara)", "eu_ES", "qwerty", "eu", None, "eus"),
    "fi": ("FINNISH", "Finnish (Suomi)", "fi_FI", "qwerty", "fi", None, "fin"),
    "gl": ("GALICIAN", "Galician (Galego)", "gl_ES", "qwerty", "gl", "gl/gl_ES", "glg"),
    "he": ("HEBREW", "Hebrew (עברית)", "he_IL", "hebrew", "iw", "he_IL/he_IL", "heb"),
    "hr": ("CROATIAN", "Croatian (Hrvatski)", "hr_HR", "qwertz", "hr", "hr_HR/hr_HR", "hrv"),
    "hu": ("HUNGARIAN", "Hungarian (Magyar)", "hu_HU", "qwertz", "hu", "hu_HU/hu_HU", "hun"),
    "hy": ("ARMENIAN", "Armenian (Հայերեն)", "hy_AM", "armenian_phonetic", "hy", None, "hye"),
    "is": ("ICELANDIC", "Icelandic (Íslenska)", "is_IS", "qwerty", "is", "is/is", "isl"),
    "ka": ("GEORGIAN", "Georgian (ქართული)", "ka_GE", "georgian", "ka", None, "kat"),
    "kk": ("KAZAKH", "Kazakh (Қазақ)", "kk_KZ", "russian", "kk", None, "kaz"),
    "lt": ("LITHUANIAN", "Lithuanian (Lietuvių)", "lt_LT", "qwerty", "lt", "lt_LT/lt", "lit"),
    "lv": ("LATVIAN", "Latvian (Latviešu)", "lv_LV", "qwerty", "lv", "lv_LV/lv_LV", "lvs"),
    "mk": ("MACEDONIAN", "Macedonian (Македонски)", "mk_MK", "macedonian", "mk", None, "mkd"),
    "ml": ("MALAYALAM", "Malayalam (മലയാളം)", "ml_IN", "malayalam", "ml", None, "mal"),
    "ms": ("MALAY", "Malay (Bahasa Melayu)", "ms_MY", "qwerty", None, None, "zsm"),
    "ro": ("ROMANIAN", "Romanian (Română)", "ro_RO", "qwerty", "ro", "ro/ro_RO", "ron"),
    "si": ("SINHALA", "Sinhala (සිංහල)", "si_LK", "sinhala", "si", "si_LK/si_LK", "sin"),
    "sk": ("SLOVAK", "Slovak (Slovenčina)", "sk_SK", "qwerty", "sk", "sk_SK/sk_SK", "slk"),
    "sl": ("SLOVENIAN", "Slovenian (Slovenščina)", "sl_SI", "qwerty", "sl", "sl_SI/sl_SI", "slv"),
    "sr": ("SERBIAN", "Serbian (Srpski)", "sr_Latn_RS", "qwertz", "sr-Latn", "sr/sr-Latn", "srp"),
    "ta": ("TAMIL", "Tamil (தமிழ்)", "ta_IN", "tamil", "ta", "ta_IN/ta_IN", "tam"),
    "te": ("TELUGU", "Telugu (తెలుగు)", "te_IN", "telugu", "te", "te_IN/te_IN", "tel"),
    "tl": ("TAGALOG", "Tagalog", "tl_PH", "qwerty", "tl", None, "tgl"),
    "ur": ("URDU", "Urdu (اردو)", "ur_PK", "urdu", "ur", None, "urd"),
}

def label_of(k):
    """The text a HeliBoard key types (None for function keys)."""
    if not isinstance(k, dict): return None
    if k.get("$") in ("shift_state_selector", "variation_selector", "layout_direction_selector"):
        return label_of(k.get("default") or k.get("ltr"))
    if k.get("type") not in (None, "normal", "character", "placeholder"): return None
    lab = k.get("label")
    return lab if isinstance(lab, str) and lab and not lab.startswith("!") else None

def shifted_of(k):
    if isinstance(k, dict) and k.get("$") == "shift_state_selector":
        s = k.get("manualOrLocked") or k.get("shiftedManual") or k.get("shifted")
        return label_of(s) if s else None
    return None

def popups_of(k):
    if not isinstance(k, dict): return []
    if k.get("$"): k = k.get("default") or {}
    p = k.get("popup") or {}
    out = []
    for grp in ("relevant", "main"):
        v = p.get(grp)
        for x in (v if isinstance(v, list) else [v] if v else []):
            l = label_of(x)
            if l: out.append(l)
    return out

def read_layout(hb, name):
    base = hb / "app/src/main/assets/layouts/main"
    rows, shifted, pops = [], [], {}
    j = base / f"{name}.json"
    if j.exists():
        for r in json.loads(j.read_text(encoding="utf-8")):
            row, srow = [], []
            for k in r:
                l = label_of(k)
                if l is None: continue
                row.append(l); srow.append(shifted_of(k))
                if popups_of(k): pops.setdefault(l, []).extend(popups_of(k))
            rows.append(row); shifted.append(srow)
    else:
        for block in (base / f"{name}.txt").read_text(encoding="utf-8").strip().split("\n\n"):
            row = []
            for line in block.splitlines():
                p = line.split()
                if not p or p[0].startswith("$"): continue
                row.append(p[0])
                if len(p) > 1: pops.setdefault(p[0], []).extend(p[1:])
            rows.append(row); shifted.append([None] * len(row))
    return rows, shifted, pops

def read_texts(hb, name):
    pops, extra = {}, []
    if not name: return pops, extra
    f = hb / f"app/src/main/assets/locale_key_texts/{name}.txt"
    section = None
    for line in f.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line: continue
        if line.startswith("["): section = line; continue
        p = line.split()
        if section == "[popup_keys]": pops.setdefault(p[0], []).extend(p[1:])
        elif section == "[extra_keys]": extra.append((int(p[0].rstrip(":")), p[1], p[2:]))
    return pops, extra

# Letters NFC always takes apart: one key all the same.
WHOLE = {"\u09a1\u09bc": "\u09dc", "\u09a2\u09bc": "\u09dd", "\u09af\u09bc": "\u09df"}
# Long-press letters HeliBoard types some other way (Sinhala's vowels from their parts), and Kazakh's own row.
POPUPS = {
    "si": {"අ": "ආඇඈ", "උ": "ඌ", "එ": "ඒඓ", "ඔ": "ඕඖ", "ෙ": "ේොෝෛෞ", "ි": "ී", "ැ": "ෑ", "ු": "ූ"},
    "ml": {"ോ": "ൌ"}, "bn": {"য": "য়".replace("\u09af\u09bc", "\u09df")},
}

def single(s):
    """Our keys hold one character (Latin letters by code point after NFC)."""
    s = unicodedata.normalize("NFC", s)
    s = WHOLE.get(s, s)
    return s if len(s) == 1 else None

def kstr(s): return json.dumps(s, ensure_ascii=False).replace("$", "\\$")
def kchar(c): return "'" + {"'": "\\'", "\\": "\\\\"}.get(c, c) + "'"

def main(hb):
    hb = Path(hb)
    specs, info, dropped = [], {}, {}
    for code, (enum, disp, loc, layout, texts, hun, tat) in LANGS.items():
        rows, shifted, pops = read_layout(hb, layout)
        tpops, extra = read_texts(hb, texts)
        for k, v in tpops.items(): pops.setdefault(k, []).extend(v)
        for k, v in POPUPS.get(code, {}).items(): pops.setdefault(k, []).extend(v)
        if code == "kk":
            pops["э"] = [x for x in pops["э"] if x != "һ"]; pops["х"].insert(0, "һ")
        rows = [r[:] for r in rows]; shifted = [s[:] for s in shifted]
        for (ri, key, more) in extra:
            rows[ri - 1].append(key); shifted[ri - 1].append(None)
            if more: pops.setdefault(key, []).extend(more)
        out_rows, out_shift, drop = [], [], []
        layer = any(s for sr in shifted for s in sr)
        for r, sr in zip(rows, shifted):
            a, b = "", ""
            for k, s in zip(r, sr):
                c = single(k)
                if c is None or not (c.isalpha() or unicodedata.category(c).startswith("M")):
                    drop.append(k); continue
                a += c
                sc = single(s) if s else None
                # Only a shift layer in the same script ("Q" on Georgian's shift layer is not one).
                b += sc if sc and sc.lower() != c and not ("a" <= sc.lower() <= "z" and not ("a" <= c <= "z")) else c
            out_rows.append(a); out_shift.append(b)
        # Kazakh: its own letters get a row at the top, like iOS (Compact in the Layout Editor puts them on hold).
        if code == "kk": out_rows.insert(0, "әіңғүұқөһ"); out_shift.insert(0, "әіңғүұқөһ")
        letters = "".join(out_rows)
        # Georgian Mtavruli capitals exist in Unicode but are not typed: Shift gives the other letters.
        cased = any(c.lower() != c.upper() for c in letters) and "GEORGIAN" not in unicodedata.name(letters[0])
        if not layer or out_shift == out_rows or cased: out_shift = None
        popm = {}
        for k, v in pops.items():
            c = single(k)
            if c is None: continue
            vs = [x for x in dict.fromkeys(single(x) for x in v) if x and x != c]
            if vs: popm[c] = vs
        alphabet = "".join(sorted(set(letters + "".join("".join(v) for v in popm.values())
                                       ).union(c for c in letters)))
        alphabet = "".join(c for c in alphabet if c.isalpha() or unicodedata.category(c).startswith("M"))
        latin = all("LATIN" in unicodedata.name(c, "") for c in letters if c.isalpha())
        script = None if latin else unicodedata.name(letters[0]).split()[0]
        info[code] = {"enum": enum, "alphabet": alphabet.lower() if cased else alphabet, "hunspell": hun,
                      "tatoeba": tat, "cased": cased, "latin": latin}
        specs.append((enum, out_rows, out_shift, popm, cased, latin, script, code))
        if drop: dropped[code] = drop
    # Kotlin
    lines = ["package org.iosclone.keyboard.layout", "",
             "// Generated by tools/import_heliboard.py from HeliBoard (GPL-3.0); do not edit by hand.", "",
             "/** Rows, Shift rows and long-press letters of the keyboards imported from HeliBoard (1.7.0). */",
             "object ImportedLayouts {",
             "    class Spec(val code: String, val rows: List<String>, val shifted: List<String>?, val popups: Map<Char, List<String>>,",
             "               val cased: Boolean, val latin: Boolean, val rtl: Boolean)", "",
             "    val specs: Map<LanguageLayout, Spec> = mapOf("]
    for enum, rows, shifted, popm, cased, latin, script, code in specs:
        pm = ", ".join(f"{kchar(k)} to listOf({', '.join(kstr(x) for x in v)})" for k, v in popm.items())
        rtl = script in ("HEBREW", "ARABIC")
        sh = f"listOf({', '.join(kstr(r) for r in shifted)})" if shifted else "null"
        lines.append(f"        LanguageLayout.{enum} to Spec({kstr(code)}, listOf({', '.join(kstr(r) for r in rows)}), {sh},")
        lines.append(f"            mapOf({pm}), cased = {str(cased).lower()}, latin = {str(latin).lower()}, rtl = {str(rtl).lower()}),")
    lines[-1] = lines[-1].rstrip(",")
    lines += ["    )", "}", ""]
    OUT_KT.write_text("\n".join(lines), encoding="utf-8")
    # Enum entries
    src = ENUM_KT.read_text(encoding="utf-8")
    entries = "\n".join(f"    {e}({kstr(LANGS[c][1])}, {kstr(LANGS[c][2])})," for e, *_, c in specs)
    src = re.sub(r"(    // IMPORTED-BEGIN[^\n]*\n).*?(    // IMPORTED-END)", lambda m: m.group(1) + entries + "\n" + m.group(2), src, flags=re.S)
    ENUM_KT.write_text(src, encoding="utf-8")
    OUT_JSON.write_text(json.dumps(info, ensure_ascii=False, indent=1), encoding="utf-8")
    for code, (enum, rows, shifted, popm, *_ ) in zip(LANGS, specs):
        print(code, [len(r) for r in rows], "shift" if shifted else "", len(popm), "pops", "dropped:", " ".join(dropped.get(code, [])))

if __name__ == "__main__":
    main(sys.argv[1])
