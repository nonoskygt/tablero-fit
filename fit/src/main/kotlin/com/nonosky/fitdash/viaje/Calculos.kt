package com.nonosky.fitdash.viaje

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** Metros entre dos coordenadas (haversine). */
fun metros(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2).let { it * it } +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).let { it * it }
    return 2 * 6_371_000.0 * asin(sqrt(a.coerceAtMost(1.0)))
}

/**
 * Convierte posiciones GPS en metros recorridos, sin sumar estando parado.
 *
 * Un GPS quieto no da siempre el mismo punto: baila decenas de metros, y
 * sumarlos hace kilometros falsos en un semaforo. Aqui hay un ancla —el ultimo
 * punto bueno— y solo se avanza cuando de verdad se salio de ella.
 */
class FiltroGps {

    /** [velMs] = velocidad que midio el propio GPS (Doppler), si la dio. */
    data class Muestra(val relojMs: Long, val lat: Double, val lon: Double, val precM: Double, val velMs: Double?)

    /** Punto que hay que guardar, con los metros que suma. */
    data class Avance(val m: Muestra, val metros: Double)

    /** Donde se dio por bueno el carro la ultima vez. */
    var ancla: Muestra? = null
        private set

    private var saltos = 0

    /** Seguir desde donde iba el viaje que corto la corriente. */
    fun sembrar(m: Muestra) { ancla = m }

    /**
     * @param velObdKmh velocidad del carro por OBD si es de ahora; 0 = parado seguro.
     * @return null si la muestra no mueve el carro.
     */
    fun pasar(m: Muestra, velObdKmh: Int?): Avance? {
        if (m.precM <= 0 || m.precM > PREC_MAX_M) return null
        if (m.lat == 0.0 && m.lon == 0.0) return null
        val a = ancla ?: return Avance(m, 0.0).also { ancla = m }
        val d = metros(a.lat, a.lon, m.lat, m.lon)
        val seg = (m.relojMs - a.relojMs) / 1000.0
        if (seg <= 0) return null
        // Un salto imposible es un error del GPS y se ignora. Pero si insiste, la
        // equivocada era el ancla: se cambia sin sumar el salto.
        if (d / seg > VEL_MAX_MS) {
            if (++saltos < SALTOS_MAX) return null
            saltos = 0
            ancla = m
            return Avance(m, 0.0)
        }
        saltos = 0
        if (velObdKmh == 0) return null

        val enMarcha = (velObdKmh ?: 0) > 0 || (m.velMs ?: 0.0) >= VEL_MIN_MS
        // Sin velocidad que lo confirme se pide salir bien lejos del ancla: asi
        // el trafico a vuelta de rueda tambien termina contando.
        val minimo = if (enMarcha) max(PASO_M, m.precM * 0.5) else max(PASO_QUIETO_M, 3 * m.precM)
        if (d < minimo) return null
        ancla = m
        return Avance(m, d)
    }

    companion object {
        const val PREC_MAX_M = 35.0
        const val PASO_M = 12.0
        const val PASO_QUIETO_M = 60.0
        const val SALTOS_MAX = 5
        const val VEL_MIN_MS = 1.2
        const val VEL_MAX_MS = 55.0   // ~200 km/h
    }
}

/**
 * ¿Cuanto de este intervalo estuvo encendido el motor?
 *
 * Medido = el OBD dijo RPM > 0. Sin dato del OBD solo se puede estimar: se
 * cuenta mientras el carro se mueve, y se guarda aparte, nunca mezclado.
 */
object MotorEncendido {
    enum class Estado { MEDIDO, ESTIMADO, NO }

    /**
     * [rpmEdadMs] y [movimientoEdadMs]: hace cuanto fue. Null = nunca. [voltaje]
     * es lo que dice [VoltajeMotor]: solo cuenta si no hay RPM.
     */
    fun estado(rpm: Int?, rpmEdadMs: Long?, movimientoEdadMs: Long?, voltaje: Boolean? = null): Estado = when {
        rpm != null && rpmEdadMs != null && rpmEdadMs <= RPM_VALE_MS ->
            if (rpm > 0) Estado.MEDIDO else Estado.NO
        voltaje == true -> Estado.ESTIMADO
        movimientoEdadMs != null && movimientoEdadMs <= MOVIMIENTO_VALE_MS -> Estado.ESTIMADO
        else -> Estado.NO
    }

    /** Giraba, y hace poco que no se sabe: puede ser solo que se pierden respuestas. */
    fun enDuda(rpm: Int?, rpmEdadMs: Long?) = rpm != null && rpm > 0 && rpmEdadMs != null && rpmEdadMs in RPM_VALE_MS + 1..DUDA_MS

