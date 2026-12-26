package com.nonosky.fitdash.obd

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.util.Log
import java.io.IOException
import java.util.UUID

/**
 * Transporte sobre Bluetooth Clasico (RFCOMM / SPP).
 */
@SuppressLint("MissingPermission")
class SppTransport(
    private val device: BluetoothDevice,
    private val adapter: BluetoothAdapter?,
) : FlujoTransport() {

    private var socket: BluetoothSocket? = null

    override fun conectar() {
        // El descubrimiento activo mata el throughput de RFCOMM.
        runCatching { adapter?.cancelDiscovery() }

        // Se prueban varias formas, en este orden y por una razon concreta:
        //
        // 1. INSEGURO al UUID de SPP. Es la que funciona con los clones de
        //    ELM327, porque NO exige emparejamiento previo. Muchos de estos
        //    adaptadores no completan el emparejamiento seguro de Android
        //    —se quedan en "vinculando" para siempre— y con el socket seguro
        //    no hay manera de hablarles.
        // 2. SEGURO al UUID de SPP, para los adaptadores que si se emparejan.
        // 3. Canal 1 por reflexion, seguro e inseguro: el ultimo recurso de
        //    los clones que ni siquiera publican el servicio SPP.
        val intentos = listOf<Pair<String, () -> BluetoothSocket>>(
            "inseguro-SPP" to { device.createInsecureRfcommSocketToServiceRecord(SPP_UUID) },
            "seguro-SPP" to { device.createRfcommSocketToServiceRecord(SPP_UUID) },
            "inseguro-canal1" to { canalPorReflexion("createInsecureRfcommSocket") },
            "seguro-canal1" to { canalPorReflexion("createRfcommSocket") },
        )

        // Antes de intentar: despues, el enlace puede ser el rastro de nuestro propio intento.
        val deOtro = enlazado()
        val fallos = StringBuilder()
        for ((nombre, crear) in intentos) {
            var s: BluetoothSocket? = null
            try {
                s = crear()
                s.connect()
                Log.i(TAG, "Conectado por $nombre")
                socket = s
                usar(s.inputStream, s.outputStream)
                return
            } catch (e: Exception) {
                // Cerrar SIEMPRE el socket que no conecto: si no, cada
                // reintento fuga un canal RFCOMM y acaban agotandose.
                runCatching { s?.close() }
                Log.w(TAG, "$nombre fallo: ${e.message}")
                fallos.append(nombre).append("=").append(e.message).append("; ")
            }
        }
        if (deOtro && enlazado()) throw AdaptadorOcupado("ocupado: $fallos")
        throw IOException("RFCOMM fallo por todas las vias: $fallos")
    }

    /** Metodo oculto de Android; si no esta, se queda en "buscando adaptador". */
    private fun enlazado() = runCatching { device.javaClass.getMethod("isConnected").invoke(device) as Boolean }.getOrDefault(false)

    /** Canal 1 por reflexion, para clones sin registro SDP. */
    private fun canalPorReflexion(metodo: String): BluetoothSocket {
        val m = device.javaClass.getMethod(metodo, Int::class.javaPrimitiveType)
        return m.invoke(device, 1) as BluetoothSocket
    }

    override fun close() {
        runCatching { socket?.close() }
        socket = null
    }

    companion object {
        private const val TAG = "SppTransport"
        val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }
}
