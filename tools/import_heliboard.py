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
    # 1.7.2. Layout None: OWN below.
    "az": ("AZERBAIJANI", "Azerbaijani (Azərbaycan)", "az_AZ", None, None, None, "aze"),
    "be": ("BELARUSIAN", "Belarusian (Беларуская)", "be_BY", "belarusian", "be", "be_BY/be-official", "bel"),
    "bs": ("BOSNIAN", "Bosnian (Bosanski)", "bs_BA", "qwertz", "hr", "bs_BA/bs_BA", "bos"),
    "sq": ("ALBANIAN", "Albanian (Shqip)", "sq_AL", "qwerty", None, "sq_AL/sq_AL", "sqi"),
    "cy": ("WELSH", "Welsh (Cymraeg)", "cy_GB", "qwerty", None, "cy", "cym"),
    "ga": ("IRISH", "Irish (Gaeilge)", "ga_IE", "qwerty", None, "ga", "gle"),
    "gd": ("SCOTTISH_GAELIC", "Scottish Gaelic (Gàidhlig)", "gd_GB", "qwerty", None, "gd_GB/gd_GB", "gla"),
    "lb": ("LUXEMBOURGISH", "Luxembourgish (Lëtzebuergesch)", "lb_LU", "qwertz", None, "lb", "ltz"),
    "mt": ("MALTESE", "Maltese (Malti)", "mt_MT", None, None, None, "mlt"),
    "oc": ("OCCITAN", "Occitan", "oc_FR", "qwerty", None, "oc_FR/oc_FR", "oci"),
    "mn": ("MONGOLIAN", "Mongolian (Монгол)", "mn_MN", "mongolian", "mn", "mn", "khk"),
    "ky": ("KYRGYZ", "Kyrgyz (Кыргызча)", "ky_KG", "russian", "ky", None, "kir"),
    "tg": ("TAJIK", "Tajik (Тоҷикӣ)", "tg_TJ", None, None, None, "tgk"),
    "tt": ("TATAR", "Tatar (Татар)", "tt_RU", None, None, None, "tat"),
    "uz": ("UZBEK", "Uzbek (Oʻzbek)", "uz_UZ", "qwerty", "uz", None, "uzb"),
    "ug": ("UYGHUR", "Uyghur (ئۇيغۇرچە)", "ug_CN", None, None, None, "uig"),
    "ps": ("PASHTO", "Pashto (پښتو)", "ps_AF", None, None, None, "pus"),
    "sd": ("SINDHI", "Sindhi (سنڌي)", "sd_PK", None, None, None, "snd"),
    "gu": ("GUJARATI", "Gujarati (ગુજરાતી)", "gu_IN", None, None, "gu_IN/gu_IN", "guj"),
    "mr": ("MARATHI", "Marathi (मराठी)", "mr_IN", None, None, None, "mar"),
    "ne": ("NEPALI", "Nepali (नेपाली)", "ne_NP", None, None, None, "npi"),
    "pa": ("PUNJABI", "Punjabi (ਪੰਜਾਬੀ)", "pa_IN", None, None, None, "pan"),
    "or": ("ODIA", "Odia (ଓଡ଼ିଆ)", "or_IN", None, None, None, "ori"),
    "as": ("ASSAMESE", "Assamese (অসমীয়া)", "as_IN", None, None, None, "asm"),
    "kn": ("KANNADA", "Kannada (ಕನ್ನಡ)", "kn_IN", None, None, None, "kan"),
    "km": ("KHMER", "Khmer (ខ្មែរ)", "km_KH", None, None, None, "khm"),
    "lo": ("LAO", "Lao (ລາວ)", "lo_LA", None, None, None, "lao"),
    "my": ("BURMESE", "Burmese (မြန်မာ)", "my_MM", None, None, None, "mya"),
    "am": ("AMHARIC", "Amharic (አማርኛ)", "am_ET", None, None, None, "amh"),
    "ti": ("TIGRINYA", "Tigrinya (ትግርኛ)", "ti_ET", None, None, None, "tir"),
    "sw": ("SWAHILI", "Swahili (Kiswahili)", "sw_KE", "qwerty", None, "sw_TZ/sw_TZ", "swh"),
    "ha": ("HAUSA", "Hausa", "ha_NG", "qwerty", None, None, "hau"),
    "ig": ("IGBO", "Igbo", "ig_NG", "igbo", None, None, "ibo"),
    "yo": ("YORUBA", "Yoruba (Yorùbá)", "yo_NG", "yoruba", None, None, "yor"),
    "so": ("SOMALI", "Somali (Soomaali)", "so_SO", "qwerty", None, None, "som"),
    "om": ("OROMO", "Oromo (Afaan Oromoo)", "om_ET", "qwerty", None, None, "orm"),
    "rw": ("KINYARWANDA", "Kinyarwanda", "rw_RW", "qwerty", None, None, "kin"),
    "mg": ("MALAGASY", "Malagasy", "mg_MG", "qwerty", None, None, "mlg"),
    "ny": ("CHICHEWA", "Chichewa", "ny_MW", "qwerty", None, None, "nya"),
    "sn": ("SHONA", "Shona (ChiShona)", "sn_ZW", "qwerty", None, None, "sna"),
    "st": ("SESOTHO", "Sesotho", "st_ZA", "qwerty", None, None, "sot"),
    "tn": ("TSWANA", "Tswana (Setswana)", "tn_ZA", "qwerty", None, None, "tsn"),
    "ts": ("TSONGA", "Tsonga (Xitsonga)", "ts_ZA", "qwerty", None, None, "tso"),
    "xh": ("XHOSA", "Xhosa (IsiXhosa)", "xh_ZA", "qwerty", None, None, "xho"),
    "zu": ("ZULU", "Zulu (IsiZulu)", "zu_ZA", "qwerty", None, None, "zul"),
    "jv": ("JAVANESE", "Javanese (Basa Jawa)", "jv_ID", "qwerty", None, None, "jav"),
    "su": ("SUNDANESE", "Sundanese (Basa Sunda)", "su_ID", "qwerty", None, None, "sun"),
    "ceb": ("CEBUANO", "Cebuano", "ceb_PH", "qwerty", None, None, "ceb"),
    "ht": ("HAITIAN_CREOLE", "Haitian Creole (Kreyòl Ayisyen)", "ht_HT", "qwerty", None, None, "hat"),
    "mi": ("MAORI", "Māori", "mi_NZ", "qwerty", None, None, "mri"),
    "sm": ("SAMOAN", "Samoan (Gagana Samoa)", "sm_WS", "qwerty", None, None, "smo"),
}

