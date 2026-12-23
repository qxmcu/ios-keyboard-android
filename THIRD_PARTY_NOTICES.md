# Third-party notices

## SymSpell
Spelling-correction algorithm (Symmetric Delete) ported to Kotlin in
`app/src/main/java/org/iosclone/keyboard/dictionary/SymSpellLexicon.kt`, and the
frequency word lists it ships with.
https://github.com/wolfgarbe/SymSpell — MIT License, Copyright (c) 2018 Wolf Garbe

```
Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## Vosk (offline dictation)
`com.alphacephei:vosk-android` — https://github.com/alphacep/vosk-api — Apache License 2.0.
Speech models are downloaded by the user from https://alphacephei.com/vosk/models
(Apache 2.0). JNA (`net.java.dev.jna`) — Apache License 2.0 / LGPL 2.1 dual licence.
`app/src/test/resources/audio/vosk_test.wav` is Vosk's sample recording (Apache 2.0).

## Word lists
- `assets/dictionaries/en_words.txt`, `en_glide.txt`, `en_ngrams.txt` combine:
  - the AOSP LatinIME English word list and next-word data (Apache License 2.0,
    © The Android Open Source Project), via OpenBoard / HeliBoard's aosp-dictionaries;
  - `tools/slang_en.txt` (modern / Gen Z words, written for this project);
  - SymSpell's
  `frequency_dictionary_en_82_765.txt` and `frequency_bigramdictionary_en_243_342.txt`,
  built from Google Books Ngram data (CC BY 3.0, https://creativecommons.org/licenses/by/3.0/)
  intersected with SCOWL (Spell Checker Oriented Word Lists, http://wordlist.aspell.net/);
  - word-pair and word-triple counts from the Tatoeba sentence collection
    (https://tatoeba.org, CC BY 2.0 FR, https://creativecommons.org/licenses/by/2.0/fr/).
    Only counts are shipped, not the sentences.
- `fr_words.txt`, `es_words.txt`: from SymSpell's `SymSpell.FrequencyDictionary`
  (fr-100k, es-100l), trimmed to 60,000 words.
- `de_words.txt`: German frequency list contributed in Coopsec161's fork.
- `it_words.txt`, `pt_words.txt`, `nl_words.txt`, `pl_words.txt`, `sv_words.txt`, `no_words.txt`,
  `da_words.txt`, `tr_words.txt`, `id_words.txt`: 50,000-word lists, and `ru_words.txt`, `uk_words.txt`, `ar_words.txt`
  (1.7.0, up to 100,000 words from the full counts, checked by Hunspell, see below): lists from
  [FrequencyWords](https://github.com/hermitdave/FrequencyWords) by Hermit Dave (word counts from
  OpenSubtitles 2018). Code MIT; the word lists are licensed
  [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/), and these trimmed copies are shared
  under the same licence.
- `vi_words.txt` (Vietnamese syllables) and `fa_words.txt` (Persian, with Arabic ي / ك written as Persian ی / ک):
  from FrequencyWords `vi_50k` and `fa_50k` (OpenSubtitles 2018, CC BY-SA 4.0), shared under the same licence.
  `vi_ngrams.txt` and `fa_ngrams.txt`: word-pair and word-triple counts from Tatoeba (CC BY 2.0 FR), counts only.
- `packs-v2/dictionaries/kk_words.txt` (1.7.0): Kazakh words from FrequencyWords `kk_full` (OpenSubtitles 2018, CC BY-SA 4.0) and the
  headwords and inflected forms of English Wiktionary's Kazakh entries via [kaikki.org](https://kaikki.org/dictionary/Kazakh/)
  (CC BY-SA 4.0), shared under the same licence; `kk_ngrams.txt`: next-word counts from Tatoeba (CC BY 2.0 FR), counts only.
  Rebuild with `tools/build_kazakh.py`.
- `packs/dictionaries/ko_words.txt` (1.7.0): 100,000 Korean words from FrequencyWords `ko_full` (OpenSubtitles 2018, CC BY-SA 4.0),
  shared under the same licence; `ko_ngrams.txt`: word-pair and word-triple counts from Tatoeba (CC BY 2.0 FR), counts only.
- `packs/dictionaries/{de,es,pt,fr,it}_case.txt` (1.7.0): German noun capitals and accented names, worked out from
  how words are written in Tatoeba sentences (CC BY 2.0 FR); only the word forms are kept. Rebuild with `tools/build_case_lists.py`.
  Rebuild with `python3 tools/build_ngrams_multi.py <cache dir> vi fa`.
- `pt_br_extra.txt`: [palavras-ptbr](https://github.com/gelocci/palavras-ptbr/tree/2e47282acf77fce64da939a401e51698a32f4a22)
  by Gerson Locci; [Leipzig Corpora Collection](https://wortschatz.uni-leipzig.de/en/download/Portuguese),
  Universität Leipzig (`por-br_newscrawl_2011_1M`, `por_news_2024_1M`), [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).
  D. Goldhahn, T. Eckart, U. Quasthoff, *Building Large Monolingual Dictionaries at the
  Leipzig Corpora Collection: From 100 to 200 Languages*, LREC 2012. `tools/build_pt_br.py`
  filters reviewed entries, lowercases, deduplicates and rescales their weights.

Rebuild with `python3 tools/build_dictionaries.py <SymSpell files dir> <main_en_US.combined> <eng_sentences.tsv> app/src/test/resources/messages_en.txt`
(Tatoeba's `eng_sentences.tsv` from https://downloads.tatoeba.org/exports/per_language/eng/; the last file is the prediction test set, kept out of the counts).

## Hunspell dictionaries (word checks)
`ru_words.txt`, `uk_words.txt` and `ar_words.txt` keep only FrequencyWords entries that these
LibreOffice Hunspell dictionaries accept (checked at build time with spylls, MIT; no dictionary text is included):
- Russian `ru_RU`, © 1997–2008 Alexander I. Lebedev, BSD-style licence.
- Ukrainian `uk_UA`, from the dict_uk project (https://github.com/brown-uk/dict_uk), Mozilla Public License 1.1.
- Arabic `ar`, from the Ayaspell project (http://ayaspell.sourceforge.net/), GPL / LGPL / MPL tri-licence.

## Typing model
The mashed-word scoring follows the spatial model of AOSP LatinIME (Apache License 2.0): each tap is a
Gaussian around its key, with costs for extra, doubled and skipped taps. The code here is our own.

## Japanese and Chinese conversion
- `ja_kana.txt` (reading → words): from [JMdict](https://www.edrdg.org/jmdict/j_jmdict.html) by the Electronic
  Dictionary Research and Development Group, used under the
  [EDRDG licence](https://www.edrdg.org/edrdg/licence.html) (CC BY-SA 4.0), ranked by JMdict's frequency tags.
- `zh_pinyin.txt` (pinyin → words): from [CC-CEDICT](https://cc-cedict.org/) (CC BY-SA 4.0), ranked with
  FrequencyWords zh_cn counts (CC BY-SA 4.0). Rebuild both with `python3 tools/build_cjk_basic.py`.
  (Kept for phones that still have these older downloads.)

## Japanese and Chinese sentences (1.7.1)
`packs-v2/dictionaries/ja_sentences.bin` and `zh_sentences.bin`, made by `tools/build_cjk.py`.

- Japanese: words, costs and the connection table of [Mozc](https://github.com/google/mozc)'s open-source dictionary, BSD 3-Clause:

```
Copyright 2010-2018, Google Inc.
All rights reserved.

