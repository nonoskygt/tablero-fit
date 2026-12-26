package com.nonosky.fitdash.ui

import android.content.Context
import android.os.SystemClock
import com.nonosky.fitdash.Vivo
import com.nonosky.fitdash.config.Ajustes
import com.nonosky.fitdash.datos.Suma
import com.nonosky.fitdash.datos.Viaje
import com.nonosky.fitdash.obd.Pids
import com.nonosky.fitdash.obd.Sensor
import com.nonosky.fitdash.viaje.Consumo
import com.nonosky.fitdash.viaje.Gasolina
import com.nonosky.fitdash.viaje.Vtec
import java.util.Locale

/** Todo lo que puede ir en una tarjeta del tablero, y como se enseña. */
class Catalogo(private val c: Context) {
    class Opcion(val id: String, val nombre: String, val explica: String)

    var gasolina: Gasolina.Resumen? = null
    var viaje: Viaje? = null
    var enCurso = false
    var hoy: Suma? = null
    private val vtec = Vtec()

    fun opciones(): List<Opcion> {
        val hay = Vivo.soportados
        val mias = listOfNotNull(
            Opcion("mezcla", "Mezcla", Pids.MEZCLA.explica).takeIf { Pids.MEZCLA.pid in hay },
            Opcion("rpm", "RPM", Pids.RPM.explica),
            Opcion("aire", "Aire de admisión", Pids.AIRE.explica).takeIf { Pids.AIRE.pid in hay },
            Opcion("acelerador", "Acelerador", "Cuánto estás pisando el pedal."),
            Opcion("vtec", "VTEC estimado", "Según las RPM: el carro no lo informa."),
            Opcion("gasolina", "Gasolina", "Nivel del tanque, galones y kilómetros que quedan.").takeIf { Pids.NIVEL.pid in hay },
            Opcion("mpg", "Consumo ahora", "Millas por galón en este momento. Es un cálculo."),
            Opcion("catalizador", "Catalizador", Pids.CATALIZADOR.explica).takeIf { Pids.CATALIZADOR.pid in hay },
            Opcion("viaje", "Este viaje", "Tiempo encendido y kilómetros del recorrido."),
            Opcion("hoy", "Hoy", "Tiempo encendido y kilómetros de todo el día."),
            Opcion("voltaje", "Voltaje", "El que mide el adaptador en el enchufe del carro."),
            Opcion("bateria", "Batería de litio", "Carga, voltaje y temperatura.").takeIf { Ajustes.bateria(c) },
        )
        val ya = setOf(Pids.MEZCLA, Pids.RPM, Pids.AIRE, Pids.PEDAL, Pids.MARIPOSA, Pids.NIVEL, Pids.CATALIZADOR).map { it.clave }
        return mias + Pids.SENSORES.filter { it.pid in hay && it.clave !in ya }.map { Opcion("s${it.clave}", it.nombre, it.explica) }
    }

    private fun sensor(id: String) = if (id.startsWith("s")) id.drop(1).toIntOrNull()?.let { k -> Pids.SENSORES.find { it.clave == k } } else null

    /** Lo que hay que preguntarle al carro para esta tarjeta. */
    fun pids(id: String): List<Int> = when (id) {
        "mezcla" -> listOf(Pids.MEZCLA.pid)
        "rpm", "vtec" -> listOf(Pids.RPM.pid)
        "aire" -> listOf(Pids.AIRE.pid)
        "acelerador" -> listOf(Vivo.acelerador().pid)
        "gasolina" -> listOf(Pids.NIVEL.pid)
        "catalizador" -> listOf(Pids.CATALIZADOR.pid)
        else -> listOfNotNull(sensor(id)?.pid)
    }

    /** Por que no hay dato, si se sabe. */
    private fun falta(s: Sensor) = when {
        Vivo.soportados.isEmpty() -> ""
        s.pid !in Vivo.soportados -> "el carro no lo da"
        s.pid in Vivo.mudos -> "el carro no contesta"
        else -> ""
    }

