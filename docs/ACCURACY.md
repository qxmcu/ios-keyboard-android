# Autocorrect accuracy

Measured with the report runners in `app/src/test/java/org/iosclone/keyboard/ui/` (seeded, so the same code gives the same numbers):

```bash
./gradlew testDebugUnitTest --tests '*AutocorrectReport*' -Dac.report=true       # app/build/autocorrect-report.txt
./gradlew testDebugUnitTest --tests '*MultiLanguageReport*' -Dml.report=true     # app/build/multilanguage-report.txt
./gradlew testDebugUnitTest --tests '*MashedWordTest*'                           # mashed words (printed)
./gradlew testDebugUnitTest --tests '*MashedTuning*' -Dac.tune=true              # app/build/mashed-tuning.txt
```

A change is kept only if no number gets worse by more than 0.5 points.

## Baseline (before the 1.7.0 changes below)

English, 600 synthetic typos (`TypoBenchmark`):

```
typos with touches: fixed=94.8% inBar=96.8% wrongFix=2.3% (n=600)
typos, letters only: fixed=92.0% inBar=96.0% wrongFix=3.5% (n=600)
  neighbour: fixed=97.1% inBar=97.5% wrongFix=1.0% (n=280)
  swapped: fixed=95.6% inBar=97.1% wrongFix=1.4% (n=69)
  extra-letter: fixed=96.5% inBar=97.7% wrongFix=3.4% (n=87)
  missed-letter: fixed=86.2% inBar=93.5% wrongFix=5.5% (n=109)
  double-letter: fixed=96.3% inBar=98.1% wrongFix=1.8% (n=55)
missed-space / space-slip: fixed=92.6% inBar=93.3% wrongFix=0.0% (n=150)
real words changed: 0/800
valid slang/brand words changed: 1/85 (omw → On my way!, a text replacement)
```

Mashed words (200 words of 5+ letters, each with 2–4 taps on a neighbouring key and 1–2 doubled taps, `MashedWordTest`):

```
fixed=0.0% inBar=0.0% wrongFix=6.0% (n=200)
```

All languages (`MultiLanguageReport`):

```
lang | typos fixed | real words changed | next word in bar | keystrokes saved | (1.5.8: next word / keystrokes)
en | 91.5% | 1.2% | 50.3% | 55.2% | (50.3% / 55.2%)
es | 93.0% | 0.0% | 32.5% | 42.6% | (0.0% / 28.7%)
fr | 89.7% | 0.0% | 37.2% | 46.7% | (0.0% / 31.1%)
de | 89.0% | 0.0% | 34.8% | 48.9% | (0.0% / 34.7%)
it | 87.5% | 0.0% | 32.4% | 46.9% | (0.0% / 32.6%)
pt | 52.7% | 0.0% | 33.5% | 46.9% | (0.0% / 33.5%)
nl | 89.7% | 0.0% | 30.0% | 45.8% | (0.0% / 35.3%)
pl | 93.0% | 0.0% | 25.5% | 40.2% | (0.0% / 29.0%)
sv | 89.2% | 0.2% | 34.3% | 46.7% | (0.0% / 35.9%)
no | 89.7% | 0.0% | 31.1% | 43.4% | (0.0% / 33.6%)
da | 91.0% | 0.0% | 31.5% | 44.9% | (0.0% / 33.4%)
tr | 91.2% | 0.0% | 24.8% | 40.4% | (0.0% / 29.2%)
id | 89.0% | 0.0% | 27.9% | 50.1% | (0.0% / 40.3%)
ru | 76.2% | 0.0% | 28.3% | 42.7% | (0.0% / 30.0%)
uk | 76.0% | 0.0% | 28.4% | 41.3% | (0.0% / 28.6%)
ar | 52.0% | 0.0% | 20.3% | 34.9% | (0.0% / 25.5%)
```

## 1.7.0, change 1: mashed-word rescue

When nothing within two edits wins and the word has 5+ letters, its taps are read as a swipe by the glide decoder. A decoded word is used only if it starts with the same letter and differs from the typed letters only by slips onto neighbouring keys and doubled taps (`slipCost` ≤ 1.6). It autocorrects only when its shape score is at least −3 and beats the next word starting with the same letter by more than 2; otherwise it is only offered in the bar.