Redistribution and use in source and binary forms, with or without
modification, are permitted provided that the following conditions are
met:

    * Redistributions of source code must retain the above copyright
notice, this list of conditions and the following disclaimer.
    * Redistributions in binary form must reproduce the above
copyright notice, this list of conditions and the following disclaimer
in the documentation and/or other materials provided with the
distribution.
    * Neither the name of Google Inc. nor the names of its
contributors may be used to endorse or promote products derived from
this software without specific prior written permission.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
"AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT
LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR
A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT
OWNER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL,
SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT
LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE,
DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY
THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
(INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
```

  That dictionary is based on IPAdic and the Okinawa dictionary (public domain). IPAdic's licence:

```
Copyright 2000, 2001, 2002, 2003 Nara Institute of Science
and Technology.  All Rights Reserved.

Use, reproduction, and distribution of this software is permitted.
Any copy of this software, whether in its original form or modified,
must include both the above copyright notice and the following
paragraphs.

Nara Institute of Science and Technology (NAIST),
the copyright holders, disclaims all warranties with regard to this
software, including all implied warranties of merchantability and
fitness, in no event shall NAIST be liable for
any special, indirect or consequential damages or any damages
whatsoever resulting from loss of use, data or profits, whether in an
action of contract, negligence or other tortuous action, arising out
of or in connection with the use or performance of this software.

A large portion of the dictionary entries
originate from ICOT Free Software.  The following conditions for ICOT
Free Software applies to the current dictionary as well.

Each User may also freely distribute the Program, whether in its
original form or modified, to any third party or parties, PROVIDED
that the provisions of Section 3 ("NO WARRANTY") will ALWAYS appear
on, or be attached to, the Program, which is distributed substantially
in the same form as set out herein and that such intended
distribution, if actually made, will neither violate or otherwise
contravene any of the laws and regulations of the countries having
jurisdiction over the User or the intended distribution itself.

NO WARRANTY

The program was produced on an experimental basis in the course of the
research and development conducted during the project and is provided
to users as so produced on an experimental basis.  Accordingly, the
program is provided without any warranty whatsoever, whether express,
implied, statutory or otherwise.  The term "warranty" used herein
includes, but is not limited to, any warranty of the quality,
performance, merchantability and fitness for a particular purpose of
the program and the nonexistence of any infringement or violation of
any right of any third party.

Each user of the program will agree and understand, and be deemed to
have agreed and understood, that there is no warranty whatsoever for
the program and, accordingly, the entire risk arising from or
otherwise connected with the program is assumed by the user.

Therefore, neither ICOT, the copyright holder, or any other
organization that participated in or was otherwise related to the
development of the program and their respective officials, directors,
officers and other employees shall be held liable for any and all
damages, including, without limitation, general, special, incidental
and consequential damages, arising out of or otherwise in connection
with the use or inability to use the program or any product, material
or result produced or otherwise obtained by using the program,
regardless of whether they have been advised of, or otherwise had
knowledge of, the possibility of such damages at any time during the
project or thereafter.  Each user will be deemed to have agreed to the
foregoing by his or her commencement of use of the program.  The term
"use" as used herein includes, but is not limited to, the use,
modification, copying and distribution of the program and the
production of secondary products from the program.

In the case where the program, whether in its original form or
modified, was distributed or delivered to or received by a user from
any person, organization or entity other than ICOT, unless it makes or
grants independently of ICOT any specific warranty to the user in
writing, such person, organization or entity, will also be exempted
from and not be held liable to the user for any such damages as noted
above as far as the program is concerned.
```

- Chinese: words and Pinyin of [rime-ice](https://github.com/iDvel/rime-ice) by iDvel and its contributors (GPL-3.0). How often one
  word follows another is counted from OpenSubtitles (see below); only counts are shipped.

## Word lists and next-word data made in 1.7.1
`tools/build_text_lists.py` makes the lists of Afrikaans, Arabic, Armenian, Bengali, Filipino, Georgian, Greek, Hindi, Malayalam,
Sinhala, Tamil, Telugu, Thai and Urdu. Only words and counts are shipped, never sentences. They are counted from

- OpenSubtitles 2018 (http://www.opensubtitles.org) as prepared by [OPUS](https://opus.nlpl.eu): P. Lison and J. Tiedemann, 2016,
  *OpenSubtitles2016: Extracting Large Parallel Corpora from Movie and TV Subtitles*, LREC 2016;
- the NLLB corpus as prepared by OPUS (ODC-BY 1.0, https://opendatacommons.org/licenses/by/1-0/): NLLB Team, 2022,
  *No Language Left Behind*; J. Tiedemann, 2012, *Parallel Data, Tools and Interfaces in OPUS*, LREC 2012;
- Tatoeba (CC BY 2.0 FR), and the FrequencyWords lists they had before (CC BY-SA 4.0). The lists are shared under CC BY-SA 4.0;
- checked with the LibreOffice Hunspell dictionaries, see above;
- Thai: the word list and word counts of [PyThaiNLP](https://github.com/PyThaiNLP/pythainlp) (CC0 1.0).

## Languages added in 1.7.2

- Layouts and long-press letters: HeliBoard (GPL-3.0, see below); where it has none, the keyboards and letters of
  [Unicode CLDR](https://cldr.unicode.org) (© Unicode, Inc., [Unicode License v3](https://www.unicode.org/license.txt)), and the
  `gff_amharic` (Ge'ez Frontier Foundation) and `rac_sindhi` keyboards of [Keyman](https://github.com/keymanapp/keyboards) (MIT).
- Word lists and next words: counted by `tools/build_text_lists.py` from the NLLB corpus, OpenSubtitles and Tatoeba as in 1.7.1,
  shared under CC BY-SA 4.0. Only words and counts are shipped.
- Lao, Khmer and Burmese words are found with the word lists of [ICU](https://github.com/unicode-org/icu) (`laodict`, `khmerdict`,
  `burmesedict`; Unicode License v3 and the notices in those files).
- Checked with Hunspell dictionaries of [LibreOffice](https://github.com/LibreOffice/dictionaries) and
  [wooorm/dictionaries](https://github.com/wooorm/dictionaries), used when building only and not shipped.

## Google ML Kit Translation
On-device translation (`com.google.mlkit:translate`), used under the
[ML Kit Terms of Service](https://developers.google.com/ml-kit/terms). Language packs are downloaded
from Google once, then translation runs offline.

## Other
- Apple Color Emoji font and iOS design references belong to Apple Inc.; this
  project is not affiliated with Apple.


## Unicode emoji data

`app/src/main/assets/emoji/emoji.tsv` is generated from Unicode's `emoji-test.txt` (version 16.0), © Unicode, Inc., used under the [Unicode License v3](https://www.unicode.org/license.txt).

## GIPHY

GIF search (off by default) calls the [GIPHY API](https://developers.giphy.com/docs/api/) straight from the phone with the user's own key. GIFs and their previews belong to GIPHY and their creators; the keyboard shows GIPHY's official "Powered by GIPHY" mark where results appear, keeps previews in memory only, and deletes a sent GIF from its cache after 10 minutes.

## KLIPY

GIF search can instead call the [KLIPY API](https://docs.klipy.com/) (off by default) straight from the phone with the user's own key. GIFs and their previews belong to KLIPY and their creators; the search field reads "Search KLIPY", results show "Powered by KLIPY" and are shown in the order KLIPY returns them, media load from the URLs KLIPY returns, and nothing is cached beyond the 10 minutes a sent GIF needs.

## HeliBoard keyboard layouts (1.7.0)

The letter rows, Shift rows and long-press letters of the 32 keyboards added in 1.7.0
(`app/src/main/java/org/iosclone/keyboard/layout/ImportedLayouts.kt`) come from
[HeliBoard](https://github.com/Helium314/HeliBoard) (`app/src/main/assets/layouts/main` and
`locale_key_texts`), © Helium314 and the HeliBoard contributors, under the
[GNU General Public License 3.0](https://www.gnu.org/licenses/gpl-3.0.html). For this reason the project
as a whole is GPL-3.0 from 1.7.0 on (code written for it up to 1.6.3, including contributions, was
Apache 2.0, which GPL-3.0 can include). `tools/import_heliboard.py` regenerates the file from a
HeliBoard checkout.

## Word lists of the 1.7.0 keyboards

`packs/dictionaries/<code>_words.txt` for af bg bn ca cs el eo et eu fi gl he hr hu hy is ka kk lt lv mk ml
ms ro si sk sl sr ta te tl ur: words from [FrequencyWords](https://github.com/hermitdave/FrequencyWords)
(OpenSubtitles 2018, CC BY-SA 4.0), shared under the same licence, up to 100,000 words each. Where the
[LibreOffice dictionaries](https://github.com/LibreOffice/dictionaries) have a Hunspell dictionary that
[spylls](https://github.com/zverok/spylls) (MIT) can read, only words it accepts are kept; the Hunspell files
are used at build time only and are not shipped. Elsewhere a word is kept when it appears in that
language's Tatoeba sentences, or is common and not a common English word.
`<code>_ngrams.txt` (next words) are counted from [Tatoeba](https://tatoeba.org) sentences (CC BY 2.0 FR).
Rebuild with `tools/build_hunspell_lists.py <cache> <codes…>` and `tools/build_ngrams_multi.py <cache> <codes…>`.

## Inter (Settings text)

`app/src/main/res/font/inter.ttf` is [Inter](https://rsms.me/inter/) 4.1 by The Inter Project Authors, cut down to the characters and weights Settings needs.

```text
Copyright (c) 2016-2018 The Inter Project Authors (me@rsms.me)

This Font Software is licensed under the SIL Open Font License, Version 1.1.
This license is copied below, and is also available with a FAQ at:
http://scripts.sil.org/OFL

-----------------------------------------------------------
SIL OPEN FONT LICENSE Version 1.1 - 26 February 2007
-----------------------------------------------------------

PREAMBLE
The goals of the Open Font License (OFL) are to stimulate worldwide
development of collaborative font projects, to support the font creation
efforts of academic and linguistic communities, and to provide a free and
open framework in which fonts may be shared and improved in partnership
with others.

The OFL allows the licensed fonts to be used, studied, modified and
redistributed freely as long as they are not sold by themselves. The
fonts, including any derivative works, can be bundled, embedded,
redistributed and/or sold with any software provided that any reserved
names are not used by derivative works. The fonts and derivatives,
however, cannot be released under any other type of license. The
requirement for fonts to remain under this license does not apply
to any document created using the fonts or their derivatives.

DEFINITIONS
"Font Software" refers to the set of files released by the Copyright
Holder(s) under this license and clearly marked as such. This may
include source files, build scripts and documentation.

"Reserved Font Name" refers to any names specified as such after the
copyright statement(s).

"Original Version" refers to the collection of Font Software components as
distributed by the Copyright Holder(s).

"Modified Version" refers to any derivative made by adding to, deleting,
or substituting -- in part or in whole -- any of the components of the
Original Version, by changing formats or by porting the Font Software to a
new environment.

"Author" refers to any designer, engineer, programmer, technical
writer or other person who contributed to the Font Software.

PERMISSION AND CONDITIONS
Permission is hereby granted, free of charge, to any person obtaining
a copy of the Font Software, to use, study, copy, merge, embed, modify,
redistribute, and sell modified and unmodified copies of the Font
Software, subject to the following conditions:

1) Neither the Font Software nor any of its individual components,
in Original or Modified Versions, may be sold by itself.

