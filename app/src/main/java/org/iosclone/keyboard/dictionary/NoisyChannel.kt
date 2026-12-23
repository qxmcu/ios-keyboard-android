package org.iosclone.keyboard.dictionary

import org.iosclone.keyboard.ime.Ethiopic
import kotlin.math.hypot
import kotlin.math.min

/**
 * Typing-error model for autocorrect (a "noisy channel"): how unlikely it is, in nats
 * (−ln probability), that a finger aiming for [intended] produced [typed].
 *
 * Every typed letter is a touch near a key. With real touch points the cost of reading
 * it as letter c grows with the squared distance from the touch to c's key (a slip onto
 * the next key lands near the border, so it's cheap; a far key is expensive). Without
 * touch points the key layout stands in. Missing / extra letters, swapped letters and
 * slipped double letters have their own costs.
 */
class NoisyChannel(private val t: Costs = Costs()) {

    data class Costs(
        val touchScale: Double = 3.0,   // cost per (distance / key width)²
        val subBase: Double = 0.3,      // any letter other than the key that was hit
        val delete: Double = 1.75,       // a letter of the word wasn't typed
        val deleteDouble: Double = 0.5, // …the second of a double letter
        val insert: Double = 4.0,       // an extra letter was typed
        val insertDouble: Double = 1.5, // …the same letter twice
        val insertNeighbour: Double = 3.0, // …a neighbour of the letter before or after
        val transpose: Double = 1.3,
        val apostrophe: Double = 0.2,   // "dont" for "don't"
        val accent: Double = 0.35,      // the plain letter for an accented one
        val vowel: Double = 3.0         // one vowel for another ("hoppens", "seperate"): a spelling slip, not a finger slip
    )

    private val VOWELS = "aeiouy"

    private val layout: Map<Char, Pair<Float, Float>> = run {
        val rows = listOf("qwertyuiop" to 0f, "asdfghjkl" to 0.5f, "zxcvbnm" to 1.5f)
        buildMap { rows.forEachIndexed { r, (keys, off) -> keys.forEachIndexed { i, c -> put(c, (i + off) to r.toFloat()) } } }
    }

    /** Squared distance in key widths between the touch for typed[i] and the key of [c]. */
    private fun z2(typedChar: Char, touch: TouchPoint?, c: Char, keys: Map<Char, KeyCenter>?, kw: Float): Double {
        if (Ethiopic.isMark(c) || Ethiopic.isMark(typedChar)) return z2(Ethiopic.keyOf(typedChar), touch, Ethiopic.keyOf(c), keys, kw)
        if (Ethiopic.isLetter(c) && (Ethiopic.consonant(c) != c || Ethiopic.consonant(typedChar) != typedChar))
            return z2(Ethiopic.consonant(typedChar), touch, Ethiopic.consonant(c), keys, kw)
        if (touch != null && keys != null && kw > 0f) {
            val k = keys[c] ?: return 9.0
            val dx = (touch.x - k.x) / kw; val dy = (touch.y - k.y) / kw
            return (dx * dx + dy * dy).toDouble()
        }
        if (typedChar == c) return 0.04
        // The real keyboard where it is known; a script without one here gets a middling distance.
        val ka = keys?.get(typedChar); val kb = keys?.get(c)
        val a = layout[typedChar] ?: if (ka != null && kb != null && kw > 0f) ka.x / kw to ka.y / kw else return if (c in layout) 9.0 else UNKNOWN_Z2
        val b = layout[c] ?: if (ka != null && kb != null && kw > 0f) kb.x / kw to kb.y / kw else return 9.0
        // Without touch data, assume the touch was a little off the registered key towards the other one.
        val d = hypot(a.first - b.first, a.second - b.second) - 0.25f
        return (d * d).toDouble().coerceAtLeast(0.0) + 0.04
    }

    private fun neighbours(a: Char, b: Char, keys: Map<Char, KeyCenter>? = null, kw: Float = 0f): Boolean {
        // On the keyboard being typed on (any script), else on QWERTY.
        val ka = keys?.get(Ethiopic.keyOf(a)); val kb = keys?.get(Ethiopic.keyOf(b))
        if (ka != null && kb != null && kw > 0f) return kotlin.math.abs(ka.x - kb.x).let { dx -> if (kotlin.math.abs(ka.y - kb.y) < 0.3f * kw) dx < 1.3f * kw else dx < 0.8f * kw && kotlin.math.abs(ka.y - kb.y) < 2.2f * kw }
        val p = layout[a] ?: return false
        val q = layout[b] ?: return false
        return hypot(p.first - q.first, p.second - q.second) < 1.2f
    }

    companion object {
        private const val UNKNOWN_Z2 = 1.2
        private const val VOWEL_KEY = 1.6
        /** Letters held on another one that Unicode doesn't take apart (Hausa ɓ on b); people type the plain one. */
        val HOOKED = mapOf('ɓ' to 'b', 'ɗ' to 'd', 'ƙ' to 'k', 'ƴ' to 'y', 'đ' to 'd', 'ħ' to 'h', 'ə' to 'e')
        /** Kazakh, Kyrgyz, Tatar and Tajik letters and the Russian ones typed in their place (only on a keyboard that has them: і and и are both plain letters in Ukrainian). */
        val KAZAKH = mapOf('ә' to 'а', 'і' to 'и', 'ң' to 'н', 'ғ' to 'г', 'ү' to 'у', 'ұ' to 'у', 'қ' to 'к', 'ө' to 'о', 'һ' to 'х',
            'җ' to 'ж', 'ҳ' to 'х', 'ҷ' to 'ч')
    }

