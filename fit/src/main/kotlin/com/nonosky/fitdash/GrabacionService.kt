package com.nonosky.fitdash

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.OnNmeaMessageListener
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import com.nonosky.fitdash.bateria.LectorBmsAndroid
import com.nonosky.fitdash.config.Ajustes
import com.nonosky.fitdash.datos.BaseDatos
import com.nonosky.fitdash.datos.Estimada
import com.nonosky.fitdash.datos.Ubicacion
import com.nonosky.fitdash.obd.Pids
import com.nonosky.fitdash.obd.SondeoObd
import com.nonosky.fitdash.ui.TableroActivity
import com.nonosky.fitdash.viaje.Consumo
import com.nonosky.fitdash.viaje.FiltroGps
import com.nonosky.fitdash.viaje.altitudGga
import com.nonosky.fitdash.viaje.Gasolina
import com.nonosky.fitdash.viaje.Aviso
import com.nonosky.fitdash.viaje.SeguidorNivel
import com.nonosky.fitdash.viaje.cronoDelFix
import com.nonosky.fitdash.viaje.Grabador
import java.util.UUID
import kotlin.concurrent.thread

/**
 * Graba los recorridos. Arranca con el radio y sigue aunque se cierre la
 * pantalla: la X del tablero no lo detiene.
 */
class GrabacionService : Service() {

    private val app get() = application as FitApp
    private val hilo = HandlerThread("grabador")
    private lateinit var mano: Handler
    private lateinit var grabador: Grabador
    @Volatile private lateinit var obd: SondeoObd
    private lateinit var despierto: PowerManager.WakeLock
    private var gpsPedido = false
    private var ultimaCopia = 0L
    private var ultimoAviso = ""
    private var eraVacio = false

