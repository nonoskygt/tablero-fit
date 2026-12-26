package com.nonosky.fitdash.obd

import android.bluetooth.BluetoothManager
import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.nonosky.fitdash.BuildConfig
import com.nonosky.fitdash.FitApp
import com.nonosky.fitdash.GrabacionService
import com.nonosky.fitdash.Vivo
import com.nonosky.fitdash.Vivo.Enlace
import com.nonosky.fitdash.config.Ajustes
import com.nonosky.fitdash.datos.Escaneo
import com.nonosky.fitdash.diag.TablaDtc
import com.nonosky.fitdash.viaje.AlertaCalor
import com.nonosky.fitdash.viaje.Aviso
import java.io.IOException

/**
 * El hilo que habla con el carro y se reconecta solo, para siempre.
 *
 * Distingue dos silencios: si calla el ADAPTADOR se vuelve a abrir el
 * Bluetooth; si contesta el adaptador y calla el CARRO (llave apagada) se deja
 * la conexion abierta y se vuelve a preguntar.
 */
class SondeoObd(private val context: Context) {

    @Volatile private var vivo = true
    @Volatile private var transporte: ObdTransport? = null
    private val traza = TrazaObd { Log.i("ObdTraza", it) }
    private val hilo = Thread(::correr, "obd")

    fun arrancar() = hilo.start()

    fun parar() {
        vivo = false
        cortar()
    }

    /** Se eligio otro adaptador: soltar este y probar ya. */
    fun cortar() {
        runCatching { transporte?.close() }
        hilo.interrupt()
    }

    private fun correr() {
        var espera = ESPERA_MIN_MS
        while (vivo) {
            val t = abrir()
            if (t != null) {
                transporte = t
                var ocupado = false
                try {
                    if (Vivo.enlace != Enlace.OCUPADO) Vivo.enlace = Enlace.BUSCANDO
                    t.conectar()
                    Vivo.enlace = Enlace.BUSCANDO
                    traza.conexion()
                    val s = SesionObd(t, traza)
                    s.iniciar()
                    espera = ESPERA_MIN_MS
                    while (vivo) hablar(s)
                } catch (e: AdaptadorOcupado) {
                    ocupado = true
                    Log.i(TAG, "enlace: ${e.message}")
                } catch (e: IOException) {
                    if (Vivo.enlace != Enlace.OCUPADO) traza.falla("enlace caído: ${e.message}")
                    Log.i(TAG, "enlace: ${e.message}")
                } catch (e: InterruptedException) {
                    espera = ESPERA_MIN_MS
                } catch (e: Exception) {
                    // Un fallo aqui no puede tumbar la grabacion del viaje.
                    Log.w(TAG, "sondeo", e)
                } finally {
                    runCatching { t.close() }
                    transporte = null
                }
                if (Vivo.enlace != Enlace.SIN_ELEGIR) Vivo.enlace = if (ocupado) Enlace.OCUPADO else Enlace.BUSCANDO
            }
            cancelar("Se cortó la conexión con el adaptador.")
            dormir(if (t == null) ESPERA_MIN_MS else espera)
            if (t != null) espera = (espera * 2).coerceAtMost(ESPERA_MAX_MS)
        }
    }

    /**
     * Para el reposo: conectar, preguntarle el voltaje al ADAPTADOR y soltar. Al
     * carro no se le pregunta nada, asi su computadora sigue dormida.
     */
    fun voltajeSuelto(): Double? {
        val t = abrir() ?: return null
        return try {
            t.conectar()
            val s = SesionObd(t, traza)
            (1..3).firstNotNullOfOrNull { Pids.voltajeAdaptador(s.enviar("ATRV")) }
        } catch (e: Exception) { Log.i(TAG, "reposo: ${e.message}"); null } finally { runCatching { t.close() } }
    }

    private fun abrir(): ObdTransport? {
        if (BuildConfig.OBD_TCP.isNotEmpty()) return TcpTransport(BuildConfig.OBD_TCP)
        val mac = Ajustes.mac(context, Ajustes.Papel.OBD)
        val bt = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        Vivo.enlace = when {
            mac == null -> Enlace.SIN_ELEGIR
            bt == null || !bt.isEnabled -> Enlace.BT_APAGADO
            else -> return SppTransport(bt.getRemoteDevice(mac), bt)
        }
        return null
    }

