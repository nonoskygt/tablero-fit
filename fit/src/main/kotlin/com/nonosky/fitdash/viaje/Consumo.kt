package com.nonosky.fitdash.viaje

import com.nonosky.fitdash.Vivo
import com.nonosky.fitdash.obd.Pids
import com.nonosky.fitdash.obd.Sensor

/**
 * Cuanta gasolina se esta gastando, sin sensor de flujo. Puro.
 *
 * Aire que entra = carga absoluta x cilindrada x RPM (asi define la norma SAE
 * J1979 esa carga); si el carro no la da, presion y temperatura de admision.
 * Gasolina = ese aire entre 14.7, por la mezcla pedida y las correcciones. Es un
 * calculo, no una medida: siempre se enseña con "≈".
 */
object Consumo {
    sealed interface Estado
    class Falta(val motivo: String) : Estado
    /** Rueda con el pedal suelto: el motor no inyecta. [seguro] = lo dice la mezcla. */
    class Corte(val seguro: Boolean) : Estado
    /** [mpg] null = detenido. Galones y millas de Estados Unidos. */
    class Gasto(val galHora: Double, val mpg: Double?) : Estado

    val APAGADO = Falta("motor apagado")
    const val MILLAS_POR_KM = 0.621371
    private const val GRAMOS_POR_GALON = 0.745 * 3785.41
    /** Densidad del aire que usa la norma, g/L. */
    private const val AIRE_NORMA = 1.184
    private const val LLENADO = 0.80

    fun calcular(litros: Double, pedalReposo: Double?, ahora: Long, dato: (Sensor) -> Vivo.Dato?): Estado {
        fun de(s: Sensor, edadMs: Long) = dato(s)?.takeIf { ahora - it.relojMs <= edadMs }
        val rpm = de(Pids.RPM, RAPIDO_MS) ?: return Falta("sin RPM")
        val vel = de(Pids.VELOCIDAD, RAPIDO_MS) ?: return Falta("sin velocidad")
        if (rpm.valor < 300) return APAGADO
        val carga = de(Pids.CARGA_ABS, RAPIDO_MS)
        val presion = de(Pids.MAP, RAPIDO_MS)
        val aire = carga ?: presion ?: return Falta("sin carga del motor")
        // Con tantas perdidas, dos datos pueden ser de momentos distintos del manejo.
        val tiempos = listOf(rpm.relojMs, vel.relojMs, aire.relojMs)
        if (tiempos.max() - tiempos.min() > JUNTOS_MS) return Falta("datos muy separados")

        val rodando = vel.valor > 15 && rpm.valor > 1_200
        if (rodando && (de(Pids.MEZCLA, JUNTOS_MS)?.valor ?: 1.0) >= 1.7) return Corte(true)
        val pedal = de(Pids.PEDAL, JUNTOS_MS)?.valor
        if (rodando && pedal != null && pedalReposo != null && pedal <= pedalReposo + 1) return Corte(false)

        val ciclos = rpm.valor / 120
        val gramos = if (carga != null) AIRE_NORMA * litros * carga.valor / 100 * ciclos else {
            val kelvin = 273.15 + (de(Pids.AIRE, LENTO_MS)?.valor ?: return Falta("sin temperatura del aire"))
            presion!!.valor * litros / (8.314 * kelvin) * 28.97 * LLENADO * ciclos
        }
        val corto = de(Pids.AJUSTE_CORTO, LENTO_MS)?.valor; val largo = de(Pids.AJUSTE_LARGO, LENTO_MS)?.valor
        // Las correcciones llevan de lo pedido a lo inyectado; si faltan, vale lo medido en el escape.
        val mezcla = if (corto != null && largo != null) (de(Pids.LAMBDA_PEDIDA, LENTO_MS)?.valor ?: 1.0) / (1 + (corto + largo) / 100)
            else de(Pids.MEZCLA, RAPIDO_MS)?.valor ?: de(Pids.LAMBDA_PEDIDA, LENTO_MS)?.valor ?: 1.0
        val galHora = gramos / (14.7 * mezcla) * 3600 / GRAMOS_POR_GALON
        if (galHora <= 0.02 || galHora > 20) return Falta("cálculo imposible")
        return Gasto(galHora, if (vel.valor < 5) null else vel.valor * MILLAS_POR_KM / galHora)
    }

    private const val RAPIDO_MS = 8_000L
    private const val JUNTOS_MS = 6_000L
    private const val LENTO_MS = 90_000L

    /**
     * Suma lo gastado, para saber cuanto rinde DE VERDAD en el trafico de todos los
     * dias. Lo gastado detenido va aparte, con cero metros.
     */
    class Acumulador {
        private var gal = 0.0; private var metros = 0.0; private var ms = 0L
        private var quietoGal = 0.0

        fun sumar(e: Estado, velKmh: Double?, pasaronMs: Long) {
            val dt = pasaronMs.coerceIn(0, 10_000)
            val gh = when (e) { is Gasto -> e.galHora; is Corte -> if (e.seguro) 0.0 else return; is Falta -> return }
            val v = velKmh ?: return
            if (v < DETENIDO_KMH) quietoGal += gh * dt / 3_600_000
            else { gal += gh * dt / 3_600_000; metros += v * dt / 3_600 }
            ms += dt
        }

        /**
         * Galones y metros, andando y detenido, cuando ya junto un minuto; si no, nada.
         * [ya] = se apago: lo ultimo es de este viaje, no del que sigue.
         */
        fun sacar(ya: Boolean = false): List<Pair<Double, Double>> {
            if (ms < 60_000 && !ya) return emptyList()
            return listOf(gal to metros, quietoGal to 0.0).filter { it.first > 0 }.also { gal = 0.0; quietoGal = 0.0; metros = 0.0; ms = 0 }
        }
    }

    private const val DETENIDO_KMH = 5.0
}
