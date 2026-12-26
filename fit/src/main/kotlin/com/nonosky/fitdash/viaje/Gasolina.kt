package com.nonosky.fitdash.viaje

import com.nonosky.fitdash.datos.Carga
import com.nonosky.fitdash.datos.Estimada
import com.nonosky.fitdash.datos.Registro
import com.nonosky.fitdash.datos.Viaje
import java.util.Locale

/**
 * Sigue el nivel del tanque y se da cuenta de cuando echaron gasolina. Puro.
 *
 * Una lectura suelta no dice nada: la gasolina se mueve, el carro se inclina y
 * el adaptador pierde respuestas. Se comparan medianas de varias lecturas con el
 * carro quieto, y una subida solo vale cuando el nivel ya dejo de moverse.
 *
 * [base] es el ultimo nivel estable. Viene de la base de datos: lo normal es
 * apagar, cargar y volver a encender.
 */
class SeguidorNivel(base: Double?) {
    sealed interface Suceso
    /** Nivel nuevo, sin carga: consumo o reacomodo. */
    class Nuevo(val pct: Double) : Suceso
    class Cargo(val antes: Double, val despues: Double) : Suceso

    var base: Double? = base
        private set
    /** La ultima lectura ya esta muy arriba de la base: puede ser una carga. */
    var subiendo = false
        private set

    private class L(val pct: Double, val ms: Long)
    private val quietas = mutableListOf<L>()
    private val todas = mutableListOf<L>()
    private var candidato: L? = null

    fun lectura(pct: Double, quieto: Boolean, crono: Long): Suceso? {
        // Cero exacto es tambien lo que da un flotador desconectado.
        if (pct <= 0.0) return null
        subiendo = base?.let { pct - it >= UMBRAL } ?: false

        todas.removeAll { crono - it.ms > VENTANA_MS }
        todas += L(pct, crono)
        if (todas.size >= ANDANDO) {
            // Andando, la mediana de muchas solo sirve para BAJAR: en un tramo largo sin parar si no se
            // quedaria la base vieja, y la carga siguiente saldria corta.
            val m = mediana(todas)
            todas.clear()
            if (base.let { it != null && m <= it - 3 }) return nuevo(m)
        }
        if (!quieto) return null

        quietas.removeAll { crono - it.ms > VENTANA_MS }
        quietas += L(pct, crono)
        if (quietas.size < QUIETAS) return null
        val orden = quietas.map { it.pct }.sorted()
        quietas.clear()
        val m = orden[QUIETAS / 2]
        if (orden[QUIETAS - 2] - orden[1] > 3) { candidato = null; return null }

        val c = candidato
        if (c == null || Math.abs(m - c.pct) > 1.5) { candidato = L(m, crono); return null }
        val dura = crono - c.ms
        if (dura < ASENTADO_MS) return null
        val b = base ?: return nuevo(m)
        val sube = m - b
        return when {
            sube >= UMBRAL -> { base = m; subiendo = false; Cargo(b, m) }
            sube <= -1 -> nuevo(m)
            // Subida chica: una cuesta o el vaiven. Se acepta solo si se queda.
            sube >= 1 && dura >= ACEPTAR_MS -> nuevo(m)
            else -> null
        }
    }

    private fun nuevo(m: Double): Suceso { base = m; return Nuevo(m) }
    private fun mediana(l: List<L>) = l.map { it.pct }.sorted()[l.size / 2]

    companion object {
        /** Puntos de tanque: un galon, en uno de 10.8. Menos que eso se confunde con una cuesta. */
        const val UMBRAL = 10.0
        const val QUIETAS = 5
        private const val ANDANDO = 17
        private const val VENTANA_MS = 10 * 60_000L
        private const val ASENTADO_MS = 60_000L
        private const val ACEPTAR_MS = 5 * 60_000L
    }
}

/** [cargas] = cuantas confirmadas respaldan [galPorPunto]; 0 = solo la capacidad del tanque. */
class Calibracion(val galPorPunto: Double, val cargas: Int)

/** Cuentas de gasolina. Todo lo que sale de aqui es aproximado y se enseña con "≈". */
object Gasolina {
    /** Ver docs/GASOLINA.md. */
    const val TANQUE_GAL = 10.8
    /** Menos que esto, en un viaje, no se distingue del vaiven. */
    const val RUIDO_PUNTOS = 5.0