# 1.7.2: (rows, Shift rows or None) of keyboards HeliBoard has no layout for, or one our one-letter
# keys can't show. Tatar and Tajik: the Russian keys with their own letters on top, like Kazakh. Arranged after the Unicode CLDR keyboards (macOS and Windows layouts; Unicode
# License), Sindhi and Ethiopic after the Keyman keyboards rac_sindhi and gff_amharic (MIT).
OWN = {
    "az": (["qüertyuiopöğ", "asdfghjklıə", "zxcvbnmçş"], None),
    "mt": (["qwertyuiopġħ", "asdfghjklż", "zxcvbnmċ"], None),
    "tg": (["ғӣқӯҳҷ", "йцукенгшщзхъ", "фывапролджэ", "ячсмитьбю"], None),
    "tt": (["әөүҗңһ", "йцукенгшщзхъ", "фывапролджэ", "ячсмитьбю"], None),
    "ug": (["چۋېرتيۇڭوپۆ", "ھسداەىقكلخج", "زشغۈبنمفگژئ"], None),
    "ps": (["ضصپقفغعهخحجچ", "شسیبلاتنمکګ", "ۍېزرذدړوږ"], ["ًٌثٍُِطظځڅءژ", "ښئيةأآټڼّڰګ", "ژءزؤئډړؤږ"]),
    "sd": (["قوعرتٿيهپڻ", "اسدفگحجڪکل", "زشچخبنمئ۾"], ["طؤغڙٽٺىھڦڱ", "آصڏڌڳڇڄكڀء", "ذضثظٻںڊڍ۽"]),
    "gu": (["ૌૈાીૂબહગદજડ", "ોે્િુપરકતચટ", "ંમનવલસયૃ"], ["ઔઐઆઈઊભઙઘધઝઢ", "ઓએઅઇઉફઋખથછઠ", "ઁણઞઃળશષૉ"]),
    "mr": (["ौैाीूबहगदजड", "ोे्िुपरकतचट", "ंमनवलसयृ"], ["औऐआईऊभङघधझढ", "ओएअइउफऱखथछठ", "ँणञॉळशषः"]),
    "ne": (["टौेरतयुिोपइ", "ासदउगहजकलए", "षडचवबनम्"], ["ठऔैृथञूीओफई", "आशधऊघअझखळऐ", "ऋढछँभणंङ"]),
    "pa": (["ੌੈਾੀੂਬਹਗਦਜਡ", "ੋੇ੍ਿੁਪਰਕਤਚਟ", "ੰਂਮਨਵਲਸਯੜ"], ["ਔਐਆਈਊਭਙਘਧਝਢ", "ਓਏਅਇਉਫੱਖਥਛਠ", "ੲ਼ਣਞੳਲਸਜਃ"]),
    "or": (["ୌୈାୀୂବହଗଦଜଡ", "ୋେ୍ିୁପରକତଚଟ", "ଂମନଲସୟଯୃ"], ["ଔଐଆଈଊଭଙଘଧଝଢ", "ଓଏଅଇଉଫଳଖଥଛଠ", "ଁଣଞଶଷଵ଼ଃ"]),
    "as": (["ৌৈাীূবহগদজড", "োে্িুপৰকতচট", "ংমনৱলসয়ৃ"], ["ঔঐআঈঊভঙঘধঝঢ", "ওএঅইউফৎখথছঠ", "ঁণঞঋশষযঃ়"]),
    "kn": (["ೌೈಾೀೂಬಹಗದಜಡ", "ೋೇ್ಿುಪರಕತಚಟ", "ೆಂಮನವಲಸಯೊ"], ["ಔಐಆಈಊಭಙಘಧಝಢ", "ಓಏಅಇಉಫಋಖಥಛಠ", "ಎೃಣಞಳಶಷಃಒ"]),
    "km": (["ឆឹេរតយុិោផៀឥ", "ាសដថងហ្កល់ើឲ", "ឋខចវបនមំៅៈ"], ["ឈឺែឬទួូីៅភឿឪ", "ាៃឌធអះញគឡ៉ឮឧ", "ឍឃជឯពណៗ៍័៏"]),
    "lo": (["ຢຟໂຖຸູຄຕຈຂຊໍ", "ົໄຳພະິີຮນຍບລ", "ັຫກດເ້່າສວງ", "ຜປແອຶືທມໃຝ"], ["ຢຟໂຖ໌ຼຄຕຈຂຊໍ", "ົໄຳພະິີຣໜຽບລ", "ັຫກດເ໊໋າສວງ", "ຜປແອຶືໆໝໃຝ"]),
    "my": (["ဆတနမအပကငသစဟ", "ေျိ်ါ့ြုူး", "ဖထခလဘညာယရ"], ["ဈဝဣဋဤဍဥဌဿဏဧ", "ဗှီ္ွံဲဒဓဂ", "ဇဎဃဠဩဉဦဪ၎"]),
    # The consonants as they sound alone; a vowel key changes the letter before it (Ethiopic.kt).
    "am": (["አኡኢኣኤእኦ", "ቅውርትይጥችጭፕጵ", "ስድፍግህጅክልሽጽ", "ዝሕዕብንምኝዥ"], None),
    "ti": (["አኡኢኣኤእኦ", "ቅውርትይጥችጭፕጵ", "ስድፍግህጅክልሽጽ", "ዝሕዕብንምኝኽቕ"], None),
}
# Long-press letters of the 1.7.2 keyboards ("a: àâ" = hold a for à and â).
HOLD = {
    "az": {"i": "ı", "ı": "i", "e": "ə", "s": "ş", "c": "ç", "g": "ğ", "o": "ö", "u": "ü", "y": "ý", "a": "âä", "j": "w"},
    "be": {"е": "ё", "ь": "ъ", "і": "и", "г": "ґ"}, "bs": {"d": "đ", "c": "čć", "s": "š", "z": "ž"},
    "sq": {"e": "ëé", "c": "ç"}, "cy": {"a": "âáàä", "e": "êëéè", "i": "îïíì", "o": "ôöóò", "u": "ûüúù", "w": "ŵẅẃẁ", "y": "ŷÿýỳ"},
    "ga": {"a": "á", "e": "é", "i": "í", "o": "ó", "u": "ú", "b": "ḃ", "c": "ċ", "d": "ḋ", "f": "ḟ", "g": "ġ", "m": "ṁ", "p": "ṗ", "s": "ṡ", "t": "ṫ"},
    "gd": {"a": "àá", "e": "èé", "i": "ìí", "o": "òó", "u": "ùú"},
    "lb": {"a": "äâà", "e": "éëèê", "i": "ïî", "o": "öô", "u": "üûù", "c": "ç", "s": "ß", "y": "ÿ"},
    "mt": {"a": "à", "e": "è", "i": "ìî", "o": "ò", "u": "ù", "z": "ż", "c": "ċ", "g": "ġ", "h": "ħ"},
    "oc": {"a": "àáâ", "e": "èéêë", "i": "íïî", "o": "òóô", "u": "úüùû", "c": "ç", "n": "ñ", "l": "ŀ"},
    "ky": {"у": "ү", "о": "ө", "н": "ң", "е": "ё", "ь": "ъ"}, "mn": {"и": "і", "ш": "щ", "ц": "ъ", "у": "ү", "о": "ө"},
    "tg": {"г": "ғ", "и": "ӣ", "к": "қ", "у": "ӯ", "х": "ҳ", "ч": "ҷ", "е": "ё"},
    "tt": {"а": "ә", "о": "ө", "у": "ү", "ж": "җ", "н": "ң", "х": "һ", "е": "ё"},
    "ps": {"ء": "ئ", "ا": "آأ", "ب": "پ", "پ": "ث", "ت": "ټ", "خ": "ځ", "ح": "څ", "ش": "ښ", "ن": "ڼ", "ی": "ىيېۍئ", "د": "ډ", "ز": "ژ", "ر": "ړ", "و": "ؤ", "ک": "ګ", "ه": "ة", "ف": "ط", "غ": "ظ", "ج": "چ"},
    "sd": {"ا": "آ", "ب": "ٻڀ", "ت": "ٽٺث", "د": "ڌڏڊڍ", "ج": "ڄڃ", "ن": "ڻں", "گ": "ڳڱ", "پ": "ڦ", "ه": "ھ", "ي": "ىئ", "ز": "ذظض", "س": "صث", "ر": "ڙ", "چ": "ڇ", "ع": "غ", "ق": "ط"},
    "ug": {"ا": "ئ", "ە": "ە", "و": "ۆ", "ۇ": "ۈ", "ى": "ې", "ز": "ژ", "ج": "چ", "ك": "گ", "ھ": "خ"},
    "gu": {"અ": "આ", "ે": "ૅ", "ો": "ૉ", "ૃ": "ઋૐ", "એ": "ઍ", "ઓ": "ઑ", "્": "઼"},
    "mr": {"ृ": "ऋ", "े": "ॅ", "ो": "ॉ", "ए": "ऍ", "ओ": "ऑ", "्": "़", "ं": "ँॐ"},
    "ne": {"इ": "ई", "उ": "ऊ", "अ": "आ", "े": "ै", "्": "ः़", "न": "ण", "क": "ॐ"},
    "pa": {"਼": "ੴ", "ਖ": "ਖ਼", "ਗ": "ਗ਼", "ਜ": "ਜ਼", "ਫ": "ਫ਼", "ਸ": "ਸ਼", "ਲ": "ਲ਼", "ੰ": "ੱ", "੍": "ੱ"},
    "or": {"ଡ": "ଡ଼", "ଢ": "ଢ଼", "ୃ": "ଋ", "ବ": "ୱ", "ୁ": "ୂ"}, "as": {"ড": "ড়", "ঢ": "ঢ়", "ৃ": "ঋ", "ব": "র", "ত": "ৎ"},
    "kn": {"ೃ": "ೄ", "ಜ": "ೞ", "ಯ": "಼", "ೇ": "ೕ", "ೈ": "ೖ"},
    "km": {"ឥ": "ឦ", "ឧ": "ឩឱឳ", "ឲ": "ឱ", "ឯ": "ឰ", "ឪ": "ឩ", "់": "៌៑", "ោ": "ៅ", "ឬ": "ឫ", "ឮ": "ឭ", "ំ": "ះ"},
    "lo": {"ຮ": "ຣ", "ນ": "ໜ", "ມ": "ໝ", "ຍ": "ຽ", "່": "໌", "ທ": "ໆ", "ລ": "ຼ"},
    "my": {"အ": "ဣဤဥဦဧ", "ဩ": "ဪ", "သ": "ဿ", "င": "၎"},
    "am": {"ስ": "ሥ", "ህ": "ኅኋሕ", "ጽ": "ፅ", "እ": "ዕ", "ክ": "ኳኽኵ", "ቅ": "ቋቍ", "ግ": "ጓጕ", "ብ": "ቭ", "ሕ": "ኅ", "ኡ": "ኧ"},
    "ti": {"ስ": "ሥ", "ህ": "ኅ", "ጽ": "ፅ", "ብ": "ቭ", "ዝ": "ዥ", "ኽ": "ዃዅ", "ቅ": "ቋቍ", "ቕ": "ቛቝ", "ክ": "ኳኵ", "ግ": "ጓጕ", "ኡ": "ኧ"},
    "ha": {"b": "ɓ", "d": "ɗ", "k": "ƙ", "y": "ƴ", "r": "r̃", "a": "àáâ", "e": "èéê", "i": "ìíî", "o": "òóô", "u": "ùúû"},
    "ig": {"i": "ịìí", "o": "ọòó", "u": "ụùú", "n": "ṅñńǹ", "a": "àá", "e": "ẹèé", "m": "ḿ"},
    "yo": {"e": "ẹéè", "ẹ": "é", "o": "ọóò", "s": "ṣ", "a": "áàã", "i": "íìĩ", "u": "úùũ", "n": "ńǹ", "ọ": "\u0301\u0300", "m": "ḿ"},
    "st": {"s": "š", "o": "ôò", "e": "êè"}, "tn": {"s": "š", "o": "ôò", "e": "êè"}, "ts": {"n": "ṅ"}, "zu": {"b": "ɓ"},
    "jv": {"e": "éèê", "a": "å"}, "su": {"e": "éè"}, "ceb": {"n": "ñ", "a": "áàâ", "i": "íìî", "o": "óòô", "u": "úùû", "e": "é"},
    "mg": {"o": "ôòó", "a": "àâ", "n": "ñ", "e": "éèê", "i": "ìî"}, "rw": {"a": "âá", "e": "êé", "i": "îí", "o": "ôó", "u": "ûú"},
    "ht": {"e": "èé", "o": "òó", "a": "àá", "i": "ì", "u": "ù", "n": "ñ"}, "ny": {"w": "ŵ"},
    "mi": {"a": "ā", "e": "ē", "i": "ī", "o": "ō", "u": "ū"}, "sm": {"a": "ā", "e": "ē", "i": "ī", "o": "ō", "u": "ū", "'": "ʻ"},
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
        if code in OWN:
            r, sh = OWN[code]
            rows, shifted, pops = [list(x) for x in r], [list(x) for x in (sh or [[None] * len(y) for y in r])], {}
        else: rows, shifted, pops = read_layout(hb, layout)
        tpops, extra = read_texts(hb, texts)
        for k, v in tpops.items(): pops.setdefault(k, []).extend(v)
        for k, v in POPUPS.get(code, {}).items(): pops.setdefault(k, []).extend(v)
        for k, v in HOLD.get(code, {}).items(): pops[k] = [x for x in re.findall(r"[^\u0300\u0301\u0303\u0308][\u0303\u0308]?|.", v) if single(x)] + pops.get(k, [])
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
                if c is None or not (c.isalpha() or unicodedata.category(c).startswith("M") or c in "۽۾"):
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
        alphabet = "".join(c for c in alphabet if c.isalpha() or c in "۽۾" or unicodedata.category(c).startswith("M"))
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
