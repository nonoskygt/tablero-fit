package com.nonosky.fitdash.ui

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import com.nonosky.fitdash.BuildConfig
import com.nonosky.fitdash.FitApp
import com.nonosky.fitdash.GrabacionService
import com.nonosky.fitdash.Vivo
import com.nonosky.fitdash.bateria.LectorBmsAndroid
import com.nonosky.fitdash.bt.ObdPairing
import com.nonosky.fitdash.config.Ajustes
import com.nonosky.fitdash.config.Ajustes.Papel
import com.nonosky.fitdash.datos.BaseDatos
import com.nonosky.fitdash.mapa.Mapa
import kotlin.concurrent.thread

@SuppressLint("MissingPermission")
class ConfiguracionActivity : Pantalla() {
    override val titulo = "CONFIGURACIÓN"
    private lateinit var hojas: Paginado
    private val opciones = mutableListOf<() -> View>()
    private var emparejador: ObdPairing? = null

    override fun construir() {
        hojas = Paginado(this, 4)
        cuerpo.orientation = LinearLayout.VERTICAL
        cuerpo.addView(hojas, lp(MATCH_PARENT, 0, 1f))
        cuerpo.addView(texto("Fit ${BuildConfig.VERSION_NAME}   ·   Mapa: ${Mapa.ATRIBUCION} (ODbL, LGPL)   ·   Letra: Barlow Condensed (OFL)", 15, APAGADO), lp(MATCH_PARENT, WRAP_CONTENT, arr = 8, izq = 4))
        pintar()
    }

    private fun pintar() {
        opciones.clear()
        opcion("Adaptador OBD2", Ajustes.nombre(this, Papel.OBD) ?: "Sin elegir. Enchufalo al carro y poné la llave en contacto.", "ELEGIR") { elegir(Papel.OBD) }
        val bat = Ajustes.bateria(this)
        interruptor("Batería de litio", if (bat) "Encendida: agregá su tarjeta con + MÁS en el tablero." else "Apagada. Encendela cuando el carro tenga la batería.", bat) {
            Ajustes.bateria(this, !bat); Vivo.bateria = null; pintar()
        }
        if (bat) opcion("Cuál batería", Ajustes.nombre(this, Papel.BATERIA) ?: "Sin elegir.", "ELEGIR") { elegir(Papel.BATERIA) }
        val abrir = Ajustes.abrirAlEncender(this)
        interruptor("Abrir al encender el radio", "Los recorridos se graban igual, esté encendido o apagado.", abrir) { Ajustes.abrirAlEncender(this, !abrir); pintar() }
        if (!Vivo.gpsEncendido) opcion("GPS apagado", "Sin GPS no hay recorridos.", "ENCENDER") { startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
        opcion(
            "Copia de seguridad",
            (if (Vivo.copiaMs == 0L) "Sin copia desde que encendió el radio." else "Última: ${fecha(Vivo.copiaMs)}, ${hora(Vivo.copiaMs)}.") +
                " Se hace sola en la carpeta Fit del radio.", "RECUPERAR",
        ) { recuperar() }
        val t = Ajustes.tanque(this); val v = Ajustes.vtec(this); val l = Ajustes.litros(this)
        pasos("Tanque de gasolina", "Capacidad para calcular los galones.", "%.1f gal".format(java.util.Locale.US, t)) { Ajustes.tanque(this, (t + it * 0.1).coerceIn(8.0, 14.0)); pintar() }
        pasos("VTEC", "Desde cuántas RPM se da por activo. Es un estimado.", "$v rpm") { Ajustes.vtec(this, (v + it * 100).coerceIn(2000, 6500)); pintar() }
        opcion("Motor", "Cilindrada para calcular el consumo.", "%.1f L".format(java.util.Locale.US, l)) { Ajustes.litros(this, if (l < 1.4) 1.5 else 1.3); pintar() }
        hojas.poner(opciones.toList(), false)
    }

    private fun opcion(nombre: String, detalle: String, accion: String, alTocar: () -> Unit) =
        renglonAjuste(nombre, detalle, boton(accion, ARENA, 19, TARJETA_AVISO, alTocar))

    private fun interruptor(nombre: String, detalle: String, si: Boolean, alTocar: () -> Unit) =
        renglonAjuste(nombre, detalle, boton(if (si) "ENCENDIDO" else "APAGADO", if (si) FONDO else ARENA, 19, if (si) ACENTO else TARJETA_AVISO, alTocar))

    private fun pasos(nombre: String, detalle: String, valor: String, mover: (Int) -> Unit) = renglonAjuste(nombre, detalle, fila().apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(boton("−", TINTA, 30, TARJETA_AVISO) { mover(-1) }, lp(70, 62))
        addView(texto(valor, 23, TINTA, true).apply { gravity = Gravity.CENTER }, lp(0, WRAP_CONTENT, 1f))
        addView(boton("+", TINTA, 30, TARJETA_AVISO) { mover(1) }, lp(70, 62))
    }, 280)