    /**
     * [vence] = desde cuando ya no es "ahora". Los rapidos pasan a "--"; los
     * lentos se enseñan apagados y con su edad en el pie.
     */
    private fun de(
        s: Sensor, vence: Long, lento: Boolean, pie: (Double) -> Pair<String, String> = { "" to "" },
        cara: (Double?, Boolean, String, String) -> Cara,
    ): Cara {
        val d = Vivo.dato(s)
        val edad = d?.let { Vivo.edad(it.relojMs) } ?: Long.MAX_VALUE
        if (d == null || (edad > vence && !lento) || edad > VIEJO_MS) return cara(null, false, falta(s), "")
        val (a, b) = pie(d.valor)
        return if (edad > vence) cara(d.valor, true, hace(edad), b) else cara(d.valor, false, a, b)
    }

    fun suelto(s: Sensor): Cara {
        val rapido = s in RAPIDOS
        return de(s, if (rapido) 8_000 else 90_000, !rapido) { v, vieja, a, _ ->
            if (s.nombres != null) Cara(s.nombre.uppercase(), valor = v?.let(s::mostrar) ?: "--", vieja = vieja, pieIzq = a)
            else Cara(s.nombre.uppercase(), v, s::mostrar, unidad = s.unidad, vieja = vieja, pieIzq = a, centrado = false)
        }
    }

    fun cara(id: String): Cara = when (id) {
        "mezcla" -> de(Pids.MEZCLA, 8_000, false) { v, _, a, _ ->
            val afr = v?.times(14.7)
            Cara(
                "MEZCLA", afr, { "%.1f".format(Locale.US, it) }, unidad = "AFR", mezcla = true,
                estado = when {
                    afr == null -> a.uppercase().ifEmpty { null }
                    afr < TarjetaView.RICA -> "RICA"
                    afr > TarjetaView.POBRE -> "POBRE"
                    else -> "NORMAL"
                },
                pieIzq = "RICA: más gasolina", pieDer = "POBRE: más aire", barra = 10.0..20.0,
            )
        }
        "rpm" -> de(Pids.RPM, 8_000, false) { v, _, _, _ -> Cara("RPM", v, ::miles) }
        "aire" -> de(Pids.AIRE, 30_000, true) { v, vieja, a, _ -> Cara("AIRE DE ADMISIÓN", v, unidad = "°C", dial = 0.0..80.0, vieja = vieja, pieIzq = a) }
        "acelerador" -> de(Vivo.acelerador(), 8_000, false) { v, _, a, _ -> Cara("ACELERADOR", v, unidad = "%", barra = 0.0..100.0, colorBarra = ACENTO, pieIzq = a) }
        "catalizador" -> de(Pids.CATALIZADOR, 30_000, true) { v, vieja, a, _ -> Cara("CATALIZADOR", v, unidad = "°C", barra = 0.0..1000.0, vieja = vieja, pieIzq = a) }
        "gasolina" -> de(Pids.NIVEL, 90_000, true, pie = { p ->
            val g = gasolina
            (g?.let { "≈ %.1f gal".format(Locale.US, it.galones(p)) } ?: "") to (g?.kilometros(p)?.let { "≈ ${it.toInt()} km" } ?: "km: sin datos")
        }) { v, vieja, a, b -> Cara("GASOLINA", v, unidad = "%", barra = 0.0..100.0, colorBarra = if ((v ?: 100.0) < 20) AMBAR else ARENA, vieja = vieja, pieIzq = a, pieDer = b) }
        "vtec" -> {
            val si = vtec.activo(Vivo.fresco(Pids.RPM, 5_000), Ajustes.vtec(c))
            Cara(
                "VTEC ≈ ESTIMADO", valor = when (si) { true -> "ACTIVO"; false -> "INACTIVO"; null -> "--" },
                color = if (si == true) ACENTO else TINTA, pieIzq = if (si == null) "Sin RPM" else "Según RPM",
            )
        }
        "mpg" -> mpg()
        "viaje" -> viaje.let { v ->
            if (v == null) Cara("ESTE VIAJE", valor = "0:00", unidad = "h", segundo = "0.0" to "km")
            else Cara(if (enCurso) "ESTE VIAJE" else "ÚLTIMO VIAJE", valor = reloj(v.medidoMs, v.estimadoMs), unidad = "h", segundo = "%.1f".format(Locale.US, v.distM / 1000) to "km")
        }
        "hoy" -> Cara("HOY", valor = reloj(hoy?.medidoMs ?: 0, hoy?.estimadoMs ?: 0), unidad = "h", segundo = "%.1f".format(Locale.US, (hoy?.distM ?: 0.0) / 1000) to "km")
        "voltaje" -> Cara("VOLTAJE", Vivo.fresco(Vivo.voltajeAdaptador, 60_000), { "%.1f".format(Locale.US, it) }, unidad = "V", pieIzq = "medido en el enchufe")
        "bateria" -> {
            val (cuando, l) = Vivo.bateria ?: (0L to null)
            val b = l?.basico?.takeIf { SystemClock.elapsedRealtime() - cuando < 120_000 }
            Cara(
                "BATERÍA DE LITIO", b?.soc?.toDouble(), unidad = "%", barra = 0.0..100.0,
                pieIzq = b?.let { "%.1f V".format(Locale.US, it.voltajeV) } ?: if (Ajustes.mac(c, Ajustes.Papel.BATERIA) == null) "elegila en el menú" else "sin datos",
                pieDer = b?.temperaturaMaximaC?.let { "%.0f °C".format(it) } ?: "",
            )
        }
        else -> sensor(id)?.let(::suelto) ?: Cara(id.uppercase())
    }