    /** Lleno o casi vacio, el flotador topa y no ve todo lo que entro. */
    fun alMenos(antes: Double, despues: Double) = antes <= 5 || despues >= 95

    fun calibrar(cargas: List<Carga>, tanqueGal: Double): Calibracion {
        val nominal = tanqueGal / 100
        val sirven = cargas.mapNotNull { c -> c.estimada?.takeIf { !it.alMenos && it.puntos > 0 }?.let { c.galonesMil / 1000.0 to it.puntos } }
            // Un dedazo o una carga a medias no puede torcer la cuenta.
            .filter { (gal, puntos) -> gal / puntos in nominal * 0.6..nominal * 1.5 }
        if (sirven.isEmpty()) return Calibracion(nominal, 0)
        return Calibracion(sirven.sumOf { it.first } / sirven.sumOf { it.second }, sirven.size)
    }

    /** De una carga confirmada a la siguiente: lo gastado y lo andado. */
    private class Tramo(val desde: Long, val hasta: Long, val gal: Double, val km: Double)

    // Lo gastado son los galones de la bomba, corregidos por lo que cambio el nivel final.
    private fun tramos(cargas: List<Carga>, pendientes: List<Estimada>, galPorPunto: Double, metros: (Long, Long) -> Double): List<Tramo> =
        cargas.sortedBy { it.tMs }.zipWithNext().takeLast(10).mapNotNull { (a, b) ->
            val ea = a.estimada ?: return@mapNotNull null
            val eb = b.estimada ?: return@mapNotNull null
            if (pendientes.any { it.tMs in ea.tMs..eb.tMs }) return@mapNotNull null
            Tramo(ea.tMs, eb.tMs, b.galonesMil / 1000.0 + (ea.despuesPct - eb.despuesPct) * galPorPunto, metros(ea.tMs, eb.tMs) / 1000)
                .takeIf { it.gal >= 1 && it.km >= 20 }
        }

    /** Kilometros por galon, solo entre cargas confirmadas seguidas. Null = todavia no alcanza. */
    fun kmPorGalon(cargas: List<Carga>, pendientes: List<Estimada>, galPorPunto: Double, metros: (Long, Long) -> Double): Double? =
        tramos(cargas, pendientes, galPorPunto, metros).let { t -> if (t.isEmpty()) null else t.sumOf { it.km } / t.sumOf { it.gal } }

    /** Por cuanto multiplicar el gasto calculado para que cuadre con la bomba, y cuantos tanques lo respaldan. */
    fun ajuste(cargas: List<Carga>, pendientes: List<Estimada>, galPorPunto: Double, metros: (Long, Long) -> Double, calculado: (Long, Long) -> Pair<Double, Double>): Pair<Double, Int> {
        val pares = tramos(cargas, pendientes, galPorPunto, metros).mapNotNull { t ->
            val (g, m) = calculado(t.desde, t.hasta)
            // Solo si el calculo vio buena parte del camino.
            if (m / 1000 < t.km * 0.4 || g <= 0) null else t.gal to g / (m / 1000) * t.km
        }.filter { (real, calc) -> real / calc in 0.5..2.0 }
        return if (pares.isEmpty()) 1.0 to 0 else pares.sumOf { it.first } / pares.sumOf { it.second } to pares.size
    }

    /** Todo lo que las pantallas enseñan de gasolina, sacado del registro. */
    class Resumen(
        val calibracion: Calibracion,
        /** Factor del gasto instantaneo, y cuantos tanques confirmados lo respaldan. */
        val ajuste: Double,
        val tanques: Int,
        val kmPorGalon: Double?,
        /** De donde sale [kmPorGalon]. */
        val base: String,
        val ultimoPrecioCent: Long?,
    ) {
        fun galones(pct: Double) = pct * calibracion.galPorPunto
        fun kilometros(pct: Double) = kmPorGalon?.let { it * galones(pct) }
        val centPorKm get() = kmPorGalon?.let { k -> ultimoPrecioCent?.let { it / k } }
    }

