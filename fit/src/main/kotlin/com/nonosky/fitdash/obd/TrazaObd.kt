package com.nonosky.fitdash.obd

/**
 * Lo que se dijo con el adaptador: orden, respuesta cruda y milisegundos.
 * Escribe todo al conectar y alrededor de cada falla; si todo va bien, calla y
 * solo recuerda lo ultimo. `adb logcat -s ObdTraza`.
 */
class TrazaObd(private val ahora: () -> Long = { System.nanoTime() / 1_000_000 }, private val escribir: (String) -> Unit) {
    private val ultimos = ArrayDeque<String>()
    private var cupo = 0
    private var ultimaFalla: Long? = null

    fun conexion() { cupo = AL_CONECTAR; ultimos.clear(); escribir("--- conectado") }

    fun nota(texto: String) = escribir("--- $texto")

    fun anotar(orden: String, respuesta: String?, ms: Long) {
        val l = "${escapar(orden)} -> ${respuesta?.let { "\"" + escapar(it) + "\"" } ?: "SIN TERMINAR"} ($ms ms)"
        if (cupo > 0) { cupo--; escribir(l); return }
        ultimos.addLast(l)
        if (ultimos.size > RECORDADOS) ultimos.removeFirst()
        if (respuesta == null) falla("no terminó de contestar")
    }

    /** Suelta lo recordado y deja escribir lo que sigue, una vez cada [CADA_MS]. */
    fun falla(motivo: String) {
        val t = ahora()
        ultimaFalla?.let { if (t - it < CADA_MS) return }
        ultimaFalla = t
        escribir("--- $motivo")
        ultimos.forEach(escribir)
        ultimos.clear()
        cupo = maxOf(cupo, TRAS_FALLA)
    }

    private fun escapar(s: String) = buildString {
        for (c in s) when {
            c == '\r' -> append("\\r")
            c == '\n' -> append("\\n")
            c in ' '..'~' -> append(c)
            else -> append("\\x%02X".format(c.code))
        }
    }

    private companion object {
        const val AL_CONECTAR = 160
        const val TRAS_FALLA = 40
        const val RECORDADOS = 30
        const val CADA_MS = 30_000L
    }
}
