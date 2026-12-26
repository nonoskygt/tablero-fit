package com.nonosky.fitdash.obd

/**
 * Codigos de falla: de la respuesta cruda del ELM327 a la lista.
 *
 * Todo puro, para probarlo sin carro. Sirve para linea K y para CAN, porque del
 * Fit no se sabe cual usa:
 *
 *  - Linea K: `43 0301 0171 0000`, tres codigos por linea, rellenos con 0000;
 *    si hay mas, varias lineas y cada una repite el `43`.
 *  - CAN: `43 02 0301 0171`, con un byte de cuenta delante; si no cabe, viene
 *    partido: `00A`, `0:4304...`, `1:...`.
 *
 * NO se distinguen por el largo: hay clones que entregan la trama CAN con su
 * relleno (`43 00 55 55 55 55 55`), y leida como linea K daria codigos que no
 * existen. Por eso hay que decir con que protocolo se hablo.
 */
object Dtc {

    enum class Tipo(val modo: String, val prefijo: String) {
        ALMACENADOS("03", "43"),
        /** Vistos una vez: la computadora espera a verlos otra para encender la luz. */
        PENDIENTES("07", "47"),
        /** Solo los quita la computadora cuando comprueba la reparación. */
        PERMANENTES("0A", "4A"),
    }

    /** Dos bytes a `P0301`. Null para 0000, que es relleno. */
    fun decodificar(a: Int, b: Int): String? =
        if (a == 0 && b == 0) null
        else "%c%d%X%02X".format("PCBU"[(a shr 6) and 3], (a shr 4) and 3, a and 0x0F, b and 0xFF)

    /**
     * Los codigos, o null si la computadora NO contesto a la pregunta. Nunca se
     * confunden: una lista vacia es "dijo que no hay", null es "no se sabe".
     *
     * @param can null = no se sabe el protocolo: solo vale si da igual cual sea.
     */
    fun leer(crudo: String?, tipo: Tipo, can: Boolean?): List<String>? {
        if (can == null) return leer(crudo, tipo, true).takeIf { it == leer(crudo, tipo, false) }
        val mensajes = Mensajes.completos(crudo, tipo.prefijo) ?: return null
        return mensajes.flatMap { m ->
            val bytes = m.drop(2).chunked(2).filter { it.length == 2 }.map { it.toInt(16) }
            // En CAN manda la cuenta: lo que sobra es relleno, y si falta, no se sabe.
            val utiles = if (!can) bytes else {
                val n = (bytes.firstOrNull() ?: return null) * 2
                bytes.drop(1).take(n).also { if (it.size < n) return null }
            }
            if (utiles.size % 2 == 1) return null   // linea cortada
            utiles.chunked(2).mapNotNull { decodificar(it[0], it[1]) }
        }.distinct()
    }
}

/** Arma los mensajes del adaptador, vengan en una linea o partidos (ISO-TP). */
object Mensajes {
    private val BANNERS = Regex("BUS ?INIT: ?\\.*|SEARCHING\\.*|OK(?=[ 0-9])")

    /**
     * Los que empiezan con [prefijo], en hexadecimal y con el prefijo. Null si
     * no hay ninguno, o si a uno partido le falta un trozo: saldria un valor
     * corto con pinta de bueno. Los de una linea pueden traer relleno al final.
     */
    fun completos(crudo: String?, prefijo: String): List<String>? {
        val lineas = crudo.orEmpty().uppercase().lines()
            .map { BANNERS.replace(it, "").filterNot { c -> c == ' ' || c == '>' } }
            .filter { it.isNotEmpty() }
        val mensajes = lineas.filter { esHex(it) && it.startsWith(prefijo) }.toMutableList()

        // Partido: una linea con el largo en bytes y luego los trozos numerados.
        val trozos = lineas.filter { it.length > 2 && it[1] == ':' && esHex(it.removeRange(1, 2)) }
        if (trozos.isNotEmpty()) {
            val largo = lineas.firstOrNull { it.length == 3 && esHex(it) }?.toInt(16)
            val todo = trozos.joinToString("") { it.drop(2) }
            val enOrden = trozos.withIndex().all { (i, t) -> t[0].digitToInt(16) == i % 16 }
            if (largo == null || !enOrden || todo.length < largo * 2 || !todo.startsWith(prefijo)) return null
            mensajes += todo.take(largo * 2)
        }
        return mensajes.ifEmpty { null }
    }

    /** `7F 04 22`: el carro entendio la pregunta al [modo] y dijo que no. @return el motivo. */
    fun negativa(crudo: String?, modo: String): Int? = crudo.orEmpty().uppercase().lines()
        .map { it.replace(" ", "") }.firstOrNull { it.startsWith("7F$modo") && it.length >= 6 && esHex(it.substring(4, 6)) }
        ?.substring(4, 6)?.toInt(16)

    fun bytes(hex: String) = IntArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16) }

    private fun esHex(s: String) = s.all { it in '0'..'9' || it in 'A'..'F' }
}

/** Lo que salio de una lectura de codigos. En las listas, null = no contesto. */
data class LecturaDtc(
    val almacenados: List<String>?,
    val pendientes: List<String>?,
    /** Luz del motor encendida, y cuantos codigos dice tener. */
    val luz: Boolean?,
    val cuenta: Int?,
)
