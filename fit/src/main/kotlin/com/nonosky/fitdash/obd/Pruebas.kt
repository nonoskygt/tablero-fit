package com.nonosky.fitdash.obd

import java.util.Locale

/** Las pruebas que la computadora se hace sola. Puro: de bytes a palabras. */
object Pruebas {

    /** [lista] null = este carro no hace esa prueba. */
    class Monitor(val nombre: String, val lista: Boolean)

    private val CONTINUOS = listOf("Fallas de encendido", "Sistema de gasolina", "Componentes")
    private val OTROS = listOf("Catalizador", "Catalizador calentado", "Vapores (EVAP)", "Aire secundario", "Refrigerante del A/C", "Sensor de oxígeno", "Calentador del sensor", "EGR / VVT")

    /** Los cuatro bytes del 0101 o del 0141. Solo salen los que el carro dice tener. */
    fun monitores(b: IntArray): List<Monitor> =
        CONTINUOS.mapIndexedNotNull { i, n -> Monitor(n, b[1] shr (i + 4) and 1 == 0).takeIf { b[1] shr i and 1 == 1 } } +
            OTROS.mapIndexedNotNull { i, n -> Monitor(n, b[3] shr i and 1 == 0).takeIf { b[2] shr i and 1 == 1 } }

    class Medida(val mid: Int, val tid: Int, val valor: String, val limites: String, /** null = todavia sin resultado. */ val pasa: Boolean?)

    /**
     * Un mensaje del modo 06 en CAN, ya con el largo exacto: grupos de 9 bytes
     * MID TID UAS valor minimo maximo. Null si no cuadra.
     */
    fun medidas(hex: String): List<Medida>? {
        val b = Mensajes.bytes(hex).drop(1)
        if (b.isEmpty() || b.size % 9 != 0) return null
        return b.chunked(9).map { r ->
            val (v, min, max) = listOf(3, 5, 7).map { i -> (r[i] * 256 + r[i + 1]).let { if (r[2] >= 0x80) it.toShort().toInt() else it } }
            val u = UNIDADES[r[2]]
            fun mostrar(n: Int) = if (u == null) "$n" else "%.${u.decimales}f %s".format(Locale.US, n * u.escala + u.suma, u.nombre).trim()
            Medida(r[0], r[1], mostrar(v), "${mostrar(min)} a ${mostrar(max)}", if (v == 0 && min == 0 && max == 0) null else v in min..max)
        }
    }

    private val MIDS = mapOf(
        0x01 to "Sensor de mezcla (antes del cat.)", 0x02 to "Sensor de oxígeno (tras el cat.)", 0x05 to "Sensor de oxígeno 1, banco 2", 0x06 to "Sensor de oxígeno 2, banco 2",
        0x21 to "Catalizador", 0x22 to "Catalizador, banco 2", 0x31 to "EGR", 0x32 to "EGR, banco 2", 0x35 to "VVT", 0x36 to "VVT, banco 2",
        0x39 to "Vapores: tapa floja o fuga grande", 0x3A to "Vapores: fuga de 0.090\"", 0x3B to "Vapores: fuga de 0.040\"", 0x3C to "Vapores: fuga de 0.020\"", 0x3D to "Vapores: flujo de purga",
        0x41 to "Calentador del sensor 1", 0x42 to "Calentador del sensor 2", 0x71 to "Aire secundario", 0x81 to "Sistema de gasolina", 0x82 to "Sistema de gasolina, banco 2",
        0xA1 to "Fallas de encendido", 0xA2 to "Fallas de encendido, cilindro 1", 0xA3 to "Fallas de encendido, cilindro 2", 0xA4 to "Fallas de encendido, cilindro 3", 0xA5 to "Fallas de encendido, cilindro 4",
    )

    /** El numero crudo va siempre: es lo que pide un mecanico, y lo que no esta en la lista no se adivina. */
    fun nombre(mid: Int, tid: Int) = "${MIDS[mid] ?: "Prueba"} (%02X/%02X)".format(mid, tid)

