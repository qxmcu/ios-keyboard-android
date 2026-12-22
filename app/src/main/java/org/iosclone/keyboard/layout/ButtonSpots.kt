package org.iosclone.keyboard.layout

/** Where a dragged button was let go (Move Buttons). */
sealed interface ButtonDrop {
    /** In the space bar's row, right of [left] (or left of [right] at the start). */
    data class Row(val left: String?, val right: String?) : ButtonDrop
    /** Between letters: [up] rows above the space bar's row, after [index] letters; [before] is another moved button in the same gap. */
    data class Letters(val up: Int, val index: Int, val before: String?) : ButtonDrop
    /** The bar under the keys, 0 = left edge … 4 = right edge. */
    data class Bar(val slot: Int) : ButtonDrop
}

/**
 * Move Buttons (1.7.0): your own places for comma, period, emoji, mic, globe, 123, space and
 * return. Empty = the iOS places. [order] is the space bar row from left to right; [spots]
 * holds the buttons that were moved: "row", "u2:5" (between letters) or "b0" (the bar below).
 */
data class ButtonSpots(val order: List<String> = emptyList(), val spots: Map<String, String> = emptyMap()) {

    val isStandard: Boolean get() = order.isEmpty() && spots.isEmpty()

    fun barSlot(id: String): Int? = spots[id]?.takeIf { it.startsWith("b") }?.drop(1)?.toIntOrNull()?.coerceIn(0, 4)

    /** Moved out of the bar under the keys. */
    fun leavesBar(id: String): Boolean = id in spots && barSlot(id) == null

    fun without(vararg ids: String) = copy(spots = spots - ids.toSet())

    fun move(id: String, to: ButtonDrop): ButtonSpots = when (to) {
        is ButtonDrop.Row -> {
            val full = fullOrder().filter { it != id }.toMutableList()
            val l = full.indexOf(to.left); val r = full.indexOf(to.right)
            full.add(if (l >= 0) l + 1 else if (r >= 0) r else full.size, id)
            ButtonSpots(if (full == DEFAULT_ORDER) emptyList() else full, spots + (id to "row"))
        }
        is ButtonDrop.Letters -> if (id in ROW_ONLY) this else {
            // Buttons that share a gap keep the order they were put in.
            val rest = (spots - id).toList().toMutableList()
            val at = rest.indexOfFirst { it.first == to.before }.let { if (it < 0) rest.size else it }
            rest.add(at, id to "u${to.up}:${to.index}")
            copy(spots = rest.toMap())
        }
        is ButtonDrop.Bar -> if (id in ROW_ONLY) this else copy(spots = spots + (id to "b${to.slot.coerceIn(0, 4)}"))
    }

    private fun fullOrder(): List<String> = (order.filter { it in DEFAULT_ORDER } + DEFAULT_ORDER).distinct()

    class Arranged(val rows: List<List<KeyDefinition>>, val bar: List<Pair<Int, KeyDefinition>>)

    /** The finished rows with every moved button in its place. */
    fun arrange(rows: List<List<KeyDefinition>>, letters: Boolean, barUsable: Boolean): Arranged {
        if (isStandard || rows.size < 2) return Arranged(rows, emptyList())
        val bar = mutableListOf<Pair<Int, KeyDefinition>>()
        val up = mutableListOf<Triple<Int, Int, KeyDefinition>>()
        val stay = mutableListOf<KeyDefinition>()
        for (k in rows.last()) {
            val spot = k.slotId?.let { spots[it] }
            val slot = k.slotId?.let { barSlot(it) }
            val u = spot?.takeIf { it.startsWith("u") }?.drop(1)?.split(':')?.mapNotNull { it.toIntOrNull() }
            when {
                k.slotId in ROW_ONLY -> stay += k
                slot != null && barUsable -> bar += slot to k
                letters && u?.size == 2 && u[0] >= 1 -> up += Triple(u[0], u[1], k)
                else -> stay += k
            }
        }
        // Keys without a place of their own ("/" and "@" in link fields) stay with the key before them.
        val o = fullOrder()
        var rank = 0
        val ranked = stay.map { k -> k.slotId?.let { rank = o.indexOf(it) }; rank to k }
        val out = rows.toMutableList()
        out[rows.lastIndex] = ranked.sortedBy { it.first }.map { it.second }
        val first = if (rows.size >= 5) 1 else 0
        val sequence = spots.keys.toList()
        for ((ri, group) in up.groupBy { (rows.lastIndex - it.first).coerceIn(first, rows.lastIndex - 1) }) {
            val row = rows[ri]
            val min = if (row.first().keyType == KeyType.CHARACTER) 0 else 1
            val max = if (row.last().keyType == KeyType.CHARACTER) row.size else row.size - 1
            val at = group.sortedBy { sequence.indexOf(it.third.slotId) }.groupBy({ it.second.coerceIn(min, max) }, { it.third })
            out[ri] = (0..row.size).flatMap { i -> at[i].orEmpty() + listOfNotNull(row.getOrNull(i)) }
        }
        return Arranged(out, bar)
    }