    @Volatile private var vivo = true

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instancia = this
        startForeground(1, aviso("Listo para grabar"))
        despierto = (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "fit:viaje").apply { setReferenceCounted(false) }
        hilo.start()
        mano = Handler(hilo.looper)
        mano.post(tic)
        obd = SondeoObd(this).also { it.arrancar() }
        registerReceiver(senales, IntentFilter().apply { addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_POWER_CONNECTED) })
        thread(name = "bateria", block = ::vigilarBateria)
    }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        mano.post { if (reposando) despertar("la abrieron", false) }
        return START_STICKY
    }

    /** El radio desperto: revisar ya, sin esperar el turno. */
    private val senales = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { mano.post { if (reposando) tic.run() } }
    }

    @SuppressLint("MissingPermission")
    override fun onDestroy() {
        vivo = false
        instancia = null
        Vivo.grabando = false
        obd.parar()
        runCatching { unregisterReceiver(senales) }
        soltarGps()
        hilo.quitSafely()
        super.onDestroy()
    }

    /** Si la base falla, que se vea en pantalla y que se vuelva a intentar. */
    private inline fun protegido(b: () -> Unit) = try {
        b()
        Vivo.fallo = null
    } catch (e: Exception) {
        Log.e(TAG, "registro", e)
        Vivo.fallo = e.message ?: e.javaClass.simpleName
    }

    private val tic = object : Runnable {
        override fun run() {
            mano.removeCallbacks(this)
            if (reposando && !revisar()) { mano.postDelayed(this, REPOSO_MS); return }
            pedirGps()
            protegido {
                if (!Vivo.grabando) iniciar()
                restaurarSiEsNueva()
                val rpm = Vivo.dato(Pids.RPM)
                val cerrado = grabador.tic(rpm?.valor?.toInt(), rpm?.let { Vivo.edad(it.relojMs) }, Vivo.voltajeMotor.girando(SystemClock.elapsedRealtime()))
                Vivo.viaje = grabador.viaje
                if (grabador.viaje != null) despierto.acquire(3 * TIC_MS)
                gasolina()
                val toca = grabador.viaje != null && Vivo.edad(ultimaCopia) > COPIA_MS
                if (cerrado || toca || copiaPedida) copiar()
                if (cerrado) Vivo.fin = grabador.cerrado?.let { Vivo.Fin(it, SystemClock.elapsedRealtime() + RESUMEN_MS) }
                apagarSiToca()
                if (reposando) { mano.postDelayed(this, REPOSO_MS); return }
            }
            val t = if (Vivo.viaje != null) "Grabando el recorrido" else "Listo para grabar"
            if (t != ultimoAviso) {
                ultimoAviso = t
                (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(1, aviso(t))
            }
            mano.postDelayed(this, TIC_MS)
        }
    }

    private var seguidor: SeguidorNivel? = null
    /** Donde estaba el carro cuando el nivel se vio arriba: la bomba, aunque se confirme cuadras despues. */
    private var enLaBomba: Pair<Long, Ubicacion?>? = null
    private val gasto = Consumo.Acumulador()
    private var ultimoGasto = 0L

    private fun gasolina() {
        val r = app.registro
        val crono = SystemClock.elapsedRealtime()
        val e = Consumo.calcular(Ajustes.litros(this), Vivo.pedalReposo, crono) { Vivo.dato(it) }
        gasto.sumar(e, Vivo.fresco(Pids.VELOCIDAD), crono - ultimoGasto)
        ultimoGasto = crono

        // Con el reloj atrasado no se escribe: quedaria antes de lo ya grabado. La base no cambia, asi que no se pierde.
        val ahora = Vivo.reloj.ahora()
        if (!Vivo.reloj.confiable(r.ultimaHora())) return
        gasto.sacar(e === Consumo.APAGADO).forEach { (gal, m) -> r.consumo(ahora, gal, m) }
        val s = seguidor ?: SeguidorNivel(r.ultimoNivel()).also { seguidor = it }
        while (true) {
            val l = Vivo.niveles.poll() ?: break
            val que = s.lectura(l.pct, l.quieto, l.relojMs)
            if (s.subiendo && enLaBomba == null) enLaBomba = ahora to Vivo.ubicacion(r, ahora)
            when (que) {
                is SeguidorNivel.Nuevo -> r.nivel(ahora, que.pct)
                is SeguidorNivel.Cargo -> {
                    val (t, u) = enLaBomba ?: (ahora to Vivo.ubicacion(r, ahora))
                    val c = Gasolina.calibrar(r.cargas(), Ajustes.tanque(this))
                    val nueva = Estimada(
                        UUID.randomUUID().toString(), t, true, que.antes, que.despues, Math.round((que.despues - que.antes) * c.galPorPunto * 1000),
                        Ajustes.precio(this) ?: r.ultimoPrecioCent(), Gasolina.alMenos(que.antes, que.despues), u,
                    )
                    r.estimar(nueva)
                    Vivo.avisos += Aviso(Gasolina.aviso(nueva, Gasolina.resumen(r, Ajustes.tanque(this)).kmPorGalon), false, crono)
                    Log.i(TAG, "carga estimada: ${que.antes} a ${que.despues}")
                    copiaPedida = true
                }
                null -> Unit
            }
            if (!s.subiendo) enLaBomba = null
        }
    }

    // -------------------------------------------------- reposo

    private var reposando = false
    /** Desde cuando esta sin viaje, para no quedarse preguntando toda la noche. */
    private var sinViajeDesde = SystemClock.elapsedRealtime()

    private fun apagarSiToca() {
        val crono = SystemClock.elapsedRealtime()
        if (grabador.viaje != null) { sinViajeDesde = crono; Vivo.fin = null; return }
        val f = Vivo.fin
        // Con alguien usando la pantalla no se le cierra en la cara.
        val nadie = !SondeoObd.pantallaEncendida || !Vivo.tocada
        if (if (f != null) crono >= f.hasta else nadie && crono - sinViajeDesde > SIN_VIAJE_MS) reposar()
    }

    /** Suelta Bluetooth, GPS y pantalla. Queda solo [revisar], cada [REPOSO_MS]. */
    private fun reposar() {
        Log.i(TAG, "en reposo")
        reposando = true
        Vivo.fin = null; Vivo.apagones++
        obd.parar()
        soltarGps()
        if (despierto.isHeld) despierto.release()
        ultimoAviso = "En reposo: espera a que arranque el motor"
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(1, aviso(ultimoAviso))
    }

    /** @return true si volvio a trabajar. */
    private fun revisar(): Boolean {
        val v = obd.voltajeSuelto()
        Vivo.enlace = Vivo.Enlace.REPOSO
        // Sin adaptador que lo diga, avisa el GPS: si el carro se mueve, [oyente] despierta.
        if (v == null) pedirGps() else soltarGps()
        if (v != null && v >= DESPIERTA_V) despertar("voltaje $v", true)
        return !reposando
    }

    private fun despertar(motivo: String, abrirPantalla: Boolean) {
        if (!reposando) return
        Log.i(TAG, "despierta: $motivo")
        reposando = false
        Vivo.tocada = !abrirPantalla
        sinViajeDesde = SystemClock.elapsedRealtime()
        obd = SondeoObd(this).also { it.arrancar() }
        mano.removeCallbacks(tic); mano.post(tic)
        // Android 9 deja abrir una pantalla desde aqui; desde el 10, puede que no.
        if (abrirPantalla && Ajustes.abrirAlEncender(this)) runCatching {
            startActivity(Intent(this, TableroActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun iniciar() {
        eraVacio = app.registro.vacio()
        grabador = Grabador(app.registro, Vivo.reloj, SystemClock::elapsedRealtime)
        grabador.iniciar()
        Vivo.grabando = true
        copiaPedida = true
    }

    /** Recien instalada y hay copia de la anterior: se recupera en cuanto hay permiso. */
    private fun restaurarSiEsNueva() {
        if (!eraVacio || !BaseDatos.hayPermiso(this)) return
        eraVacio = false
        Log.i(TAG, "registro nuevo: ${app.base.restaurar(app.registro)}")
    }

    private fun copiar() {
        copiaPedida = false
        ultimaCopia = SystemClock.elapsedRealtime()
        Log.i(TAG, app.base.copiar(app.registro))
    }

    // ----------------------------------------------------------------- GPS

    private fun gps() = getSystemService(LOCATION_SERVICE) as LocationManager

    @SuppressLint("MissingPermission")
    private fun soltarGps() {
        runCatching { gps().removeUpdates(oyente); if (Build.VERSION.SDK_INT >= 24) gps().removeNmeaListener(nmea) }
        gpsPedido = false
    }

    /** Android da la altura sobre el elipsoide; la del mar viene en el mensaje GGA, si el radio lo entrega. */
    private val nmea by lazy {
        OnNmeaMessageListener { m, _ -> altitudGga(m)?.let { Vivo.altitud = Vivo.Altitud(it, true, SystemClock.elapsedRealtime()) } }
    }

    /** Se repite en cada tic: el permiso o el GPS pueden aparecer despues. */
    @SuppressLint("MissingPermission")
    private fun pedirGps() {
        Vivo.gpsEncendido = runCatching { gps().isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)
        if (gpsPedido) return
        if (Build.VERSION.SDK_INT >= 23 &&
            checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
        ) return
        runCatching {
            gps().requestLocationUpdates(LocationManager.GPS_PROVIDER, 2_000L, 0f, oyente, hilo.looper)
            gpsPedido = true
            if (Build.VERSION.SDK_INT >= 24) gps().addNmeaListener(nmea, mano)
        }.onFailure { Log.w(TAG, "GPS: ${it.message}") }
    }

    private val oyente = object : LocationListener {
        override fun onLocationChanged(l: Location) {
            if (!l.hasAccuracy()) return
            val crono = cronoDelFix(l.elapsedRealtimeNanos / 1_000_000, SystemClock.elapsedRealtime())
            if (l.accuracy <= FiltroGps.PREC_MAX_M) Vivo.fix = Vivo.Fix(l.latitude, l.longitude, l.accuracy.toDouble(), crono)
            // La cruda solo vale si el GGA no ha hablado.
            if (l.hasAltitude() && Vivo.altitud.let { it == null || !it.delMar || Vivo.edad(it.relojMs) > 10_000 })
                Vivo.altitud = Vivo.Altitud(l.altitude, false, crono)
            if (!Vivo.grabando) return
            protegido {
                grabador.gps(
                    FiltroGps.Muestra(crono, l.latitude, l.longitude, l.accuracy.toDouble(), if (l.hasSpeed()) l.speed.toDouble() else null),
                    l.time,
                    Vivo.fresco(Pids.VELOCIDAD, 5_000)?.toInt(), Vivo.altitud?.takeIf { it.delMar && Vivo.edad(it.relojMs) < 10_000 }?.metros,
                )
                Vivo.viaje = grabador.viaje
                if (reposando && grabador.viaje != null) despertar("el carro se mueve", true)
            }
        }

        @Deprecated("de Android viejo: sin esto se cae al llamarlo")
        override fun onStatusChanged(p: String?, s: Int, e: Bundle?) = Unit
        override fun onProviderEnabled(p: String) = Unit
        override fun onProviderDisabled(p: String) = Unit
    }

    // -------------------------------------------------- bateria (opcional)

    private fun vigilarBateria() {
        while (vivo) {
            val mac = Ajustes.mac(this, Ajustes.Papel.BATERIA)
            if (Ajustes.bateria(this) && mac != null) {
                val bt = (getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
                val l = LectorBmsAndroid.leer(this, bt, mac)
                if (l.utilizable()) Vivo.bateria = SystemClock.elapsedRealtime() to l
                else Log.i(TAG, "batería: ${l.problemas}")
            }
            Thread.sleep(30_000)
        }
    }

    private fun aviso(texto: String): Notification {
        val abrir = PendingIntent.getActivity(
            this, 0, Intent(this, TableroActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0,
        )
        val b = if (Build.VERSION.SDK_INT >= 26) {
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
                .createNotificationChannel(NotificationChannel(CANAL, "Grabación", NotificationManager.IMPORTANCE_LOW))
            Notification.Builder(this, CANAL)
        } else {
            @Suppress("DEPRECATION") Notification.Builder(this)
        }
        return b.setSmallIcon(android.R.drawable.ic_menu_mylocation).setContentTitle("Fit").setContentText(texto)
            .setContentIntent(abrir).setOngoing(true).build()
    }

    companion object {
        private const val TAG = "Grabacion"
        private const val CANAL = "grabacion"
        private const val TIC_MS = 5_000L
        private const val COPIA_MS = 30 * 60_000L
        private const val RESUMEN_MS = 45_000L
        private const val REPOSO_MS = 60_000L
        private const val SIN_VIAJE_MS = 10 * 60_000L
        /** Mas bajo que "en marcha": despertar de mas no cuesta nada. */
        private const val DESPIERTA_V = 13.2

        @Volatile private var instancia: GrabacionService? = null
        /** Tras guardar gasolina: que la copia salga en el proximo tic. */
        @Volatile var copiaPedida = false

        fun arrancar(c: Context) {
            val i = Intent(c, GrabacionService::class.java)
            runCatching { if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i) }
                .onFailure { Log.e(TAG, "no arrancó: ${it.message}") }
        }

        fun otroAdaptador() { instancia?.obd?.cortar() }
    }
}
