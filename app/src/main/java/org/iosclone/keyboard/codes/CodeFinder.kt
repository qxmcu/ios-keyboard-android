package org.iosclone.keyboard.codes

/** Finds a login code ("123456 is your code") in a notification's text. Nothing else is taken from it. */
object CodeFinder {
    /** Words that say a message carries a code, in the app's languages (compared in lower case). */
    private val HINTS = listOf(
        "code", "otp", "passcode", "one-time", "one time", "verification", "verify", "2fa", "two-factor", "security number", "pin",
        "código", "codigo", "clave", "verificación", "verificação", "codice", "verifica", "vérification", "sicherheitsnummer",
        "bestätigung", "verificatie", "kod", "kode", "koda", "kód", "koodi", "cod ", "codi", "kodi", "kods", "kodas", "doğrulama", "şifre", "parola", "hasło", "heslo",
        "engångs", "engangs", "mã", "xác minh", "xác nhận", "sandi", "verifikasi", "verifikasjon", "bekreft",
        "код", "пароль", "подтвержд", "підтвердж", "потвърд", "потврд", "κωδικ", "קוד", "אימות", "رمز", "كود", "التحقق", "کد", "تأیید", "کوڈ",
        "कोड", "ओटीपी", "सत्यापन", "কোড", "குறியீடு", "కోడ్", "കോഡ്", "කේතය", "รหัส", "验证码", "驗證碼", "校验码", "动态码", "認証", "確認コード", "コード", "인증", "코드", "კოდი", "կոդ"
    )
    /** Short hints that also turn up inside other words ("pin" in "shopping"): only as whole words. */
    private val WHOLE = setOf("code", "otp", "pin", "kod", "kode", "koda", "kód", "codi", "kodi", "mã", "کد", "2fa", "код", "clave")

    /**
     * 4 to 8 digits, whole or in two halves ("123 456", "123-456"), not part of a longer number,
     * a phone number or a word. (Chinese, Japanese and Korean write numbers right against words.)
     */
    private const val LETTER = "A-Za-z\\u00C0-\\u1FFF"
    private val NUMBER = Regex("(?<![$LETTER\\p{Nd}.,:/+#*€\$£¥₹₽₩-])(?<!\\p{Nd}[ -])(?:[A-Z]{1,3}-)?" +
        "(\\p{Nd}{4,8}|\\p{Nd}{3}[ -]\\p{Nd}{3}|\\p{Nd}{4}[ -]\\p{Nd}{4})" +
        "(?![$LETTER\\p{Nd}%€\$£¥₹₽₩]|[.,:/-]\\p{Nd}|[ -]\\p{Nd}{2})")
    private val MONEY_AROUND = Regex("""(?:usd|eur|gbp|inr|rs\.?|aud|cad|kr|zł|tl|rub|руб\.?|грн|円|元|원|[€$£¥₹₽₩])\s*$""")
    private val MONEY_AFTER = Regex("""^\s*(?:usd|eur|gbp|inr|aud|cad|kr\b|zł|tl\b|руб|грн|円|元|원|[€$£¥₹₽₩%])""")
    private const val MAX = 1000

    private fun hintPlaces(text: String): List<Int> {
        val out = ArrayList<Int>()
        for (h in HINTS) {
            var i = text.indexOf(h)
            while (i >= 0) {
                val end = i + h.length
                val alone = (i == 0 || !text[i - 1].isLetter()) && (end >= text.length || !text[end].isLetter())
                // "code" also counts in "codes", never in "decode" or "barcode"; the short ones only alone.
                if (h !in WHOLE || alone || (h == "code" && (i == 0 || !text[i - 1].isLetter()) && text.startsWith("codes", i))) out += i
                i = text.indexOf(h, end)
            }
        }
        return out
    }

    /** The code in [message], digits only, or null. */
    fun find(message: String): String? {
        val text = message.take(MAX)
        val low = text.lowercase()
        val hints = hintPlaces(low)
        if (hints.isEmpty()) return null
        return NUMBER.findAll(text).mapNotNull { m ->
            val g = m.groups[1]!!
            if (MONEY_AROUND.containsMatchIn(low.take(m.range.first).takeLast(6)) || MONEY_AFTER.containsMatchIn(low.drop(m.range.last + 1).take(6))) return@mapNotNull null
            val digits = g.value.filter { it.isDigit() }.map { Character.digit(it, 10) }.joinToString("")
            // The number nearest to the word "code"; one that follows it wins over one before it.
            val near = hints.minOf { h -> if (h < g.range.first) g.range.first - h else (h - g.range.first) * 2 }
            // A bare year ("in 2026") is rarely the code when there is another number.
            val year = digits.length == 4 && digits.toInt() in 1990..2100
            digits to near + (if (year) 200 else 0)
        }.minByOrNull { it.second }?.first
    }
}

/**
 * The newest login code, kept in memory only and for three minutes at most. It is never
 * written down, logged, or put into the clipboard history.
 */
object CodeBox {
    const val KEEP_MS = 180_000L
    private var code: String? = null
    private var at = 0L
    /** The keyboard, while it is open: a new code came in. Called on the main thread. */
    @Volatile var onNew: (() -> Unit)? = null

    @Synchronized fun put(c: String, now: Long = android.os.SystemClock.elapsedRealtime()) { code = c; at = now }
    @Synchronized fun clear() { code = null }
    @Synchronized fun remaining(now: Long = android.os.SystemClock.elapsedRealtime()): Long =
        if (code == null) 0 else (KEEP_MS - (now - at)).coerceAtLeast(0).also { if (it == 0L) code = null }
    @Synchronized fun current(now: Long = android.os.SystemClock.elapsedRealtime()): String? = if (remaining(now) > 0) code else null
}