    private fun base(c: Char): Char =
        java.text.Normalizer.normalize(c.toString(), java.text.Normalizer.Form.NFD).firstOrNull()?.let { if (it == 'ı') 'i' else it } ?: c

    fun keyWidth(keys: Map<Char, KeyCenter>?): Float {
        // Distance to the next key in the same row, on any alphabet and letter order.
        val a = keys?.values?.firstOrNull() ?: return 0f
        var best = Float.MAX_VALUE
        for (k in keys.values) if (kotlin.math.abs(k.y - a.y) < 1f) { val dx = kotlin.math.abs(k.x - a.x); if (dx > 1f && dx < best) best = dx }
        return if (best == Float.MAX_VALUE) 0f else best
    }

    /**
     * −ln P(touch | key), up to a constant: the squared distance from the touch to the
     * key's centre in key widths, scaled by [Costs.touchScale]. Used by predictive key
     * hitboxes to compare nearby keys for one finger position (same model as autocorrect).
     */
    fun touchCost(touch: TouchPoint, key: Char, keys: Map<Char, KeyCenter>?, kw: Float = keyWidth(keys)): Double {
        if (keys == null || kw <= 0f) return 0.0
        val k = keys[key] ?: return 9.0 * t.touchScale
        val dx = (touch.x - k.x) / kw
        val dy = (touch.y - k.y) / kw
        return t.touchScale * (dx * dx + dy * dy).toDouble()
    }

    /**
     * Cost of [typed] given the user meant [intended] (both lowercase). [touches] must
     * match [typed] letter for letter, else the layout is used.
     */
    fun cost(typed: String, intended: String, touches: List<TouchPoint>? = null, keys: Map<Char, KeyCenter>? = null, kw: Float = keyWidth(keys)): Double {
        val n = typed.length; val m = intended.length
        val useTouch = touches != null && touches.size == n && keys != null && kw > 0f
        val dp = Array(n + 1) { DoubleArray(m + 1) }
        for (i in 1..n) dp[i][0] = dp[i - 1][0] + insertCost(typed, i - 1, null, keys, kw)
        for (j in 1..m) dp[0][j] = dp[0][j - 1] + deleteCost(intended, j - 1)
        for (i in 1..n) {
            val tc = typed[i - 1]
            val touch = if (useTouch) touches!![i - 1] else null
            // How well the touch fits the key that was actually registered (the baseline).
            val own = t.touchScale * z2(tc, touch, tc, keys, kw)
            for (j in 1..m) {
                val ic = intended[j - 1]
                val sub = if (ic == tc) 0.0
                else if (!ic.isLetter() && !ic.isMark() || !tc.isLetter() && !tc.isMark()) 6.0
                // A letter typed without its accent ("dziekuje" → "dziękuję", "tesekkur" → "teşekkür").
                else if (base(ic) == base(tc) || KAZAKH[ic] == tc && keys != null && ('қ' in keys || ic !in keys) || HOOKED[ic] == tc && keys?.containsKey(ic) == false) t.accent
                else if (Ethiopic.keyOf(ic) == Ethiopic.keyOf(tc)) t.accent
                // Amharic: the right letter with another vowel is one key off.
                else if (Ethiopic.isLetter(ic) && Ethiopic.consonant(ic) == Ethiopic.consonant(tc)) VOWEL_KEY
                else (t.subBase + t.touchScale * z2(tc, touch, ic, keys, kw) - own).coerceAtLeast(0.3).let { c ->
                    if (ic in VOWELS && tc in VOWELS) minOf(c, t.vowel) else c
                }
                var best = dp[i - 1][j - 1] + sub
                best = min(best, dp[i - 1][j] + insertCost(typed, i - 1, intended.getOrNull(j - 1), keys, kw))
                best = min(best, dp[i][j - 1] + deleteCost(intended, j - 1))
                if (i > 1 && j > 1 && typed[i - 1] == intended[j - 2] && typed[i - 2] == intended[j - 1] && typed[i - 1] != typed[i - 2])
                    best = min(best, dp[i - 2][j - 2] + t.transpose)
                dp[i][j] = best
            }
        }
        return dp[n][m]
    }

    private fun deleteCost(intended: String, j: Int): Double {
        val c = intended[j]
        return when {
            c == '\'' -> t.apostrophe
            c in '\u0300'..'\u036F' -> t.accent   // Yoruba and Igbo tone marks are mostly left out
            j > 0 && intended[j - 1] == c -> t.deleteDouble
            else -> t.delete
        }
    }

    private fun insertCost(typed: String, i: Int, nextIntended: Char?, keys: Map<Char, KeyCenter>?, kw: Float): Double {
        val c = typed[i]
        val prev = typed.getOrNull(i - 1)
        return when {
            prev == c -> t.insertDouble
            (prev != null && neighbours(prev, c, keys, kw)) || (nextIntended != null && neighbours(nextIntended, c, keys, kw)) -> t.insertNeighbour
            else -> t.insert
        }
    }
}