English:

```
typos with touches: fixed=95.5% inBar=97.3% wrongFix=2.3% (n=600)
typos, letters only: fixed=92.0% inBar=96.0% wrongFix=3.5% (n=600)
  neighbour: fixed=97.8% inBar=98.2% wrongFix=1.0% (n=280)
  swapped: fixed=95.6% inBar=97.1% wrongFix=1.4% (n=69)
  extra-letter: fixed=96.5% inBar=97.7% wrongFix=3.4% (n=87)
  missed-letter: fixed=87.1% inBar=94.4% wrongFix=5.5% (n=109)
  double-letter: fixed=98.1% inBar=98.1% wrongFix=1.8% (n=55)
missed-space / space-slip: fixed=92.6% inBar=93.3% wrongFix=0.0% (n=150)
real words changed: 0/800
valid slang/brand words changed: 1/85 (omw → On my way!, a text replacement)
```

Mashed words:

```
fixed=47.0% inBar=81.5% wrongFix=6.5% (n=200)
```

Margin sweep (`MashedTuning`), all other numbers unchanged at every margin:

| margin | mashed fixed | in bar | wrong fixes |
| --- | --- | --- | --- |
| 1.0 | 60.5% | 82.5% | 9.0% |
| 1.5 | 54.0% | 82.5% | 7.0% |
| **2.0 (shipped)** | **47.0%** | **81.5%** | **6.5%** |

The plan's target was 60% fixed. Reaching it needs margin 1.0, which adds 2.5 points of wrong fixes on mashed words, so 2.0 ships instead.

All languages: typos fixed went up or stayed the same everywhere; real words changed did not move.

```
lang | typos fixed | real words changed | next word in bar | keystrokes saved | (1.5.8: next word / keystrokes)
en | 92.0% | 1.2% | 50.3% | 55.2% | (50.3% / 55.2%)
es | 93.5% | 0.0% | 32.5% | 42.6% | (0.0% / 28.7%)
fr | 90.0% | 0.0% | 37.2% | 46.7% | (0.0% / 31.1%)
de | 90.0% | 0.0% | 34.8% | 48.9% | (0.0% / 34.7%)
it | 87.7% | 0.0% | 32.4% | 46.9% | (0.0% / 32.6%)
pt | 52.7% | 0.0% | 33.5% | 46.9% | (0.0% / 33.5%)
nl | 90.0% | 0.0% | 30.0% | 45.8% | (0.0% / 35.3%)
pl | 93.2% | 0.0% | 25.5% | 40.2% | (0.0% / 29.0%)
sv | 90.0% | 0.2% | 34.3% | 46.7% | (0.0% / 35.9%)
no | 89.7% | 0.0% | 31.1% | 43.4% | (0.0% / 33.6%)
da | 91.2% | 0.0% | 31.5% | 44.9% | (0.0% / 33.4%)
tr | 92.0% | 0.0% | 24.8% | 40.4% | (0.0% / 29.2%)
id | 89.0% | 0.0% | 27.9% | 50.1% | (0.0% / 40.3%)
ru | 76.2% | 0.0% | 28.3% | 42.7% | (0.0% / 30.0%)
uk | 76.0% | 0.0% | 28.4% | 41.3% | (0.0% / 28.6%)
ar | 52.0% | 0.0% | 20.3% | 34.9% | (0.0% / 25.5%)
```

Gates raised to 1 point under these numbers (`AutocorrectAccuracyTest`): fixed ≥ 94.5%, in bar ≥ 96.3%, wrong ≤ 3.3%, letters only ≥ 91%, missed spaces ≥ 91.6%; `MashedWordTest`: fixed ≥ 45%, in bar ≥ 79%, wrong ≤ 7.5%.

A second, lower margin for clean slip patterns was also tried (`MashedTuning`, margin 2 for any slips or a lower margin when `slipCost` is small). No setting beat the plain margin: reaching 60% fixed always cost 9–9.5% wrong fixes on mashed words (against 6.5%), so it stays off.