    /** Apagado de verdad, y no que se perdio el OBD: RPM en cero o, si no contesta, voltaje de bateria sola. */
    fun apagado(rpm: Int?, rpmEdadMs: Long?, voltaje: Boolean?): Boolean =
        if (rpm != null && rpmEdadMs != null && rpmEdadMs <= DUDA_MS) rpm == 0 else voltaje == false

    /** Un hueco largo es que el radio estuvo dormido: ese tiempo no se cuenta. */
    fun intervalo(dtMs: Long): Long = if (dtMs in 1..HUECO_MS) dtMs else 0

    const val RPM_VALE_MS = 10_000L
    const val DUDA_MS = 60_000L
    const val MOVIMIENTO_VALE_MS = 60_000L
    const val HUECO_MS = 20_000L
}

/**
 * ¿Carga el alternador? Segun el voltaje que mide el adaptador, que contesta
 * casi siempre aunque el carro calle. En este Fit: 12.4 a 12.8 V apagado, 14.3 a
 * 14.6 V en marcha. Es un apoyo: el alternador de Honda a ratos descansa.
 */
class VoltajeMotor {
    private val ultimas = ArrayDeque<Pair<Long, Double>>()

    @Synchronized fun anotar(v: Double, crono: Long) {
        ultimas.addLast(crono to v)
        if (ultimas.size > SEGUIDAS) ultimas.removeFirst()
    }

    /** true = en marcha, false = apagado, null = no se sabe. Pide varias seguidas. */
    @Synchronized fun girando(crono: Long): Boolean? {
        if (ultimas.size < SEGUIDAS || crono - ultimas.first().first > VALE_MS) return null
        return if (ultimas.all { it.second >= EN_MARCHA }) true else if (ultimas.all { it.second <= APAGADO }) false else null
    }

    companion object {
        const val EN_MARCHA = 13.5
        const val APAGADO = 13.0
        private const val SEGUIDAS = 3
        private const val VALE_MS = 240_000L
    }
}

/**
 * La hora, sin fiarse del radio: estos aparatos pueden encender con la fecha
 * mal hasta que el GPS o la red la corrigen.
 *
 * Corre sobre el reloj de "tiempo desde que encendio", que no da saltos.
 */
class Reloj(private val encendidoMs: () -> Long, private val sistemaMs: () -> Long) {

    private var base = sistemaMs() - encendidoMs()
    private var porGps = false

    @Synchronized fun ahora(): Long = base + encendidoMs()

    /** [ultimaEscrita]: si el reloj dice menos que lo ya grabado, esta atrasado. */
    @Synchronized fun confiable(ultimaEscrita: Long): Boolean =
        porGps || ahora() >= max(FECHA_MINIMA_MS, ultimaEscrita - TOLERANCIA_MS)

    /** @return cuanto se movio la hora (0 = estaba bien). */
    @Synchronized fun porGps(gpsMs: Long): Long {
        // Los GPS viejos dan la fecha 19 años atras (vuelta del contador de semanas).
        if (gpsMs < FECHA_MINIMA_MS) return 0
        porGps = true
        return mover(gpsMs)
    }

    /** Por si la red corrigio la hora del radio. El GPS, si ya hablo, manda. */
    @Synchronized fun porSistema(): Long =
        if (porGps || sistemaMs() < FECHA_MINIMA_MS) 0 else mover(sistemaMs())

    private fun mover(verdaderaMs: Long): Long {
        val delta = verdaderaMs - ahora()
        if (delta in -TOLERANCIA_MS..TOLERANCIA_MS) return 0
        base += delta
        return delta
    }

    companion object {
        const val FECHA_MINIMA_MS = 1_796_083_200_000L   // 2026-12-01
        const val TOLERANCIA_MS = 60_000L
    }
}

/** La altura sobre el nivel del mar que el GPS manda en `$..GGA`, o null. */
fun altitudGga(nmea: String): Double? {
    val c = nmea.substringBefore('*').split(',')
    if (c.size < 11 || c[0].length < 6 || !c[0].endsWith("GGA") || c[6].isEmpty() || c[6] == "0" || c[10] != "M") return null
    return c[9].toDoubleOrNull()?.takeIf { it in -500.0..9_000.0 }
}

/**
 * Cuando se tomo una posicion, en tiempo desde el encendido. Hay GPS que ahi
 * ponen la hora de calendario: si no es de hace un momento, vale la de llegada.
 */
fun cronoDelFix(declarado: Long, ahora: Long): Long = if (ahora - declarado in 0..10_000) declarado else ahora