2) Original or Modified Versions of the Font Software may be bundled,
redistributed and/or sold with any software, provided that each copy
contains the above copyright notice and this license. These can be
included either as stand-alone text files, human-readable headers or
in the appropriate machine-readable metadata fields within text or
binary files as long as those fields can be easily viewed by the user.

3) No Modified Version of the Font Software may use the Reserved Font
Name(s) unless explicit written permission is granted by the corresponding
Copyright Holder. This restriction only applies to the primary font name as
presented to the users.

4) The name(s) of the Copyright Holder(s) or the Author(s) of the Font
Software shall not be used to promote, endorse or advertise any
Modified Version, except to acknowledge the contribution(s) of the
Copyright Holder(s) and the Author(s) or with their explicit written
permission.

5) The Font Software, modified or unmodified, in part or in whole,
must be distributed entirely under this license, and must not be
distributed under any other license. The requirement for fonts to
remain under this license does not apply to any document created
using the Font Software.

TERMINATION
This license becomes null and void if any of the above conditions are
not met.

DISCLAIMER
THE FONT SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND,
EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO ANY WARRANTIES OF
MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT
OF COPYRIGHT, PATENT, TRADEMARK, OR OTHER RIGHT. IN NO EVENT SHALL THE
COPYRIGHT HOLDER BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY,
INCLUDING ANY GENERAL, SPECIAL, INDIRECT, INCIDENTAL, OR CONSEQUENTIAL
DAMAGES, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
FROM, OUT OF THE USE OR INABILITY TO USE THE FONT SOFTWARE OR FROM
OTHER DEALINGS IN THE FONT SOFTWARE.
```

## Lucide (Settings icons)

The `app/src/main/res/drawable/ic_set_*.xml` icons are [Lucide](https://lucide.dev) icons converted to Android vector drawables.

```text
ISC License

