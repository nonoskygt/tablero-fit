package com.nonosky.fitdash.config

import android.content.Context
import com.nonosky.fitdash.obd.SesionObd
import com.nonosky.fitdash.viaje.AlertaCodigos
import com.nonosky.fitdash.viaje.Gasolina
import com.nonosky.fitdash.viaje.Vtec

/** Lo que el dueño elige en Configuración. No lleva nada del registro. */
object Ajustes {

    /** Que aparato Bluetooth hace cada papel. Sin valores de fabrica: se elige en pantalla. */
    enum class Papel(val clave: String, val rotulo: String) {
        OBD("obd", "Adaptador OBD2"),
        BATERIA("bateria", "Batería de litio"),
    }

    private fun prefs(c: Context) = c.getSharedPreferences("ajustes", Context.MODE_PRIVATE)

    fun mac(c: Context, p: Papel): String? = prefs(c).getString("${p.clave}_mac", null)
    fun nombre(c: Context, p: Papel): String? = prefs(c).getString("${p.clave}_nombre", null)

    fun asignar(c: Context, p: Papel, mac: String, nombre: String?) =
        prefs(c).edit().putString("${p.clave}_mac", mac).putString("${p.clave}_nombre", nombre ?: mac)
            .apply { if (p == Papel.OBD) remove("modo_obd") }.apply()

    fun abrirAlEncender(c: Context) = prefs(c).getBoolean("abrir_al_encender", true)
    fun abrirAlEncender(c: Context, si: Boolean) = prefs(c).edit().putBoolean("abrir_al_encender", si).apply()

    /** Apagada hasta que el carro tenga la batería. Se enciende en pantalla, sin reinstalar. */
    fun bateria(c: Context) = prefs(c).getBoolean("bateria_litio", false)
    fun bateria(c: Context, si: Boolean) = prefs(c).edit().putBoolean("bateria_litio", si).apply()

    /** Cilindrada para calcular el gasto. El carro es un Fit Sport 1.5. */
    fun litros(c: Context) = prefs(c).getFloat("litros", 1.5f).toDouble()
    fun litros(c: Context, l: Double) = prefs(c).edit().putFloat("litros", l.toFloat()).apply()

    /** Capacidad del tanque, en galones de Estados Unidos. */
    fun tanque(c: Context) = prefs(c).getFloat("tanque_gal", Gasolina.TANQUE_GAL.toFloat()).toDouble()
    fun tanque(c: Context, g: Double) = prefs(c).edit().putFloat("tanque_gal", g.toFloat()).apply()

    /** Precio por galón de hoy, en centavos: con ese se cuentan las cargas automáticas. Null = nunca se puso. */
    fun precio(c: Context): Long? = prefs(c).getLong("precio_cent", 0).takeIf { it > 0 }
    fun precio(c: Context, cent: Long) = prefs(c).edit().putLong("precio_cent", cent).apply()

    /** RPM desde las que el VTEC se da por activo. */
    fun vtec(c: Context) = prefs(c).getInt("vtec_rpm", Vtec.RPM)
    fun vtec(c: Context, r: Int) = prefs(c).edit().putInt("vtec_rpm", r).apply()

    /** Las tarjetas del tablero, en orden; "" = espacio libre. Null = las de siempre. Solo es la vista. */
    fun tarjetas(c: Context): List<String>? = prefs(c).getString("tarjetas", null)?.split(",")
    fun tarjetas(c: Context, l: List<String>) = prefs(c).edit().putString("tarjetas", l.joinToString(",")).apply()

    /** Códigos guardados que ya se vieron, y cuántos decía tener el carro: lo demás es nuevo. */
    fun codigos(c: Context) = AlertaCodigos(prefs(c).getInt("codigos_cuenta", -1).takeIf { it >= 0 }, prefs(c).getString("codigos_vistos", null)?.split(",")?.filter { it.isNotEmpty() }?.toSet())
    fun codigos(c: Context, a: AlertaCodigos) = prefs(c).edit().putInt("codigos_cuenta", a.cuenta ?: -1)
        .putString("codigos_vistos", a.conocidos?.joinToString(",")).apply()

    /** El protocolo con que contesto este carro la ultima vez (cifra de ATSP). */
    fun protocolo(c: Context): Char? = prefs(c).getString("protocolo", null)?.firstOrNull()
    fun protocolo(c: Context, p: Char) = prefs(c).edit().putString("protocolo", p.toString()).apply()

    /** La forma de preguntar que menos respuestas perdio con este adaptador. */
    fun modoObd(c: Context) = SesionObd.Modo.entries.find { it.name == prefs(c).getString("modo_obd", null) }
    fun modoObd(c: Context, m: SesionObd.Modo) = prefs(c).edit().putString("modo_obd", m.name).apply()
}
