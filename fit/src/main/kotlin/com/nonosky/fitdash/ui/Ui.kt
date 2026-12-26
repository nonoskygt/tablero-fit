package com.nonosky.fitdash.ui

import com.nonosky.fitdash.viaje.AlertaCalor
import com.nonosky.fitdash.viaje.Gasolina
import com.nonosky.fitdash.config.Ajustes
import android.content.Intent
import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.nonosky.fitdash.FitApp
import com.nonosky.fitdash.GrabacionService
import com.nonosky.fitdash.Vivo
import com.nonosky.fitdash.datos.Registro
import com.nonosky.fitdash.obd.SondeoObd
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.SimpleTimeZone
import java.util.concurrent.Executors

// Tablero de carro negro: blanco, grises y naranja. Sin verde, por pedido del dueño.
val FONDO = Color.parseColor("#000000")
val TARJETA = Color.parseColor("#15171A")
val TARJETA_AVISO = Color.parseColor("#23262B")
val BORDE = Color.parseColor("#34383F")
val TINTA = Color.parseColor("#FFFFFF")
val ARENA = Color.parseColor("#C9CED6")
val APAGADO = Color.parseColor("#B4BAC3")
val ACENTO = Color.parseColor("#FF6A1A")
val FRIO = Color.parseColor("#4C8DFF")
val AMBAR = Color.parseColor("#FFB020")
val ROJO = Color.parseColor("#FF5A5E")

/** Todo se escribe y se lee de la base aqui, para no trabar la pantalla. */
private val FONDO_HILO = Executors.newSingleThreadExecutor()

/**
 * Base de las pantallas. Se dibujan con medidas de 1024x544 —lo que deja libre
 * la barra del radio— y se escalan al tamaño real, sin depender de la densidad.
 *
 * NADA se desliza: lo que no cabe va por paginas ([Paginado], [TextoPaginado]).
 */
abstract class Pantalla : Activity() {

    protected val registro: Registro get() = (application as FitApp).registro
    protected val mano = Handler(Looper.getMainLooper())
    private var escala = 1f
    protected lateinit var estado: TextView
    protected lateinit var cuerpo: LinearLayout
    /** Encima de todo el cuerpo: el menu y la lista de tarjetas. */
    protected lateinit var capa: FrameLayout
    protected abstract val titulo: String
    private var lista = false
    private var apagones = 0
    private var resumen: Dialog? = null

    val fuentes by lazy { listOf("Medium", "SemiBold", "Bold").map { Typeface.createFromAsset(assets, "fuentes/BarlowCondensed-$it.ttf") } }

