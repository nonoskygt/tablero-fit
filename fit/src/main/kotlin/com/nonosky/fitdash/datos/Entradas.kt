package com.nonosky.fitdash.datos

/** Lo que se teclea en Gasolina, a enteros exactos. Null = no es valido. */
object Entradas {
    /** Tope holgado para atajar un punto olvidado (10.5 tecleado 105). */
    const val GALONES_MAX = 30
    const val PRECIO_MAX = 200

    /** Galones en milesimas. */
    fun galones(t: String): Long? = entero(t, 3)?.takeIf { it in 1..GALONES_MAX * 1000L }

    /** Precio por galon, en centavos. */
    fun precio(t: String): Long? = entero(t, 2)?.takeIf { it in 100..PRECIO_MAX * 100L }

    private fun entero(t: String, decimales: Int): Long? =
        t.takeIf { Regex("\\d{1,4}(\\.\\d{0,$decimales})?").matches(it) }
            ?.toBigDecimal()?.movePointRight(decimales)?.toLong()

    fun teclear(t: String, c: Char, decimales: Int): String = when {
        c == '⌫' -> t.dropLast(1)
        c == '.' -> if ('.' in t) t else t.ifEmpty { "0" } + "."
        '.' in t && t.substringAfter('.').length >= decimales -> t
        '.' !in t && t.length >= 3 -> t
        else -> if (t == "0") "$c" else t + c
    }
}
