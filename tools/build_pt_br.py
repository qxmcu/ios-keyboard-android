"""Rebuild the PT-BR supplement with Python 3.10+ and gh, then run tools/packs_index.py."""
from hashlib import sha256
from pathlib import Path
from subprocess import check_output
from unicodedata import normalize

ROOT = Path(__file__).resolve().parents[1]
BLOB = "e71762514497e3e4cffa20860824361244f6b013"
SHA256 = "fb48a626b2c275dbad24b3e63cbc7a521ba47fe04780c7f04242abbadc1130c1"


def main():
    data = check_output(["gh", "api", f"repos/gelocci/palavras-ptbr/git/blobs/{BLOB}",
                         "-H", "Accept: application/vnd.github.raw+json"])
    if sha256(data).hexdigest() != SHA256:
        raise ValueError("Unexpected ptbr.tsv digest")
    base = (ROOT / "packs/dictionaries/pt_words.txt").read_text(encoding="utf8")
    known = {row.split("\t")[0].lower() for row in base.splitlines()}
    extra = {}
    for line in data.decode("utf-8-sig").splitlines()[1:]:
        word, freq, level = line.split("\t")
        word = normalize("NFC", word.lower())
        if level != "correto" or not word.isalpha() or not 3 <= len(word) <= 32 or word in known:
            continue
        # Recognition and completion, not new high-priority substitutions. Keep
        # these below the original 50k conversational words (minimum count 144).
        extra.setdefault(word, 1 + int(freq) * 142 // 255)
    dest = ROOT / "packs-v2/dictionaries/pt_br_extra.txt"
    dest.write_text("".join(f"{word}\t{freq}\n" for word, freq in extra.items()),
                    encoding="utf8", newline="\n")
    print(f"PT-BR: {len(known)} base + {len(extra)} additional = {len(known)+len(extra)} words")


if __name__ == "__main__":
    main()