    private fun renglonAjuste(nombre: String, detalle: String, control: View, ancho: Int = 180) {
        // Al pasar de hoja la fila se arma otra vez: el control se suelta de la anterior.
        opciones += { (control.parent as? LinearLayout)?.removeView(control); fila().apply {
            background = caja(TARJETA); gravity = Gravity.CENTER_VERTICAL; setPadding(px(18), 0, px(12), 0)
            addView(columna().apply {
                addView(texto(nombre, 23, TINTA, true)); addView(texto(detalle, 17, APAGADO), lp(MATCH_PARENT, WRAP_CONTENT, arr = 5))
            }, lp(0, WRAP_CONTENT, 1f, der = 12))
            addView(control, lp(ancho, 62))
        } }
    }

    private fun recuperar() {
        cuadro(
            "¿Recuperar la copia?",
            "Agrega los viajes y la gasolina que estén en la carpeta ${BaseDatos.carpeta()} y aquí falten. No borra nada.",
            "CANCELAR" to {}, "RECUPERAR" to {
                val app = application as FitApp
                consultar({ app.base.restaurar(it) }, alFallar = { avisar("No se pudo: ${it.message}") }) { avisar(it) }
            },
        )
    }

    private fun avisar(t: String) { cuadro("Configuración", t, "LISTO" to {}) }

    // ------------------------------------------------- elegir por Bluetooth

    private fun elegir(p: Papel) {
        val bt = (getSystemService(BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
            ?: return avisar("Este radio no le da Bluetooth a las aplicaciones.")
        if (!bt.isEnabled) return avisar("El Bluetooth del radio está apagado. Encendelo y volvé a intentar.")

        val filas = Paginado(this, 3); val vistas = mutableListOf<() -> View>()
        val estado = texto("Buscando… (hasta 15 segundos)", 18, AMBAR)
        val marco = columna().apply { addView(estado, lp(MATCH_PARENT, WRAP_CONTENT)); addView(filas, lp(MATCH_PARENT, 290, arr = 8)) }
        val dialogo = cuadro("Elegí: ${p.rotulo}", marco, "CERRAR" to {})

        fun agregar(nombre: String?, mac: String, pista: String?, destacar: Boolean, alTocar: () -> Unit) { vistas += { tarjeta().apply {
            setPadding(px(16), 0, px(16), 0); gravity = Gravity.CENTER_VERTICAL
            addView(texto(nombre ?: "Sin nombre", 22, if (destacar) ACENTO else TINTA, true))
            addView(texto(listOfNotNull(mac, pista).joinToString("   ·   "), 16, APAGADO), lp(MATCH_PARENT, WRAP_CONTENT, arr = 4))
            setOnClickListener { alTocar() }
        } } }

        if (p == Papel.OBD) {
            val e = ObdPairing(this, bt); emparejador = e
            e.start(object : ObdPairing.Listener {
                override fun onDevices(devices: List<BluetoothDevice>) {
                    vistas.clear()
                    devices.forEach { d ->
                        val parece = ObdPairing.looksLikeObd(d)
                        agregar(d.name, d.address, if (parece) "parece un adaptador OBD" else null, parece) {
                            Ajustes.asignar(this@ConfiguracionActivity, p, d.address, d.name)
                            estado.text = "Emparejando con ${d.name ?: d.address}…"
                            e.bond(d)
                        }
                    }
                    filas.poner(vistas.toList(), false)
                }
                override fun onBonded(device: BluetoothDevice) {
                    estado.text = "Emparejado con ${device.name ?: device.address}. Ya podés cerrar."
                    GrabacionService.otroAdaptador()
                }
                // No es un fallo: muchos clones se dejan usar sin emparejar.
                override fun onBondFailed(device: BluetoothDevice) {
                    estado.text = "No se emparejó, pero se prueba así. Cerrá y mirá arriba si conecta."
                    GrabacionService.otroAdaptador()
                }
                override fun onScanFinished() { if (vistas.isEmpty()) estado.text = "No salió ninguno. Revisá que esté enchufado." }
            })
            e.scan()
        } else thread(name = "buscar-bateria") {
            val vistos = LectorBmsAndroid.barrer(bt, 12).sortedByDescending { it.third }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                estado.text = if (vistos.isEmpty()) "No se vio ninguna batería cerca." else "Tocá la tuya:"
                vistos.forEach { (mac, nombre, senal) ->
                    agregar(nombre, mac, "$senal dBm", false) { Ajustes.asignar(this, p, mac, nombre); estado.text = "Elegida: ${nombre ?: mac}" }
                }
                filas.poner(vistas.toList())
            }
        }
        dialogo.setOnDismissListener { emparejador?.stop(); emparejador = null; pintar() }
    }

    override fun onDestroy() {
        emparejador?.stop()
        super.onDestroy()
    }
}
