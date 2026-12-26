package com.nonosky.fitdash.viaje

import com.nonosky.fitdash.datos.Punto
import com.nonosky.fitdash.datos.Registro

/**
 * Decide cuando hay viaje y escribe lo que pasa. Sin Android, para probarlo.
 *
 * Esta siempre a la escucha desde que enciende el radio. El viaje nace con la
 * primera señal de vida —motor encendido o carro en movimiento— y no antes: el
 * registro no se puede borrar, y un renglon vacio por cada vez que se enciende
 * el radio se quedaria ahi para siempre.
 *
 * Todo se llama desde un solo hilo. [cronoMs] es tiempo desde que encendio el radio.
 */
class Grabador(private val registro: Registro, private val reloj: Reloj, private val cronoMs: () -> Long) {

    var viaje: Long? = null
        private set

    /** El ultimo que se cerro por haber terminado. */
    var cerrado: Long? = null
        private set

    private val filtro = FiltroGps()
    private lateinit var sesion: Registro.Sesion
    /** El viaje en curso empezo en este encendido (y no antes del corte). */
    private var abiertoAhora = false
    private var ultimoTic = cronoMs()
    private var ultimaActividad = cronoMs()
    private var ultimoMovimiento: Long? = null
    /** Tiempo sin RPM nuevas, a la espera de saber si el motor seguia; y de el, cuanto fue en movimiento. */
    private var hueco = 0L
    private var huecoAndando = 0L

    /** Al encender: cerrar o continuar lo que el corte de corriente dejo a medias. */
    fun iniciar() {
        sesion = registro.sesion()
        val ahora = reloj.ahora()
        viaje = registro.recuperar(ahora)
        val v = viaje ?: return
        // Lo andado mientras el radio volvia a encender cuenta en linea recta.
        registro.puntos(v).lastOrNull()?.let {
            filtro.sembrar(FiltroGps.Muestra(cronoMs() - (ahora - it.tMs), it.lat, it.lon, it.precM, null))
        }
    }

    /** @param utcMs hora del GPS. */
    fun gps(m: FiltroGps.Muestra, utcMs: Long, velObdKmh: Int?, altM: Double? = null) {
        corregir(reloj.porGps(utcMs))
        val antes = filtro.ancla
        val a = filtro.pasar(m, velObdKmh) ?: return
        if (a.metros > 0) {
            ultimoMovimiento = cronoMs()
            ultimaActividad = cronoMs()
        } else if (viaje == null) {
            return   // solo dice donde esta parado; se guarda si arranca
        }
        val v = viaje ?: abrir(reloj.ahora(), antes)
        registro.punto(v, aPunto(m, reloj.ahora()), a.metros, altM)
    }

    /** Cada pocos segundos. [rpm] null = el OBD no lo dijo nunca. @return true si se cerro un viaje. */
    fun tic(rpm: Int?, rpmEdadMs: Long?, voltaje: Boolean? = null): Boolean {
        corregir(reloj.porSistema())
        val crono = cronoMs()
        val dt = MotorEncendido.intervalo(crono - ultimoTic)
        ultimoTic = crono
        val movimiento = ultimoMovimiento?.let { crono - it }
        if (viaje != null && MotorEncendido.enDuda(rpm, rpmEdadMs)) {
            // El adaptador pierde respuestas: si vuelve girando, el hueco fue motor encendido.
            hueco += dt
            if (MotorEncendido.estado(null, null, movimiento, voltaje) == MotorEncendido.Estado.ESTIMADO) huecoAndando += dt
        } else {
            val estado = MotorEncendido.estado(rpm, rpmEdadMs, movimiento, voltaje)
            if (estado == MotorEncendido.Estado.MEDIDO) latir(dt + hueco, true)
            else {
                latir(huecoAndando, false)
                if (estado == MotorEncendido.Estado.ESTIMADO) latir(dt, false)
            }
            hueco = 0; huecoAndando = 0
        }
        val v = viaje
        // Perder el OBD no es apagar el motor: sin saberlo se espera mas.
        val espera = if (MotorEncendido.apagado(rpm, rpmEdadMs, voltaje)) Registro.PAUSA_MAX_MS else SIN_SABER_MS
        if (v != null && crono - ultimaActividad > espera) {
            registro.cerrar(v, recuperado = false)
            cerrado = v
            viaje = null
            return true
        }
        return false
    }

    private fun latir(dt: Long, medido: Boolean) {
        if (dt <= 0) return
        val ahora = reloj.ahora()
        registro.latido(viaje ?: abrir(ahora - dt, filtro.ancla), ahora, dt, medido)
        ultimaActividad = cronoMs()
    }

    /** [desde] = donde estaba parado: ahi empieza el viaje en el mapa. */
    private fun abrir(tMs: Long, desde: FiltroGps.Muestra?): Long {
        val v = registro.abrir(tMs, reloj.confiable(registro.ultimaHora()))
        viaje = v
        abiertoAhora = true
        desde?.let { registro.punto(v, aPunto(it, tMs), 0.0) }
        return v
    }

    private fun corregir(deltaMs: Long) {
        val v = viaje ?: return
        if (deltaMs == 0L) return
        val nuevo = registro.corregirReloj(v, sesion, abiertoAhora, deltaMs)
        if (nuevo != v) abiertoAhora = true
        viaje = nuevo
    }

    private fun aPunto(m: FiltroGps.Muestra, tMs: Long) = Punto(tMs, m.lat, m.lon, m.precM, m.velMs?.let { it * 3.6 })

    private companion object { const val SIN_SABER_MS = 15 * 60_000L }
}