    fun resumen(r: Registro, tanqueGal: Double): Resumen {
        val cargas = r.cargas(); val pend = r.pendientes()
        val c = calibrar(cargas, tanqueGal)
        val (f, n) = ajuste(cargas, pend, c.galPorPunto, r::metros, r::consumoEntre)
        val (gal, m) = r.consumoReciente(RECIENTE_M)
        val reciente = if (m >= MINIMO_M && gal > 0) m / 1000 / (gal * f) else null
        val bomba = kmPorGalon(cargas, pend, c.galPorPunto, r::metros)
        return Resumen(
            c, f, n, reciente ?: bomba,
            if (reciente != null) "según últimos ${(m / 1000).toInt()} km" else if (bomba != null) "según tus cargas" else "faltan km propios",
            r.ultimoPrecioCent(),
        )
    }

    /** Lo gastado en un viaje. [como] = de donde sale. */
    class Gasto(val gal: Double, val cent: Long?, val km: Double, val como: String, /** De eso, lo que se fue detenido; null = no se sabe. */ val detenidoGal: Double? = null) {
        val detenidoCent get() = detenidoGal?.let { d -> cent?.let { Math.round(it * d / gal) } }
        val texto get() = "≈ %.2f gal".format(Locale.US, gal)
        val kmPorGalon get() = if (km < 1) null else km / gal
    }

    /**
     * Primero lo calculado con los datos del motor, completado a todo el camino;
     * si el adaptador vio poco, el nivel del tanque; si tampoco, el rendimiento
     * de siempre. Null = no hay con que. [precio] = el de hoy, si nunca hubo una carga.
     */
    fun gasto(r: Registro, v: Viaje, g: Resumen, precio: Long?): Gasto? {
        val km = v.distM / 1000
        // El ultimo minuto se escribe un poco despues de apagar; el viaje siguiente nace mucho mas tarde.
        val hasta = v.finMs?.plus(90_000) ?: Long.MAX_VALUE
        val (calc, m) = r.consumoEntre(v.inicioMs, hasta)
        val quieto = r.consumoDetenido(v.inicioMs, hasta)
        val (gal, como) = when {
            calc > 0 && m / 1000 >= km * 0.4 -> ((calc - quieto) * (if (m > 0) (v.distM / m).coerceAtLeast(1.0) else 1.0) + quieto) * g.ajuste to MOTOR
            else -> r.puntosGastados(v)?.takeIf { it >= RUIDO_PUNTOS }?.let { g.galones(it) to "según el nivel del tanque" }
                ?: g.kmPorGalon?.takeIf { km >= 0.5 }?.let { km / it to "según tu promedio" } ?: return null
        }
        return Gasto(gal, (r.precioEn(v.inicioMs) ?: precio)?.let { Math.round(gal * it) }, km, como, (quieto * g.ajuste).takeIf { como == MOTOR })
    }

    /** Total de cargas tecleadas y automaticas. Una automatica sin precio suma galones, y se dice. */
    fun suma(cargas: List<Carga>, autos: List<Estimada>): String {
        val mil = cargas.sumOf { it.galonesMil } + autos.sumOf { it.galonesMil }
        val cent = cargas.sumOf { it.totalCent } + autos.sumOf { it.totalCent ?: 0 }
        val sinPrecio = autos.count { it.totalCent == null }
        return "%sQ%,.2f · %.1f gal%s".format(Locale.US, if (autos.isEmpty()) "" else "≈ ", cent / 100.0, mil / 1000.0, if (sinPrecio == 0) "" else " ($sinPrecio sin precio)")
    }

    /** Lo que se le dice al dueño cuando el tanque subio. [kmPorGalon] null = todavia no se sabe cuanto gasta este carro. */
    fun aviso(e: Estimada, kmPorGalon: Double?): String {
        val gal = e.galonesMil / 1000.0
        val mas = if (e.alMenos) "al menos " else ""
        val dura = if (kmPorGalon == null) "Cuántos km dura se sabrá después de andar 5 km."
            else "Debería durarte para %s≈ %.0f km.".format(Locale.US, mas, gal * kmPorGalon)
        return "Se echaron %s≈ %.1f galones de gasolina.\n%s\n¡Manejá despacio!".format(Locale.US, mas, gal, dura)
    }

    private const val MOTOR = "según el motor"
    private const val RECIENTE_M = 80_000.0
    private const val MINIMO_M = 5_000.0
}