Copyright (c) 2026 Lucide Icons and Contributors

Permission to use, copy, modify, and/or distribute this software for any
purpose with or without fee is hereby granted, provided that the above
copyright notice and this permission notice appear in all copies.

THE SOFTWARE IS PROVIDED "AS IS" AND THE AUTHOR DISCLAIMS ALL WARRANTIES
WITH REGARD TO THIS SOFTWARE INCLUDING ALL IMPLIED WARRANTIES OF
MERCHANTABILITY AND FITNESS. IN NO EVENT SHALL THE AUTHOR BE LIABLE FOR
ANY SPECIAL, DIRECT, INDIRECT, OR CONSEQUENTIAL DAMAGES OR ANY DAMAGES
WHATSOEVER RESULTING FROM LOSS OF USE, DATA OR PROFITS, WHETHER IN AN
ACTION OF CONTRACT, NEGLIGENCE OR OTHER TORTIOUS ACTION, ARISING OUT OF
OR IN CONNECTION WITH THE USE OR PERFORMANCE OF THIS SOFTWARE.

---

The following Lucide icons are derived from the Feather project:

airplay, alert-circle, alert-octagon, alert-triangle, aperture, arrow-down-circle, arrow-down-left, arrow-down-right, arrow-down, arrow-left-circle, arrow-left, arrow-right-circle, arrow-right, arrow-up-circle, arrow-up-left, arrow-up-right, arrow-up, at-sign, calendar, cast, check, chevron-down, chevron-left, chevron-right, chevron-up, chevrons-down, chevrons-left, chevrons-right, chevrons-up, circle, clipboard, clock, code, columns, command, compass, corner-down-left, corner-down-right, corner-left-down, corner-left-up, corner-right-down, corner-right-up, corner-up-left, corner-up-right, crosshair, database, divide-circle, divide-square, dollar-sign, download, external-link, feather, frown, hash, headphones, help-circle, info, italic, key, layout, life-buoy, link-2, link, loader, lock, log-in, log-out, maximize, meh, minimize, minimize-2, minus-circle, minus-square, minus, monitor, moon, more-horizontal, more-vertical, move, music, navigation-2, navigation, octagon, pause-circle, percent, plus-circle, plus-square, plus, power, radio, rss, search, server, share, shopping-bag, sidebar, smartphone, smile, square, table-2, tablet, target, terminal, trash-2, trash, triangle, tv, type, upload, x-circle, x-octagon, x-square, x, zoom-in, zoom-out

The MIT License (MIT) (for the icons listed above)

Copyright (c) 2013-present Cole Bemis

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```