    private class Unidad(val escala: Double, val nombre: String, val decimales: Int = 2, val suma: Double = 0.0)

    /** Escalas de SAE J1979, comparadas con python-OBD (UnitsAndScaling.py). Las que falten se enseñan en crudo. */
    private val UNIDADES: Map<Int, Unidad> = mapOf(
        0x01 to Unidad(1.0, "", 0), 0x02 to Unidad(0.1, "", 1), 0x03 to Unidad(0.01, ""), 0x04 to Unidad(0.001, "", 3), 0x05 to Unidad(0.0000305, "", 4), 0x06 to Unidad(0.000305, "", 3),
        0x07 to Unidad(0.25, "rpm", 0), 0x08 to Unidad(0.01, "km/h"), 0x09 to Unidad(1.0, "km/h", 0), 0x0A to Unidad(0.122, "mV", 1), 0x0B to Unidad(0.001, "V", 3), 0x0C to Unidad(0.01, "V"),
        0x0D to Unidad(0.00390625, "mA"), 0x0E to Unidad(0.001, "A", 3), 0x0F to Unidad(0.01, "A"), 0x10 to Unidad(1.0, "ms", 0), 0x11 to Unidad(100.0, "ms", 0), 0x12 to Unidad(1.0, "s", 0),
        0x13 to Unidad(0.001, "ohm", 3), 0x14 to Unidad(1.0, "ohm", 0), 0x15 to Unidad(1.0, "kohm", 0), 0x16 to Unidad(0.1, "°C", 1, -40.0), 0x17 to Unidad(0.01, "kPa"), 0x18 to Unidad(0.0117, "kPa"),
        0x19 to Unidad(0.079, "kPa"), 0x1A to Unidad(1.0, "kPa", 0), 0x1B to Unidad(10.0, "kPa", 0), 0x1C to Unidad(0.01, "°"), 0x1D to Unidad(0.5, "°", 1), 0x1E to Unidad(0.0000305, "λ", 3),
        0x1F to Unidad(0.05, "AFR"), 0x20 to Unidad(0.00390625, "", 3), 0x24 to Unidad(1.0, "", 0), 0x27 to Unidad(0.01, "g/s"), 0x28 to Unidad(1.0, "g/s", 0), 0x2F to Unidad(0.01, "%"),
        0x30 to Unidad(0.001526, "%"), 0x34 to Unidad(1.0, "min", 0), 0x35 to Unidad(10.0, "ms", 0), 0x39 to Unidad(0.01, "%", 2, -327.68),
        0x81 to Unidad(1.0, "", 0), 0x82 to Unidad(0.1, "", 1), 0x83 to Unidad(0.01, ""), 0x84 to Unidad(0.001, "", 3), 0x85 to Unidad(0.0000305, "", 4), 0x86 to Unidad(0.000305, "", 3),
        0x8A to Unidad(0.122, "mV", 1), 0x8B to Unidad(0.001, "V", 3), 0x8C to Unidad(0.01, "V"), 0x8D to Unidad(0.00390625, "mA"), 0x8E to Unidad(0.001, "A", 3), 0x90 to Unidad(1.0, "ms", 0),
        0x96 to Unidad(0.1, "°C", 1), 0x99 to Unidad(0.1, "kPa", 1), 0x9C to Unidad(0.01, "°"), 0x9D to Unidad(0.5, "°", 1), 0xA8 to Unidad(1.0, "g/s", 0), 0xAF to Unidad(0.01, "%"), 0xB0 to Unidad(0.003052, "%"),
        0xFC to Unidad(0.01, "kPa"), 0xFD to Unidad(0.001, "kPa", 3), 0xFE to Unidad(0.25, "Pa", 1),
    )

    /** `490201` + texto del modo 09. Sin los rellenos. Null si trae algo que no es texto. */
    fun texto(hex: String, desde: Int): String? {
        val b = Mensajes.bytes(hex.drop(desde)).filter { it != 0 }
        return if (b.isEmpty() || b.any { it !in 0x20..0x7E }) null else b.map { it.toChar() }.joinToString("").trim().ifEmpty { null }
    }
}