    /** Desde que hay adaptador: buscar el carro y leerlo hasta que se calle. */
    private fun hablar(s: SesionObd) {
        var intento = 0
        // Un borrado pedido antes de perder al carro no puede salir mas tarde, sin nadie mirando.
        if (Vivo.pedido?.que == Consulta.BORRAR) cancelar("El carro dejó de contestar.")
        while (vivo) {
            val previo = Ajustes.protocolo(context)
            // La busqueda completa tarda mas de un minuto; con un protocolo que
            // ya sirvio, solo se repite de vez en cuando.
            val p = s.buscarCarro(previo, completa = previo == null || intento % 4 == 3, auto = previo == null || intento % 2 == 1)
            if (p != null) {
                Log.i(TAG, "el carro contesta, protocolo $p")
                if (p != '0') Ajustes.protocolo(context, p)
                break
            }
            Vivo.enlace = Enlace.SIN_CARRO
            traza.falla("el carro no contesta al 0100")
            cancelar("El carro dejó de contestar.")
            voltaje(s)
            intento++
            Thread.sleep(4_000)
        }

        s.elegirModo(Ajustes.modoObd(context))?.let { Ajustes.modoObd(context, it) }
        val soportados = s.soportados()
        // Se suman: una respuesta perdida no puede quitar un dato de la pantalla.
        Vivo.soportados += soportados
        // Contestar al 0100 no basta para decir "conectado": hace falta un dato.
        var hubo = false
        val turnos = Turnos(SystemClock::elapsedRealtime)
        var ultimaBuena = SystemClock.elapsedRealtime()
        var ultimoVoltaje = 0L
        var ultimoEstado = 0L
        var resumen = ultimaBuena
        var preguntas = s.preguntas; var validas = s.validas
        fun leer(que: Sensor, veces: Int) {
            val b = s.bytes(que, veces)
            Vivo.mudos = turnos.anotar(que.pid, b != null && que.creible(b) != null)
            if (b == null) return
            Pids.de(que.pid).forEach { if (b.size >= it.bytes) Vivo.poner(it, it.creible(b)) }
            if (que == Pids.NIVEL) que.creible(b)?.let { Vivo.niveles += Vivo.LecturaNivel(it, quieto(), SystemClock.elapsedRealtime()) }
            if (que == Pids.REFRIGERANTE) que.creible(b)?.let { calor.lectura(it, SystemClock.elapsedRealtime()) }?.let { avisar(it, grave = true) }
            if (que == Pids.PEDAL) Vivo.pedalReposo = minOf(que.creible(b) ?: 100.0, Vivo.pedalReposo ?: 100.0)
            ultimaBuena = SystemClock.elapsedRealtime()
            hubo = true
            Vivo.enlace = Enlace.EN_LINEA
        }
        // Perder respuestas sueltas es normal en estos clones: solo un silencio largo es el carro.
        while (vivo && Vivo.edad(ultimaBuena) < SILENCIO_MS) {
            val toca = turnos.siguiente(Turnos.periodos(Vivo.soportados, Vivo.visibles, Vivo.acelerador().pid, quieto()))
            toca?.let { pid -> Pids.de(pid).firstOrNull { it.parte == 0 }?.let { leer(it, 4) } }
            if (Vivo.edad(ultimoVoltaje) > 10_000) { voltaje(s); ultimoVoltaje = SystemClock.elapsedRealtime() }

            Vivo.pedido?.let { p ->
                val r = atender(p, Escaner(s, { leer(Pids.RPM, 4) }, { Vivo.avance = it }))
                if (r.dtc != null || r.tono == Tono.BIEN) ultimaBuena = SystemClock.elapsedRealtime()
                contestar(p, r)
            }
            if (hubo && Vivo.pedido == null && Vivo.edad(ultimoEstado) > 60_000) {
                vigilarCodigos(s, Escaner(s, { leer(Pids.RPM, 4) }), primera = ultimoEstado == 0L)
                ultimoEstado = SystemClock.elapsedRealtime()
            }
            if (Vivo.edad(resumen) > 60_000) {
                traza.nota("último minuto: ${s.validas - validas} buenas de ${s.preguntas - preguntas}, ${s.modo.texto}")
                resumen = SystemClock.elapsedRealtime(); preguntas = s.preguntas; validas = s.validas
            }
            Thread.sleep(if (toca == null) 200 else if (pantallaEncendida) 30 else 300)
        }
        // Si ya daba datos y se callo, lo normal es que apagaran la llave.
        Vivo.enlace = if (hubo) Enlace.SIN_CARRO else Enlace.SIN_DATOS
        traza.falla(if (hubo) "dejó de dar datos" else "contesta al 0100 pero no da datos; PIDs: ${soportados.sorted().joinToString { "%02X".format(it) }}")
    }

    /** Si ni el adaptador contesta, el enlace esta caido aunque el Bluetooth no lo diga. */
    private fun voltaje(s: SesionObd) {
        val crudo = s.enviar("ATRV") ?: s.enviar("ATI", 3_000) ?: throw IOException("el adaptador dejó de contestar")
        Pids.voltajeAdaptador(crudo)?.let {
            val crono = SystemClock.elapsedRealtime()
            Vivo.voltajeAdaptador = Vivo.Dato(it, crono)
            Vivo.voltajeMotor.anotar(it, crono)
        }
    }