    override fun toString(): String =
        (listOfNotNull(order.takeIf { it.isNotEmpty() }?.let { "order=" + it.joinToString(",") }) + spots.map { "${it.key}=${it.value}" }).joinToString(";")

    companion object {
        const val SWITCH = "123"; const val GLOBE = "globe"; const val EMOJI = "emoji"; const val MIC = "mic"
        const val COMMA = "comma"; const val SPACE = "space"; const val PERIOD = "period"; const val ZWNJ = "zwnj"; const val MARKS = "marks"; const val RETURN = "return"
        val DEFAULT_ORDER = listOf(SWITCH, GLOBE, EMOJI, MIC, COMMA, SPACE, PERIOD, ZWNJ, MARKS, RETURN)
        /** Too wide for the letter rows and the bar: these move within their own row. */
        val ROW_ONLY = setOf(SWITCH, SPACE, RETURN)
        private val SPOT = Regex("row|b[0-4]|u[1-4]:\\d{1,2}")

        /** Reads a saved or shared value; anything it doesn't know is dropped. */
        fun parse(s: String?): ButtonSpots {
            var order = emptyList<String>()
            val spots = LinkedHashMap<String, String>()
            for (part in s.orEmpty().split(';')) {
                val (k, v) = part.split('=', limit = 2).takeIf { it.size == 2 } ?: continue
                if (k == "order") order = v.split(',').filter { it in DEFAULT_ORDER }.distinct()
                else if (k in DEFAULT_ORDER && SPOT.matches(v) && (k !in ROW_ONLY || v == "row")) spots[k] = v
            }
            return ButtonSpots(order, spots)
        }
    }
}

/** Which buttons the row gets and which stay in the bar under the keys. */
data class ButtonPlan(val emojiInRow: Boolean, val globeInRow: Boolean, val micInRow: Boolean, val barLeft: KeyType?, val barMic: Boolean) {
    companion object {
        /** [below]: Keys Below the Keyboard; [shortLand]: a sideways phone, which has no bar. */
        fun of(spots: ButtonSpots, below: Boolean, emojiPref: Boolean, globePref: Boolean, tools: Boolean, mic: Boolean, multi: Boolean, shortLand: Boolean = false): ButtonPlan {
            // Tools Key: one ⋮ key (in the mic's place) instead of globe, emoji and mic in the row.
            var emoji = !tools && (shortLand || emojiPref || !below)
            // Holding Emoji opens the language menu even without a dedicated globe.
            var globe = !tools && multi && !shortLand && (if (below) !emojiPref else globePref)
            var micRow = tools || (shortLand || !below) && mic
            // Emoji moved into the row: the globe keeps the corner (one keyboard: it opens the menu).
            var left = if (!below) null else if (emojiPref) KeyType.GLOBE else KeyType.EMOJI
            var barMic = mic && below
            if (below && !shortLand) {
                if (left == KeyType.EMOJI && spots.leavesBar(ButtonSpots.EMOJI)) { emoji = true; left = null }
                if (left == KeyType.GLOBE && spots.leavesBar(ButtonSpots.GLOBE)) { globe = true; left = null }
                if (barMic && spots.leavesBar(ButtonSpots.MIC)) { micRow = true; barMic = false }
            }
            return ButtonPlan(emoji, globe, micRow, left, barMic)
        }
    }
}
