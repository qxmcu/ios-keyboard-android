package org.iosclone.keyboard.dictionary

import org.iosclone.keyboard.layout.KeyDefinition
import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.layout.KeyboardLayout
import org.iosclone.keyboard.layout.KeyboardMode
import kotlin.math.ln

/**
 * Key hitboxes that follow the word, like iOS: a tap between two letters goes to the one the
 * word more likely needs next (issue #16; from Esensats' PR #23).
 *
 *     score(key) = ln P(touch | key) + weight · ln P(key | what's typed so far)
 *
 * Only letters within [MARGIN] of the finger compete, so a tap on the middle of a key always
 * types that key. The predictions are asked for only when a tap really is between keys.
 */
object PredictiveHitResolver {
    /** How much the word counts against the finger (tuned with PredictiveTapsReport). */
    const val WEIGHT = 0.5
    /** How far outside a letter key (part of its width) a tap can still belong to it. */
    const val MARGIN = 0.2f
    /** Chance given to letters the predictions don't list: names and new words must stay typable. */
    const val FLOOR = 0.01

    private val channel = NoisyChannel()

    fun resolve(layout: KeyboardLayout, x: Float, y: Float, weight: Double = WEIGHT, margin: Float = MARGIN, floor: Double = FLOOR,
                probabilities: () -> Map<Char, Double>?): KeyDefinition? {
        val hit = layout.findKeyAt(x, y) ?: return null
        if (layout.mode != KeyboardMode.LOWERCASE && layout.mode != KeyboardMode.UPPERCASE && layout.mode != KeyboardMode.CAPS_LOCK) return hit
        val letter = letterOf(hit) ?: return hit
        val reach = hit.bounds.width() * margin
        var others: ArrayList<KeyDefinition>? = null
        for (row in layout.rows) for (key in row) {
            if (key === hit) continue
            val b = key.bounds
            if (maxOf(b.left - x, x - b.right) > reach || maxOf(b.top - y, y - b.bottom) > reach || letterOf(key) == null) continue
            (others ?: ArrayList<KeyDefinition>(3).also { others = it }) += key
        }
        val near = others ?: return hit
        val p = probabilities()?.takeIf { it.isNotEmpty() } ?: return hit
        val kw = channel.keyWidth(layout.keyMatrix).takeIf { it > 0f } ?: return hit
        val touch = TouchPoint(letter, x, y)
        fun score(key: KeyDefinition): Double {
            val c = letterOf(key)!!
            return weight * ln(maxOf(p[c] ?: 0.0, floor)) - channel.touchCost(touch, c, layout.keyMatrix, kw)
        }
        val best = near.maxByOrNull { score(it) }!!
        return if (score(best) > score(hit)) best else hit
    }

    private fun letterOf(key: KeyDefinition): Char? =
        if (key.keyType == KeyType.CHARACTER && key.label.length == 1 && key.label[0].isLetter()) key.label[0].lowercaseChar() else null
}