    protected abstract fun construir()
    /** Cada [cadaMs] mientras se ve. */
    protected open fun refrescar() {}
    protected open val cadaMs = 1000L
    protected open fun cabecera(barra: LinearLayout) {
        barra.addView(boton("‹  VOLVER", TINTA, 21) { finish() }, lp(140, 48, izq = 12))
        barra.addView(texto(titulo, 26, TINTA, true).apply { letterSpacing = 0.06f; gravity = Gravity.CENTER_VERTICAL }, lp(WRAP_CONTENT, MATCH_PARENT, izq = 20))
        barra.addView(estado, lp(0, WRAP_CONTENT, 1f, izq = 20, der = 20))
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        apagones = Vivo.apagones
        val raiz = object : FrameLayout(this) {
            // La medida de verdad, ya sin la barra del radio, mida lo que mida.
            override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
                if (lista || w == 0 || h == 0) return
                lista = true
                escala = minOf(w / 1024f, h / 544f)
                post { if (!isDestroyed) { armar(this); latir() } }
            }
        }
        raiz.setBackgroundColor(FONDO)
        setContentView(raiz)
    }

    private fun armar(raiz: FrameLayout) {
        estado = texto("", 17, APAGADO).apply { gravity = Gravity.END }
        val todo = columna()
        todo.addView(fila().apply { gravity = Gravity.CENTER_VERTICAL; cabecera(this) }, lp(MATCH_PARENT, 56))
        capa = FrameLayout(this)
        cuerpo = fila().apply { setPadding(px(12), 0, px(12), px(12)) }
        capa.addView(cuerpo, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        todo.addView(capa, lp(MATCH_PARENT, 0, 1f))
        raiz.addView(todo, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        construir()
        armada = true
    }

    private var armada = false
    private val latido = Runnable { latir() }
    private var visible = false

    private fun latir() {
        mano.removeCallbacks(latido)
        if (!visible) return
        if (apagones != Vivo.apagones) { finishAffinity(); return }
        if (armada) { pintarEstado(); refrescar(); finDeViaje(); avisar() }
        mano.postDelayed(latido, cadaMs)
    }

    override fun onResume() {
        super.onResume()
        visible = true
        // Si la app se habia apagado sola, abrirla la despierta.
        if (apagones != Vivo.apagones) { apagones = Vivo.apagones; GrabacionService.arrancar(this) }
        SondeoObd.pantallaEncendida = true
        latir()
    }

    override fun onPause() {
        super.onPause()
        visible = false
        SondeoObd.pantallaEncendida = false
        mano.removeCallbacks(latido)
    }

    override fun onUserInteraction() { Vivo.tocada = true }

    private var puesto: View? = null

    /** Los mensajes de la app. Los normales se quitan solos; el grave, solo al tocarlo. */
    private fun avisar() {
        val a = Vivo.avisos.peek() ?: return
        // Un "motor caliente" de hace rato ya no dice la verdad.
        if (a.grave && Vivo.edad(a.relojMs) > AlertaCalor.REPITE_MS) { Vivo.avisos.remove(a); return }
        if (Vivo.fin != null || puesto != null && !a.grave) return
        Vivo.avisos.remove(a)
        puesto?.let { capa.removeView(it) }
        val b = boton(a.texto, TINTA, 32, if (a.grave) 0xFFB3141A.toInt() else TARJETA_AVISO) {}
        fun quitar() { capa.removeView(b); if (puesto === b) puesto = null }
        b.setPadding(px(28), px(22), px(28), px(22))
        b.setOnClickListener { quitar(); if (a.abreCodigos) startActivity(Intent(this, CodigosActivity::class.java)) }
        puesto = b
        capa.addView(b, FrameLayout.LayoutParams(px(820), WRAP_CONTENT, Gravity.CENTER))
        if (!a.grave) mano.postDelayed({ quitar() }, 30_000)
    }

    /** El viaje termino: resumen y cuenta regresiva para que la app se apague sola. */
    private fun finDeViaje() {
        val f = Vivo.fin
        if (f == null) { resumen?.dismiss(); resumen = null; return }
        val cuenta = "La app se apaga en ${((f.hasta - SystemClock.elapsedRealtime()) / 1000).coerceAtLeast(0)} s"
        resumen?.let { it.findViewById<TextView>(R_CUENTA)?.text = cuenta; return }
        val datos = columna()
        resumen = cuadro("VIAJE TERMINADO", columna().apply {
            addView(datos)
            addView(texto(cuenta, 22, AMBAR, true).apply { id = R_CUENTA }, lp(MATCH_PARENT, WRAP_CONTENT, arr = 12))
        }, "VER MAPA" to {
            Vivo.fin = null; Vivo.tocada = true
            startActivity(Intent(this, MapaActivity::class.java).putExtra(MapaActivity.VIAJE, f.viaje))
        }, "SEGUIR ABIERTA" to { Vivo.fin = null; Vivo.tocada = true }).apply { setCancelable(false) }
        consultar({ r -> r.viaje(f.viaje)?.let { it to Gasolina.gasto(r, it, Gasolina.resumen(r, Ajustes.tanque(this)), Ajustes.precio(this)) } }) { par ->
            val (v, g) = par ?: return@consultar
            datos.addView(renglon("Horario", "${hora(v.inicioMs)} a ${hora(v.finMs ?: v.inicioMs)}"))
            datos.addView(renglon("Tiempo encendido", motor(v.medidoMs, v.estimadoMs)))
            datos.addView(renglon("Recorrido", km(v.distM)))
            datos.addView(renglon("Gasto", g?.let { listOfNotNull(it.texto, it.cent?.let { c -> "≈ ${quetzales(c)}" }).joinToString(" · ") } ?: "--", ACENTO))
        }
    }

    private fun pintarEstado() {
        val fix = Vivo.fix
        val gps = when {
            !Vivo.gpsEncendido -> "GPS apagado"
            fix == null || Vivo.edad(fix.relojMs) > 15_000 -> "GPS sin señal"
            else -> "GPS ±${fix.precM.toInt()} m"
        }
        val graba = when {
            Vivo.fallo != null -> "NO SE ESTÁ GRABANDO"
            !Vivo.grabando -> "Iniciando"
            Vivo.viaje != null -> "Grabando"
            else -> "Listo"
        }
        val obd = Vivo.enlace == Vivo.Enlace.EN_LINEA
        val bien = obd && gps.startsWith("GPS ±") && Vivo.fallo == null
        mostrarEstado(if (estadoCorto) listOf(if (obd) "OBD" else "Sin OBD", if (gps.startsWith("GPS ±")) "GPS" else "Sin GPS", graba).joinToString(" · ")
            else "${Vivo.enlace.texto}  ·  $gps  ·  $graba", if (Vivo.fallo != null) ROJO else if (bien) APAGADO else AMBAR)
    }

    protected open val estadoCorto = false
    protected open fun mostrarEstado(t: String, color: Int) { estado.text = t; estado.setTextColor(color) }

    /** Lee la base en segundo plano y pinta en la pantalla, si sigue abierta. */
    protected fun <T> consultar(leer: (Registro) -> T, alFallar: (Exception) -> Unit = {}, pintar: (T) -> Unit) {
        FONDO_HILO.execute {
            try {
                val r = leer(registro)
                mano.post { if (!isDestroyed) pintar(r) }
            } catch (e: Exception) {
                android.util.Log.e("Pantalla", "consulta", e)
                mano.post { if (!isDestroyed) alFallar(e) }
            }
        }
    }

    // -------------------------------------------------------------- piezas

    fun px(v: Int) = (v * escala).toInt()

    fun lp(w: Int, h: Int, peso: Float = 0f, izq: Int = 0, arr: Int = 0, der: Int = 0, abajo: Int = 0) =
        LinearLayout.LayoutParams(if (w > 0) px(w) else w, if (h > 0) px(h) else h, peso)
            .apply { setMargins(px(izq), px(arr), px(der), px(abajo)) }

    fun fila() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    fun columna() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    fun texto(t: CharSequence, tam: Int, color: Int = TINTA, negrita: Boolean = false) = TextView(this).apply {
        text = t
        // La letra es angosta: un punto mas grande se lee igual que antes y ocupa menos.
        setTextSize(TypedValue.COMPLEX_UNIT_PX, px(tam) * 1.12f)
        setTextColor(color)
        includeFontPadding = false
        fontFeatureSettings = "tnum"
        typeface = fuentes[if (negrita) 2 else 0]
    }

    fun caja(color: Int, radio: Int = 12) = GradientDrawable().apply {
        if (color == TARJETA) { orientation = GradientDrawable.Orientation.TOP_BOTTOM; colors = intArrayOf(TARJETA, 0xFF0C0D0F.toInt()) } else setColor(color)
        cornerRadius = px(radio).toFloat()
        if (color == TARJETA || color == TARJETA_AVISO) setStroke(px(1).coerceAtLeast(1), BORDE)
    }

    fun tarjeta(rotulo: String? = null, color: Int = TARJETA) = columna().apply {
        background = caja(color)
        setPadding(px(16), px(12), px(16), px(12))
        if (rotulo != null) addView(rotulo(rotulo))
    }

    fun rotulo(t: String) = texto(t.uppercase(), 15, ARENA, true).apply {
        letterSpacing = 0.06f; maxLines = 1; setPadding(0, 0, 0, px(5))
    }

    fun boton(t: String, color: Int = TINTA, tam: Int = 22, fondo: Int = TARJETA, alTocar: () -> Unit) =
        texto(t, tam, color, true).apply {
            gravity = Gravity.CENTER
            background = RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), caja(fondo), null)
            isClickable = true; isFocusable = true
            setOnClickListener { alTocar() }
        }


    /** Cuadro con botones que se aciertan manejando; los de Android son diminutos aqui. */
    fun cuadro(titulo: String, contenido: View, vararg botones: Pair<String, () -> Unit>): Dialog = Dialog(this).apply {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(columna().apply {
            background = caja(TARJETA_AVISO); setPadding(px(26), px(22), px(26), px(22))
            addView(texto(titulo, 28, TINTA, true), lp(MATCH_PARENT, WRAP_CONTENT, abajo = 12))
            addView(contenido)
            addView(fila().apply {
                botones.forEachIndexed { i, (t, f) ->
                    val si = botones.size > 1 && i == botones.lastIndex
                    addView(boton(t, if (si) FONDO else ARENA, 23, if (si) ACENTO else TARJETA) { dismiss(); f() }, lp(0, 72, 1f, izq = if (i == 0) 0 else 12))
                }
            }, lp(MATCH_PARENT, WRAP_CONTENT, arr = 20))
        })
        show()
        window?.setBackgroundDrawable(ColorDrawable(0))
        window?.setLayout(px(740), WRAP_CONTENT)
    }

    fun cuadro(titulo: String, mensaje: String, vararg botones: Pair<String, () -> Unit>) =
        cuadro(titulo, texto(mensaje, 22, TINTA).apply { setLineSpacing(0f, 1.15f) }, *botones)

    /** Rotulo a la izquierda, valor a la derecha. */
    fun renglon(nombre: String, valor: String, color: Int = TINTA) = fila().apply {
        setPadding(0, px(5), 0, px(5))
        addView(texto(nombre, 19, APAGADO), lp(0, WRAP_CONTENT, 1f))
        addView(texto(valor, 20, color, true))
    }
}

