package com.nonosky.fitdash.obd

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket

/** Lleva texto al adaptador y lo trae. Todo error de enlace es [IOException]. */
interface ObdTransport : Closeable {
    fun conectar()
    fun escribir(texto: String)

    /** Lo recibido hasta el `>`, o null si se agoto [plazoMs] sin el. */
    fun leer(plazoMs: Long): String?

    /** Tira lo que haya llegado sin pedirlo. */
    fun vaciar()
}

/** Lo comun a cualquier enlace que sea un par de flujos. */
abstract class FlujoTransport : ObdTransport {
    private var lector: LectorDePrompt? = null
    private var salida: OutputStream? = null

    protected fun usar(entrada: InputStream, salida: OutputStream) {
        lector = LectorDePrompt(entrada, "obd-lector")
        this.salida = salida
    }

    override fun escribir(texto: String) {
        val s = salida ?: throw IOException("sin conexión")
        s.write(texto.toByteArray(Charsets.US_ASCII))
        s.flush()
    }

    override fun leer(plazoMs: Long): String? = (lector ?: throw IOException("sin conexión")).leerHastaPrompt(plazoMs, '>')
    override fun vaciar() { lector?.vaciar() }
}

/** Solo para probar contra tools/elm_falso.py: el emulador no tiene Bluetooth. */
class TcpTransport(private val direccion: String) : FlujoTransport() {
    private val s = Socket()
    override fun conectar() {
        val (h, p) = direccion.split(":")
        s.connect(InetSocketAddress(h, p.toInt()), 3000)
        usar(s.getInputStream(), s.getOutputStream())
    }
    override fun close() { runCatching { s.close() } }
}

/** El radio ya tiene enlace con el adaptador, pero no es nuestro: lo tiene otra app. */
class AdaptadorOcupado(detalle: String) : IOException(detalle)
