package org.iosclone.keyboard.layout

import android.text.InputType

/**
 * The big-digit pad for fields that only take numbers, like the iPhone's: 1–9 in three
 * columns, 0 under them with ⌫ beside it, and a last row with ABC (back to the letters), the
 * extra signs the field takes, and its action (Done, Next, Search…).
 *
 * As tall as the normal keyboard, so nothing jumps when moving between fields.
 */
object NumberPad {
    enum class Kind { DIGITS, DECIMAL, SIGNED, SIGNED_DECIMAL, PHONE, DATE }

    /** The pad for a field, or null when it takes more than numbers. */
    fun kindFor(inputType: Int): Kind? = when (inputType and InputType.TYPE_MASK_CLASS) {
        InputType.TYPE_CLASS_PHONE -> Kind.PHONE
        InputType.TYPE_CLASS_DATETIME -> Kind.DATE
        InputType.TYPE_CLASS_NUMBER -> {
            val decimal = inputType and InputType.TYPE_NUMBER_FLAG_DECIMAL != 0
            val signed = inputType and InputType.TYPE_NUMBER_FLAG_SIGNED != 0
            when {
                decimal && signed -> Kind.SIGNED_DECIMAL
                decimal -> Kind.DECIMAL
                signed -> Kind.SIGNED
                else -> Kind.DIGITS
            }
        }
        else -> null
    }

    /** The letters under a digit, as on a phone's keypad. */
    fun letters(digit: String): String? = when (digit) {
        "2" -> "ABC"; "3" -> "DEF"; "4" -> "GHI"; "5" -> "JKL"
        "6" -> "MNO"; "7" -> "PQRS"; "8" -> "TUV"; "9" -> "WXYZ"
        else -> null
    }

    private fun key(s: String, vararg more: String) = KeyDefinition(code = s.codePointAt(0), label = s, accents = if (more.isEmpty()) emptyList() else listOf(s, *more))
    private val abc get() = KeyDefinition(code = -1, label = "ABC", keyType = KeyType.SWITCH_ALPHA)
    private val delete get() = KeyDefinition(code = -5, label = "⌫", keyType = KeyType.DELETE)
    private val action get() = KeyDefinition(code = -4, label = "↵", keyType = KeyType.RETURN)
    /** An empty place: takes room, but nothing is drawn or typed there. */
    private val blank get() = KeyDefinition(code = 0, label = "")

    /** [short]: landscape phones, where a fifth row would be too thin; the extras move to a fourth column. */
    fun rows(kind: Kind, short: Boolean): List<List<KeyDefinition>> {
        fun digits(from: Int) = (from until from + 3).map { key(it.toString()) }
        val corner = when (kind) {
            Kind.DIGITS -> blank
            Kind.DECIMAL, Kind.SIGNED_DECIMAL -> key(".", ",")
            Kind.SIGNED -> key("-", "+")
            Kind.PHONE -> key("+", ",", ";")
            Kind.DATE -> key("/", ".")
        }
        val extras = when (kind) {
            Kind.SIGNED_DECIMAL -> listOf(key("-", "+"))
            Kind.PHONE -> listOf(key("*"), key("#"))
            Kind.DATE -> listOf(key("-"), key(":"))
            else -> emptyList()
        }
        val zero = key("0")
        if (short) return listOf(
            digits(1) + delete,
            digits(4) + (extras.getOrNull(0) ?: blank),
            digits(7) + (extras.getOrNull(1) ?: abc),
            if (extras.size > 1) listOf(corner, zero, abc, action) else listOf(corner, zero, blank, action)
        )
        // The last row lines up with the three columns above: the signs share the middle one.
        val middle = when (extras.size) {
            0 -> emptyList()
            else -> extras.map { it.copy(weight = 1f / extras.size) }
        }
        return listOf(digits(1), digits(4), digits(7), listOf(corner, zero, delete),
            listOf(abc) + middle + action.copy(weight = if (extras.isEmpty()) 2f else 1f))
    }
}
