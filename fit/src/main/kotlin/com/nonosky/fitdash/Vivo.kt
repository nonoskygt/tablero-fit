package com.nonosky.fitdash

import android.app.Application
import android.os.SystemClock
import com.nonosky.fitdash.bateria.LecturaBms
import com.nonosky.fitdash.datos.BaseDatos
import com.nonosky.fitdash.datos.Registro
import com.nonosky.fitdash.mapa.Mapa
import com.nonosky.fitdash.datos.Ubicacion
import com.nonosky.fitdash.obd.Consulta
import com.nonosky.fitdash.obd.Resultado
import com.nonosky.fitdash.obd.Pids
import com.nonosky.fitdash.obd.Sensor
import com.nonosky.fitdash.viaje.Aviso
import com.nonosky.fitdash.viaje.Reloj
import com.nonosky.fitdash.viaje.VoltajeMotor
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue

class FitApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Mapa.preparar(this)
    }

    val base by lazy { BaseDatos.de(this) }
    val registro by lazy { Registro(base) }
}

/**
 * Lo que se sabe ahora mismo. Lo escriben los hilos de la grabacion y lo leen
 * las pantallas una vez por segundo.
 *
 * Todo dato lleva la hora en que se midio: lo viejo se enseña como "--".
 */
object Vivo {
    enum class Enlace(val texto: String) {
        SIN_ELEGIR("OBD: elegir adaptador"),
        BT_APAGADO("OBD: Bluetooth apagado"),
        BUSCANDO("OBD: buscando adaptador"),
        OCUPADO("OBD: ocupado por otra app"),
        SIN_DATOS("OBD: responde, pero sin datos"),
        SIN_CARRO("OBD: el carro no contesta"),
        EN_LINEA("OBD conectado"),
        REPOSO("En reposo"),
    }

    class Dato(val valor: Double, val relojMs: Long)
    class Fix(val lat: Double, val lon: Double, val precM: Double, val relojMs: Long)

    val reloj = Reloj(SystemClock::elapsedRealtime, System::currentTimeMillis)

    @Volatile var enlace = Enlace.SIN_ELEGIR
    /** Los PIDs que el carro dijo tener; vacio mientras no haya contestado. */
    @Volatile var soportados: Set<Int> = emptySet()
    private val datos = ConcurrentHashMap<Int, Dato>()
    @Volatile var voltajeAdaptador: Dato? = null

    @Volatile var fix: Fix? = null
    @Volatile var gpsEncendido = false
    @Volatile var grabando = false
    /** Por que no se esta pudiendo escribir el registro; null = todo bien. */
    @Volatile var fallo: String? = null
    /** El viaje abierto, o null si el carro esta quieto. */
    @Volatile var viaje: Long? = null

    /** Lo que una pantalla le pidio al carro y todavia no se contesta. */
    class Pedido(val que: Consulta, val relojMs: Long)
    @Volatile var pedido: Pedido? = null
    /** Por donde va el pedido, para enseñarlo mientras tanto. */
    @Volatile var avance = ""
    /** La ultima respuesta de cada consulta, con su hora. */
    val resultados = ConcurrentHashMap<Consulta, Pair<Long, Resultado>>()

    /** Los PIDs de las tarjetas que se estan viendo: en esos se gastan las respuestas. */
    @Volatile var visibles: Set<Int> = emptySet()
    /** Declarados por el carro, pero que no contestan o dan un valor imposible. */
    @Volatile var mudos: Set<Int> = emptySet()
    /** Lo menos que ha marcado el pedal: asi se sabe cuando esta suelto. */
    @Volatile var pedalReposo: Double? = null

    class LecturaNivel(val pct: Double, val quieto: Boolean, val relojMs: Long)
    val niveles = ConcurrentLinkedQueue<LecturaNivel>()

    /** Mensajes que esperan a que una pantalla los enseñe. */
    val avisos = ConcurrentLinkedQueue<Aviso>()

    /** El viaje termino: se enseña el resumen y en [hasta] la app se apaga, salvo que digan que no. */
    class Fin(val viaje: Long, val hasta: Long)
    @Volatile var fin: Fin? = null
    /** Sube cada vez que la app se apaga: las pantallas abiertas antes de eso se cierran. */
    @Volatile var apagones = 0
    /** Alguien toco la pantalla desde que se abrio sola. */
    @Volatile var tocada = false
    val voltajeMotor = VoltajeMotor()

    /** Metros; [delMar] = sobre el nivel del mar de verdad, y no la altura cruda del GPS. */
    class Altitud(val metros: Double, val delMar: Boolean, val relojMs: Long)
    @Volatile var altitud: Altitud? = null

    @Volatile var copiaMs = 0L
    @Volatile var bateria: Pair<Long, LecturaBms>? = null

    fun poner(s: Sensor, v: Double?) {
        if (v != null) datos[s.clave] = Dato(v, SystemClock.elapsedRealtime())
    }

    fun dato(s: Sensor): Dato? = datos[s.clave]

    /** El valor si es reciente; null = enseñar "--". */
    fun fresco(s: Sensor, edadMaxMs: Long = 8_000): Double? = datos[s.clave]?.takeIf { edad(it.relojMs) <= edadMaxMs }?.valor
    fun fresco(d: Dato?, edadMaxMs: Long): Double? = d?.takeIf { edad(it.relojMs) <= edadMaxMs }?.valor

    /** El pedal; si este carro no lo da de verdad, la mariposa. */
    fun acelerador() = if (Pids.PEDAL.pid in soportados && Pids.PEDAL.pid !in mudos) Pids.PEDAL else Pids.MARIPOSA

    /** La de ahora, o la ultima que se grabo: donde quedo el carro. Null si nunca hubo. */
    fun ubicacion(r: Registro, ahora: Long): Ubicacion? =
        fix?.let { Ubicacion(it.lat, it.lon, it.precM, edad(it.relojMs)) }
            ?: r.ultimoPunto()?.let { Ubicacion(it.lat, it.lon, it.precM, (ahora - it.tMs).coerceAtLeast(0)) }

    fun edad(relojMs: Long) = SystemClock.elapsedRealtime() - relojMs
}