    private fun mpg(): Cara {
        val factor = gasolina?.ajuste ?: 1.0
        val prom = gasolina?.kmPorGalon?.let { "≈ %.0f MPG".format(it * Consumo.MILLAS_POR_KM) }.orEmpty()
        val pie = if (prom.isEmpty()) "Promedio: sin datos" else "Promedio"
        val t = "CONSUMO AHORA"
        return when (val e = Consumo.calcular(Ajustes.litros(c), Vivo.pedalReposo, SystemClock.elapsedRealtime(), Vivo::dato)) {
            is Consumo.Falta -> Cara(t, unidad = "MPG", pieIzq = pie, pieDer = prom, barra = 0.0..60.0)
            // Sin que la mezcla lo confirme, no se afirma.
            is Consumo.Corte -> if (e.seguro) Cara(t, valor = "No gasta", pieIzq = pie, pieDer = prom) else Cara(t, unidad = "MPG", pieIzq = pie, pieDer = prom, barra = 0.0..60.0)
            is Consumo.Gasto ->
                if (e.mpg == null) Cara(t, e.galHora * factor, { "≈ %.1f".format(Locale.US, it) }, unidad = "gal/h", pieIzq = pie, pieDer = prom)
                else Cara(t, (e.mpg / factor).coerceAtMost(99.0), { "≈ %.0f".format(Locale.US, it) }, unidad = "MPG", barra = 0.0..60.0, pieIzq = pie, pieDer = prom)
        }
    }

    private fun reloj(medido: Long, estimado: Long) =
        (if (estimado >= 60_000) "≈ " else "") + (medido + estimado).let { "%d:%02d".format(it / 3_600_000, it / 60_000 % 60) }

    companion object {
        private const val VIEJO_MS = 30 * 60_000L
        private val RAPIDOS = listOf(Pids.RPM, Pids.VELOCIDAD, Pids.PEDAL, Pids.MARIPOSA, Pids.MEZCLA, Pids.MAP, Pids.CARGA_ABS)
        /** El orden de docs/maqueta; la segunda es la grande. */
        val DE_FABRICA = listOf("aire", "mezcla", "gasolina", "acelerador", "mpg", "vtec", "rpm", "viaje", "catalizador")
        const val PRIMERA = 9
        const val OTRAS = 12
    }
}