    private val calor = AlertaCalor()
    private val codigos by lazy { Ajustes.codigos(context) }

    private fun avisar(texto: String, grave: Boolean, abreCodigos: Boolean = false) {
        Log.i(TAG, "aviso: ${texto.lineSequence().first()}")
        Vivo.avisos += Aviso(texto, grave, SystemClock.elapsedRealtime(), abreCodigos)
    }

    /** Una pregunta corta; solo si el carro dice tener mas codigos que antes, se lee la lista. */
    private fun vigilarCodigos(s: SesionObd, e: Escaner, primera: Boolean) {
        val n = s.insistir("0101", 8, maxMs = 3_000) { r -> Pids.tramas(r, 0x01, 4).ifEmpty { null } }?.sumOf { it[0] and 0x7F } ?: return
        val leer = codigos.cuenta(n)
        Ajustes.codigos(context, codigos)
        // Con un adaptador que pierde mucho, la primera lista no se puede estar pidiendo cada minuto.
        if (!leer || codigos.conocidos == null && !primera) return
        val p = Vivo.Pedido(Consulta.CODIGOS, SystemClock.elapsedRealtime())
        val r = leido(p, e.codigos())
        Vivo.resultados[p.que] = Vivo.reloj.ahora() to r
        Vivo.avance = ""
    }

    /** Toda lectura de la lista, la pida quien la pida, dice que codigos ya se conocen. */
    private fun comparar(l: LecturaDtc) {
        val nuevos = codigos.lectura(l)
        Ajustes.codigos(context, codigos)
        if (nuevos == null) return
        val tabla = TablaDtc.leer(context)
        avisar(
            if (nuevos.isEmpty()) "El carro guardó un código nuevo, pero no se pudo leer.\nTocá aquí y después LEER CÓDIGOS."
            else "Código nuevo: " + nuevos.take(2).joinToString("\n") { "$it, ${tabla[it]?.titulo ?: "sin explicación"}" } + (if (nuevos.size > 2) "\ny ${nuevos.size - 2} más" else "") + "\nTocá para ver qué significa.",
            grave = false, abreCodigos = true,
        )
    }

    private fun quieto() = Vivo.fresco(Pids.VELOCIDAD, 6_000) == 0.0

    private fun atender(p: Vivo.Pedido, e: Escaner): Resultado = when (p.que) {
        Consulta.CODIGOS -> leido(p, e.codigos())
        Consulta.EMISIONES -> leido(p, e.emisiones())
        Consulta.COMPUTADORA -> leido(p, e.computadora())
        // Pasado el momento, ya nadie lo esta esperando.
        Consulta.BORRAR -> if (Vivo.edad(p.relojMs) > VENCE_MS) rechazado(p.que, "Pasó demasiado tiempo desde que lo pediste. Tocá BORRAR otra vez.")
            else e.borrar(::guardar).also { r -> r.dtc?.let(::comparar) }
    }

    private fun leido(p: Vivo.Pedido, r: Resultado) = r.also {
        r.dtc?.let(::comparar)
        runCatching { guardar(p.que.texto, r) }.onFailure { Log.e(TAG, "no se guardó la lectura", it) }
    }

    private fun guardar(tipo: String, r: Resultado) {
        val registro = (context.applicationContext as FitApp).registro
        registro.escanear(Escaneo(Vivo.reloj.ahora(), Vivo.reloj.confiable(registro.ultimaHora()), tipo, r.resumen, r.detalle))
        GrabacionService.copiaPedida = true
    }

    private fun rechazado(que: Consulta, motivo: String) =
        Resultado(que, if (que == Consulta.BORRAR) "No se borró" else "No se pudo leer", listOf(Linea("Motivo", motivo)), Tono.AVISO)

    private fun contestar(p: Vivo.Pedido, r: Resultado) {
        Vivo.resultados[p.que] = Vivo.reloj.ahora() to r
        Vivo.pedido = null; Vivo.avance = ""
    }

    private fun cancelar(motivo: String) { Vivo.pedido?.let { contestar(it, rechazado(it.que, motivo)) } }

    private fun dormir(ms: Long) = try { Thread.sleep(ms) } catch (_: InterruptedException) { }

    companion object {
        private const val TAG = "SondeoObd"
        private const val ESPERA_MIN_MS = 2_000L
        private const val ESPERA_MAX_MS = 30_000L
        private const val VENCE_MS = 15_000L
        private const val SILENCIO_MS = 15_000L

        /** Con una pantalla de la app a la vista se lee mas rapido. */
        @Volatile var pantallaEncendida = false
    }
}