private const val R_CUENTA = 0x00F17001

// ------------------------------------------------------------------ formatos

/** Hora de Guatemala, UTC-6 fija, aunque el radio venga en otra zona. */
private fun formato(p: String) = SimpleDateFormat(p, Locale("es", "GT")).apply { timeZone = SimpleTimeZone(-6 * 3_600_000, "GT") }

fun fecha(ms: Long): String = formato("EEE d MMM yyyy").format(Date(ms))
fun hora(ms: Long): String = formato("HH:mm").format(Date(ms))
/** `2026-12-19` a `sáb 19 dic 2026`, y `2026-12` a `diciembre 2026`. */
fun periodo(clave: String): String =
    if (clave.length == 7) formato("MMMM yyyy").format(formato("yyyy-MM").parse(clave)!!)
    else fecha(formato("yyyy-MM-dd").parse(clave)!!.time)

fun km(m: Double): String = "%.1f km".format(Locale.US, m / 1000)
fun duracion(ms: Long): String = (ms / 60_000).let { if (it >= 60) "${it / 60} h %02d min".format(it % 60) else "$it min" }
fun quetzales(cent: Long): String = "Q%,d.%02d".format(Locale.US, cent / 100, cent % 100)
fun galones(mil: Long): String = "%.3f".format(Locale.US, mil / 1000.0).trimEnd('0').trimEnd('.')

/** Motor encendido sin mezclar lo medido con lo estimado. */
fun motor(medidoMs: Long, estimadoMs: Long): String = when {
    estimadoMs < 60_000 -> duracion(medidoMs)
    medidoMs < 60_000 -> "≈ ${duracion(estimadoMs)} estimado"
    else -> "${duracion(medidoMs)} + ≈ ${duracion(estimadoMs)} est."
}

/** `2026-12` de un momento, en hora de Guatemala. */
fun mesDe(ms: Long): String = formato("yyyy-MM").format(Date(ms))

/** Miles con espacio angosto: 4 850. */
fun miles(n: Double): String = "%,d".format(Locale.US, Math.round(n)).replace(',', '\u2009')

fun hace(ms: Long): String = when {
    ms < 60_000 -> "hace ${ms.coerceAtLeast(0) / 1000} s"
    ms < 3_600_000 -> "hace ${ms / 60_000} min"
    ms < 48 * 3_600_000L -> "hace ${ms / 3_600_000} h"
    else -> "hace ${ms / 86_400_000} días"
}