## 1.7.0, change 2: context in the autocorrect score

`AutocorrectReport` now also places 1,000 typos in held-out Tatoeba sentences (`/tmp/tatoeba-ctx.txt`: English sentences with id % 50 == 0, which the word lists never saw). `ContextTuning` (`-Dac.tune=true`) tuned the weight of the words before (`contextLambda`, 0.35 → 0.15) and of the word after the cursor (new `nextWeight`, 0.3) on one half and reports the other half. Reading a missed space keeps the old weight (`splitContextLambda` 0.35), because the new one cost 1.3 points there. The keyboard reads the word after the cursor when you fix a word in the middle of a sentence.

```
typos in sentences, no context:             fixed=90.7% inBar=94.6% wrongFix=5.7% (n=1000)
typos in sentences, words before (before):  fixed=91.9% inBar=94.9% wrongFix=5.2% (n=1000)
typos in sentences, words before (now):     fixed=92.1% inBar=94.9% wrongFix=5.0% (n=1000)
typos in sentences, words before and after: fixed=93.3% inBar=95.4% wrongFix=4.2% (n=1000)
```

The 600 synthetic typos, letters only, missed spaces and real words are unchanged (95.5% / 92.0% / 92.6% / 0 of 800). English "real words changed" in the language table moved from 1.2% to 1.5%.

## 1.7.0, change 3: bar picks count double

A word picked from the prediction bar after a word pair counts twice in your own phrases; the trust in your phrases after two words was retuned with it (`personalPrior2` 20 → 30). Measured with `PredictionReport` (a simulated user types the messages and the Tatoeba hold-out twice; the second pass is measured):

```
                                     before          now
messages, learning as you type:      51.0% / 57.2%   50.9% / 57.2%   (next word in bar / keystrokes saved)
Tatoeba hold-out, learning:          40.3% / 47.6%   39.9% / 48.3%
second pass (simulated user):        63.9% / 69.9%   67.2% / 70.6%
```

Counting every pick double (not only after a word pair) gave 72.9% on the second pass but cost 1.1 points while learning, so it isn't used.

## 1.7.0, change 4: German nouns and accented names

`tools/build_case_lists.py` reads Tatoeba (held-out sentences skipped) and writes `packs-v2/dictionaries/<code>_case.txt`: German words written with a capital in the middle of a sentence in more than 90% of their uses (14,632 words), and Spanish, Portuguese, French and Italian names that are nearly always capitalised and more common with their accents (229, 289, 187 and 22 names). The keyboard downloads the small list with the word list. `zeit` → `Zeit`, `maria` → `María`; a word typed with a capital is left alone. `Package9Test` checks 50 German nouns, 50 German verbs and 30 names.

German keystrokes saved went from 48.9% to 48.6% (a noun that starts a longer word now offers the longer word beside it); every other number is unchanged.

## 1.7.0, change 5: bigger Russian, Ukrainian and Arabic lists, checked by Hunspell

First try (not shipped): 100,000 words from FrequencyWords' full counts (count ≥ 3) scored against the same 1,000 typos as the old 50k lists. More rare words meant more typos landed near a rare word, and many of those "words" were subtitle misspellings (the Ukrainian list was also full of Russian words: что, ты, это…):

| list | ru fixed | uk fixed | ar fixed | uk real words changed |
| --- | --- | --- | --- | --- |
| old 50k lists | 76.2% | 76.5% | 52.4% | 0.0% |
| 100k, corrections from all 100k | 75.3% | 75.6% | 51.0% | 2.3% |
| 100k, corrections from the top 50k | 75.8% | 75.9% | 51.4% | 2.1% |

Shipped: the same counts, keeping only words the LibreOffice Hunspell dictionary for the language accepts (`tools/build_hunspell_lists.py`, checked with spylls at build time), up to 100,000 words (Ukrainian has 55,695 that pass). Scored on 1,000 typos of words every list accepts, and on 1,000 real words from the 100k list that the old lists didn't have ("rare real words"):

