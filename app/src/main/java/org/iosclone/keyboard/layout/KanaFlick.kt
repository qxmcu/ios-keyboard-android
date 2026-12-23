package org.iosclone.keyboard.layout

/**
 * The iPhone's Japanese "Kana" keyboard: twelve big keys, one per row of the kana table. A tap
 * types the middle kana (あ), a flick to the left, up, right or down the other four (い う え お).
 */
object KanaFlick {
    const val LEFT = "←"
    const val RIGHT = "→"
    /** Goes through the forms of the kana just typed: つ → っ → づ, は → ば → ぱ. */
    const val FORMS = "゛゜小"

    /** Middle kana → what a flick left, up, right and down types ("" = nothing there). */
    private val FLICKS = mapOf(
        "あ" to "いうえお", "か" to "きくけこ", "さ" to "しすせそ", "た" to "ちつてと", "な" to "にぬねの", "は" to "ひふへほ",
        "ま" to "みむめも", "や" to "「ゆ」よ", "ら" to "りるれろ", "わ" to "をんー〜", "、" to "。？！…"
    )

    /** Each group is a circle: the forms key moves to the next one. */
    private val CIRCLES = listOf(
        "あぁ", "いぃ", "うぅゔ", "えぇ", "おぉ", "かが", "きぎ", "くぐ", "けげ", "こご", "さざ", "しじ", "すず", "せぜ", "そぞ",
        "ただ", "ちぢ", "つっづ", "てで", "とど", "はばぱ", "ひびぴ", "ふぶぷ", "へべぺ", "ほぼぽ", "やゃ", "ゆゅ", "よょ", "わゎ"
    )

    fun nextForm(c: Char): Char? = CIRCLES.firstOrNull { c in it }?.let { it[(it.indexOf(c) + 1) % it.length] }

    /** 0 = the key itself, 1 left, 2 up, 3 right, 4 down. */
    fun direction(dx: Float, dy: Float, far: Float): Int = when {
        kotlin.math.hypot(dx, dy) < far -> 0
        kotlin.math.abs(dx) >= kotlin.math.abs(dy) -> if (dx < 0) 1 else 3
        else -> if (dy < 0) 2 else 4
    }

    /** What [label]'s key types for a flick in [direction] (nothing there: the key's own kana). */
    fun typed(label: String, direction: Int): String =
        if (direction == 0) label else FLICKS[label]?.getOrNull(direction - 1)?.toString() ?: label

    fun flicks(label: String): List<String>? = FLICKS[label]?.map { it.toString() }

    private fun key(s: String) = KeyDefinition(code = s.codePointAt(0), label = s)
    private fun side(s: String) = KeyDefinition(code = s.codePointAt(0), label = s, weight = SIDE)

    /** [globe] and [emoji]: those buttons sit in the keys when there is no bar under them. */
    fun rows(globe: Boolean, emoji: Boolean): List<List<KeyDefinition>> {
        val space = KeyDefinition(code = 32, label = "space", keyType = KeyType.SPACE, weight = SIDE)
        val numbers = KeyDefinition(code = -2, label = "123", keyType = KeyType.SWITCH_NUMERIC, weight = SIDE)
        val globeKey = KeyDefinition(code = -6, label = "🌐", keyType = KeyType.GLOBE, weight = SIDE)
        val emojiKey = KeyDefinition(code = -7, label = "😀", keyType = KeyType.EMOJI, weight = SIDE)
        val left = when {
            globe && emoji -> listOf(side(RIGHT), numbers, globeKey, emojiKey)
            globe || emoji -> listOf(side(LEFT), side(RIGHT), numbers, if (globe) globeKey else emojiKey)
            else -> listOf(side(LEFT), side(RIGHT), numbers, side("ー"))
        }
        return listOf(
            listOf(left[0], key("あ"), key("か"), key("さ"), KeyDefinition(code = -5, label = "⌫", keyType = KeyType.DELETE, weight = SIDE)),
            listOf(left[1], key("た"), key("な"), key("は"), space),
            listOf(left[2], key("ま"), key("や"), key("ら"), KeyDefinition(code = -4, label = "↵", keyType = KeyType.RETURN, weight = SIDE)),
            // Return is two rows tall: the last place of this row belongs to it.
            listOf(left[3], key(FORMS), key("わ"), key("、"), KeyDefinition(code = 0, label = "", weight = SIDE))
        )
    }

    private const val SIDE = 0.86f
}