| list | ru fixed | uk fixed | ar fixed | rare real words changed (ru / uk / ar) | heap |
| --- | --- | --- | --- | --- | --- |
| old 50k lists | 79.0% | 76.0% | 51.9% | – | |
| old lists minus words Hunspell rejects | 79.5% | 79.3% | 52.3% | 53.4% / 51.7% / 75.9% | 96 MB |
| **Hunspell-checked, up to 100k (shipped)** | **79.5%** | **78.8%** | **52.1%** | **0.0% / 0.0% / 0.0%** | 101 MB |

Common words changed stayed at 0.0% in every row. The 100k list costs half a point of Ukrainian fixes against the trimmed 50k list, but stops more than half of the rarer real words from being "fixed", so it ships.

Two fixes to the filter after the first run: hyphenated words count when every part is accepted (что-то, из-за, по-моему were all missing, and Russian keystrokes saved had dropped from 42.7% to 41.8%), and Arabic words typed without hamza count when a hamza, ي/ى or ة spelling is accepted (انا, الى, فى). In `MultiLanguageReport` (typos made from each list, so not the same typos as before): ru keystrokes saved 42.4% (old list 42.7%), next word 28.4% (28.3%); ar typos fixed 53.2% (52.2%), next word 20.3% (20.3%), keystrokes saved 34.8% (34.9%).

## 1.7.0, change 6: Korean next-word predictions

A Korean word list (FrequencyWords, 100,000 words) and next-word data from Tatoeba (13,763 sentences; Tatoeba's stock names left out) are downloaded with the Korean keyboard. After a word and a space the bar offers the likeliest next words. There is no Korean glide typing.

## 1.7.0, change 7: Korean autocorrect on the keys typed

`KoreanSpell` works on the keys typed (2-beolsik jamo: 한 → ㅎㅏㄴ, compound vowels and finals split into their keys), so a slip onto a neighbouring key is one edit. It looks one edit away (a neighbouring or shifted key 1.5, a doubled, missed or swapped key 2.5) and ranks by ln(count) − cost, like a noisy-channel speller. Korean words take particles and endings, so most real words aren't in any list: a word is left alone when it is in the list or splits into a known stem and one of the 1,000 most common endings, both learned from the list. It autocorrects when the best word beats the next by 1.0 and has been seen at least 20 times (a rarer one is likelier a real word the list doesn't have).

Prototype on 1,000 typos of common words (60% neighbouring key, 20% doubled, 20% missed) and 1,500 real words from FrequencyWords beyond the list:

| setting | fixed | wrong | in bar | real words changed |
| --- | --- | --- | --- | --- |
| 50k list, no stem check | 81.4% | 2.5% | 99.0% | 20.6% |
| 50k list, stem + ending check | 70.4% | 1.4% | 99.0% | 2.9% |
| 100k list, margin 2.0 | 68.0% | 0.8% | 99.2% | 1.7% |
| 100k list, margin 1.0 | 70.6% | 1.9% | 99.2% | 2.0% |
| **100k list, margin 1.0, fix word seen 20+ times (shipped)** | **70.6%** | **1.9%** | **99.2%** | **1.1%** |

In the app (`Package9Test`, neighbouring keys only, 400 typos): fixed 57%, wrong 1.0%. The bar now also finishes Korean words while you type: keystrokes saved 7.4% → 22.7%.

## 1.7.0, change 8: mashed words scored tap by tap

The rescue's candidates (from the glide decoder, same first letter, `slipCost` ≤ 1.6) are now ranked by how well the taps fit each word: every tap is a Gaussian around its key (σ = 0.7 key widths), a tap may repeat the letter before it (0.8), be extra (4) or a letter may be skipped (4), as in AOSP LatinIME's spatial model; plus ln(word count). It autocorrects when the best beats the next by 3, or, as before, when the shape alone is sure (this keeps "prospectos" → prospectors, a missed letter the tap score alone would read as prospectus). Tuned on another set (`MashedTuning`, `-Dac.tune=tap`, seed 11, 300 words) and checked on the usual one:

| | tuning set fixed / wrong | `MashedWordTest` fixed / in bar / wrong |
| --- | --- | --- |
| shape score only (before) | 44.3% / 5.6% | 47.0% / 81.5% / 6.5% |
| tap scoring | 79.0% / 4.6% | 81.0% / 89.5% / 6.0% |
| **tap scoring or a sure shape (shipped)** | | **83.5% / 89.5% / 6.5%** |

Plain typos unchanged (95.5% fixed, 97.3% in bar, 2.3% wrong), real words changed 0/800, typos in sentences 90.7 / 92.1 / 93.3% → 90.9 / 92.3 / 93.4% fixed.

## 1.7.0: key distance outside QWERTY

The typo model took the width of a key from the Q and W keys, so on Cyrillic, Greek and Arabic keyboards (and AZERTY) it was a guess. It now measures the nearest key in the same row. Typos fixed: fr 90.2 → 95.2, ru 78.7 → 94.5, uk 76.5 → 95.2, ar 53.2 → 82.5. Smaller runs (200 words): kk 70.5 → 87.5, el 42.4 → 71.9. Real words changed stay the same.

## 1.7.0: Predictive Key Taps

Taps spread around the middle of each key (share of a key's width), then resolved with and without the word being typed (`PredictiveTapsReport`):

```
spread | letters right | words right after autocorrect
en 0.30 | 94.4% → 96.8% | 93.5% → 94.6%
en 0.22 | 99.3% → 99.9% |
ru 0.30 | 94.0% → 95.9% | 94.9% → 95.5%
```

Words the keyboard doesn't know: letters 94.8% → 96.1%, words 66.7% either way.

## All languages after 1.7.0

```
lang | typos fixed | real words changed | next word in bar | keystrokes saved | (1.5.8: next word / keystrokes)
en | 92.2% | 1.5% | 50.3% | 55.2% | (50.3% / 55.2%)
es | 94.0% | 0.0% | 32.5% | 42.7% | (0.0% / 28.7%)
fr | 95.2% | 0.0% | 37.2% | 46.7% | (0.0% / 31.1%)
de | 90.0% | 0.0% | 34.8% | 48.6% | (0.0% / 34.4%)
it | 87.7% | 0.0% | 32.5% | 46.9% | (0.0% / 32.6%)
pt | 52.7% | 0.0% | 33.5% | 46.9% | (0.0% / 33.5%)
nl | 90.7% | 0.0% | 30.0% | 45.8% | (0.0% / 35.3%)
pl | 93.5% | 0.0% | 25.5% | 40.2% | (0.0% / 29.0%)
sv | 90.2% | 0.2% | 34.3% | 46.7% | (0.0% / 35.9%)
no | 89.7% | 0.0% | 31.1% | 43.4% | (0.0% / 33.6%)
da | 91.5% | 0.0% | 31.5% | 45.0% | (0.0% / 33.4%)
tr | 92.2% | 0.0% | 24.4% | 40.4% | (0.0% / 29.2%)
id | 89.0% | 0.0% | 28.0% | 50.1% | (0.0% / 40.3%)
ru | 94.5% | 0.0% | 28.4% | 42.4% | (0.0% / 29.8%)
uk | 95.2% | 0.0% | 28.4% | 41.9% | (0.0% / 29.5%)
ar | 82.5% | 0.0% | 19.8% | 34.2% | (0.0% / 25.5%)
ko | – | – | 13.1% | 22.7% | (0.0% / 0.0%)
```

## Gates

`AutocorrectAccuracyTest` keeps the gates set after change 1. `MashedWordTest` raised to fixed ≥ 80%, in bar ≥ 86%, wrong ≤ 7%. `PredictionAccuracyTest` raised to 1 point under the messages numbers (50.3% / 55.2%): next word ≥ 49.3%, keystrokes saved ≥ 54.2%. `Package9Test` covers changes 2, 3, 4, 6 and 7 (Korean: fixed ≥ 55%, wrong ≤ 3%).

## Still not done

Vietnamese, Hindi and Thai autocorrect. Korean autocorrect fixes one edit per word only.
