package com.nonosky.fitdash.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.nonosky.fitdash.GrabacionService
import com.nonosky.fitdash.Vivo
import com.nonosky.fitdash.config.Ajustes
import com.nonosky.fitdash.viaje.Gasolina
import java.util.Date
import java.util.Locale
import kotlin.reflect.KClass

/** El tablero: tarjetas que el dueño pone y quita. */
class TableroActivity : Pantalla() {

    override val titulo = "FIT"
    override val cadaMs = 250L
    override val estadoCorto = true
    private val catalogo by lazy { Catalogo(this) }
    private var ids = listOf<String>()
    private var pagina = 0
    private lateinit var rejilla: FrameLayout
    private lateinit var pasador: Pasador
    private val puestas = mutableListOf<Pair<String, TarjetaView>>()
    private lateinit var hora: TextView
    private lateinit var ampm: TextView
    private val posicion = mutableListOf<TextView>()
    private var encima: View? = null
    private var deshacer: View? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        GrabacionService.arrancar(this)
        if (Build.VERSION.SDK_INT >= 23) {
            val faltan = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
            if (faltan.isNotEmpty()) requestPermissions(faltan.toTypedArray(), 1)
        }
    }

    // -------------------------------------------------- encabezado

    override fun cabecera(barra: LinearLayout) {
        hora = texto("", 41, TINTA, true); ampm = texto("", 18, APAGADO, true)
        barra.addView(hora, lp(WRAP_CONTENT, WRAP_CONTENT, izq = 20))
        barra.addView(ampm, lp(WRAP_CONTENT, WRAP_CONTENT, izq = 5, arr = 12))
        for ((i, n) in listOf("LAT", "LON", "ALT").withIndex()) {
            barra.addView(texto(n, 17, APAGADO, true), lp(WRAP_CONTENT, WRAP_CONTENT, izq = if (i == 0) 24 else 16))
            barra.addView(texto("--", 23, TINTA, true).also { posicion += it }, lp(WRAP_CONTENT, WRAP_CONTENT, izq = 6))
        }
        barra.addView(estado.apply { maxLines = 2 }, lp(0, WRAP_CONTENT, 1f, izq = 14, der = 14))
        barra.addView(Dibujo(true) { menu() }, lp(60, 50, der = 8))
        barra.addView(Dibujo(false) {
            Toast.makeText(this, "La pantalla se cierra. El recorrido se sigue grabando.", Toast.LENGTH_LONG).show()
            finish()
        }, lp(60, 50, der = 12))
    }

    /** Las tres lineas o la X: dibujadas, porque la letra del tablero no las trae. */
    @SuppressLint("ViewConstructor")
    private inner class Dibujo(private val lineas: Boolean, alTocar: () -> Unit) : View(this) {
        private val g = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = TINTA; strokeWidth = px(7) / 2f; strokeCap = Paint.Cap.ROUND }
        init {
            background = caja(TARJETA_AVISO, 10); contentDescription = if (lineas) "Menú" else "Cerrar"
            isClickable = true; isFocusable = true
            setOnClickListener { alTocar() }
        }
        override fun onDraw(c: Canvas) {
            val x = width / 2f; val y = height / 2f; val d = px(9).toFloat(); val l = px(13).toFloat()
            if (lineas) for (i in -1..1) c.drawLine(x - l, y + i * d, x + l, y + i * d, g)
            else { c.drawLine(x - d, y - d, x + d, y + d, g); c.drawLine(x + d, y - d, x - d, y + d, g) }
        }
    }

    private fun pintarCabecera() {
        val t = DateFormat.getTimeFormat(this).format(Date()).replace('\u00a0', ' ').replace('\u202f', ' ')
        hora.text = t.substringBefore(' '); ampm.text = t.substringAfter(' ', "")
        val f = Vivo.fix?.takeIf { Vivo.edad(it.relojMs) < 60_000 }
        val a = Vivo.altitud?.takeIf { Vivo.edad(it.relojMs) < 60_000 }
        fun poner(i: Int, s: String?, relojMs: Long?) {
            posicion[i].text = s ?: "--"
            posicion[i].alpha = if (relojMs != null && Vivo.edad(relojMs) > 5_000) 0.5f else 1f
        }
        poner(0, f?.let { "%.5f".format(Locale.US, it.lat) }, f?.relojMs)
        poner(1, f?.let { "%.5f".format(Locale.US, it.lon) }, f?.relojMs)
        poner(2, a?.let { (if (it.delMar) "" else "≈ ") + miles(it.metros) + " m" }, a?.relojMs)
    }

    // -------------------------------------------------- menu y lista

    private fun encima(v: View) {
        tapar()
        encima = v
        // Se come los toques: lo de abajo no se mueve.
        v.isClickable = true; v.setBackgroundColor(0xF2000000.toInt()); v.setPadding(px(12), px(4), px(12), px(12))
        capa.addView(v, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    private fun tapar(): Boolean {
        val v = encima ?: return false
        capa.removeView(v); encima = null
        return true
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (!tapar()) @Suppress("DEPRECATION") super.onBackPressed() }

    private fun menu() {
        if (encima?.tag == MENU) { tapar(); return }
        val todo = columna().apply { tag = MENU }
        listOf<Pair<String, KClass<out Activity>>>(
            "DATOS" to DatosActivity::class, "CÓDIGOS" to CodigosActivity::class, "RECORRIDOS" to RecorridosActivity::class,
            "GASOLINA" to GasolinaActivity::class, "HORAS Y KM" to HorasActivity::class, "CONFIGURACIÓN" to ConfiguracionActivity::class,
        ).chunked(3).forEachIndexed { f, tres ->
            todo.addView(fila().apply {
                tres.forEachIndexed { i, (t, c) ->
                    addView(boton(t, TINTA, 32, TARJETA_AVISO) { tapar(); startActivity(Intent(this@TableroActivity, c.java)) }, lp(0, MATCH_PARENT, 1f, izq = if (i == 0) 0 else 12))
                }
            }, lp(MATCH_PARENT, 0, 1f, arr = if (f == 0) 0 else 12))
        }
        encima(todo)
    }

    /** La lista de datos para poner en el espacio [en]. */
    private fun agregar(en: Int) {
        val todo = columna()
        todo.addView(fila().apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(texto(if (Vivo.soportados.isEmpty()) "Elegí un dato (con el carro conectado salen más)" else "Elegí un dato", 25, TINTA, true), lp(0, WRAP_CONTENT, 1f, izq = 6))
            addView(boton("CERRAR", ARENA, 20, TARJETA_AVISO) { tapar() }, lp(140, 50))
        }, lp(MATCH_PARENT, 58, abajo = 4))
        val opciones = catalogo.opciones().filter { it.id !in ids }.map { o -> { opcion(o, en) } }
        todo.addView(Paginado(this, 4, 2).apply { poner(opciones) }, lp(MATCH_PARENT, 0, 1f))
        encima(todo)
    }

    private fun opcion(o: Catalogo.Opcion, en: Int): View = tarjeta().apply {
        setPadding(px(16), 0, px(16), 0); gravity = Gravity.CENTER_VERTICAL
        addView(texto(o.nombre, 23, TINTA, true))
        addView(texto(o.explica, 17, APAGADO).apply { maxLines = 2 }, lp(MATCH_PARENT, WRAP_CONTENT, arr = 2))
        setOnClickListener {
            tapar()
            val l = ids.toMutableList()
            while (l.size <= en) l += ""
            l[en] = o.id
            guardar(l)
            pagina = if (en < Catalogo.PRIMERA) 0 else 1 + (en - Catalogo.PRIMERA) / Catalogo.OTRAS
            pintarTarjetas()
        }
    }

    // -------------------------------------------------- tarjetas

    override fun construir() {
        cuerpo.orientation = LinearLayout.VERTICAL
        rejilla = FrameLayout(this)
        pasador = Pasador(this) { d -> if (pagina + d in 0 until paginas()) { pagina += d; pintarTarjetas() } }
        cuerpo.addView(rejilla, lp(MATCH_PARENT, 0, 1f))
        cuerpo.addView(pasador, lp(MATCH_PARENT, 46, arr = 8))
        rejilla.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob -> if (r - l != or - ol || b - t != ob - ot) rejilla.post { pintarTarjetas() } }
        ids = Ajustes.tarjetas(this) ?: Catalogo.DE_FABRICA
        pintarTarjetas()
    }

    private fun paginas() = 1 + ((ids.size - Catalogo.PRIMERA).coerceAtLeast(0) + Catalogo.OTRAS - 1) / Catalogo.OTRAS

    private fun guardar(nuevas: List<String>) {
        ids = nuevas.take(Catalogo.PRIMERA) + nuevas.drop(Catalogo.PRIMERA).dropLastWhile { it.isEmpty() }
        Ajustes.tarjetas(this, ids)
        pagina = pagina.coerceAtMost(paginas() - 1)
        pintarTarjetas()
    }

    private fun pintarTarjetas() {
        puestas.clear()
        rejilla.removeAllViews()
        pasador.pintar(pagina, paginas())
        val w = rejilla.width; val h = rejilla.height; val sep = px(8)
        if (w == 0 || h == 0) return
        val cw = (w - 3 * sep) / 4; val ch = (h - 2 * sep) / 3
        val desde = if (pagina == 0) 0 else Catalogo.PRIMERA + (pagina - 1) * Catalogo.OTRAS
        val sitios = if (pagina == 0) SITIOS else (0 until Catalogo.OTRAS).map { intArrayOf(it % 4, it / 4, 1) }
        for ((i, s) in sitios.withIndex()) {
            val en = desde + i
            val id = ids.getOrNull(en).orEmpty()
            val v = if (id.isEmpty()) MasView(this).apply { setOnClickListener { agregar(en) } }
            else TarjetaView(this, s[2] == 2).also { t -> puestas += id to t; t.poner(catalogo.cara(id)); t.setOnClickListener { tocar(en) } }
            rejilla.addView(v, FrameLayout.LayoutParams(cw * s[2] + sep * (s[2] - 1), ch * s[2] + sep * (s[2] - 1)).apply {
                leftMargin = s[0] * (cw + sep); topMargin = s[1] * (ch + sep)
            })
        }
        pedirVisibles()
    }

    private fun pedirVisibles() { Vivo.visibles = puestas.flatMap { catalogo.pids(it.first) }.toSet() }

    private fun tocar(i: Int) {
        cuadro(
            catalogo.cara(ids[i]).titulo, "Solo cambia lo que se ve. Lo grabado no se toca.",
            "CERRAR" to {},
            "QUITAR" to {
                val antes = ids
                guardar(ids.toMutableList().also { it[i] = "" })
                ofrecerDeshacer(antes)
            },
            "OTRA MÁS" to { agregar(ids.indexOf("").takeIf { it >= 0 } ?: ids.size) },
            "CAMBIAR" to { agregar(i) },
        )
    }

    private fun ofrecerDeshacer(antes: List<String>) {
        deshacer?.let { capa.removeView(it) }
        val b = boton("Tarjeta quitada.   DESHACER", FONDO, 22, ACENTO) { deshacer?.let { capa.removeView(it) }; guardar(antes) }
        deshacer = b
        capa.addView(b, FrameLayout.LayoutParams(px(380), px(60), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = px(16) })
        mano.postDelayed({ capa.removeView(b) }, 8_000)
    }

    private var viajeMs = 0L
    private var gasolinaMs = 0L

    override fun refrescar() {
        pintarCabecera()
        puestas.forEach { (id, v) -> v.poner(catalogo.cara(id)) }
        val t = SystemClock.elapsedRealtime()
        if (viajeMs == 0L || t - viajeMs > 2_000) {
            viajeMs = t
            pedirVisibles()
            consultar({ r -> Triple(Vivo.viaje?.let(r::viaje) ?: r.viajes(1).firstOrNull(), Vivo.viaje != null, r.hoy(Vivo.reloj.ahora())) }) { (v, si, dia) ->
                catalogo.viaje = v; catalogo.enCurso = si; catalogo.hoy = dia
            }
        }
        if (gasolinaMs == 0L || t - gasolinaMs > 30_000) {
            gasolinaMs = t
            consultar({ Gasolina.resumen(it, Ajustes.tanque(this)) }) { catalogo.gasolina = it }
        }
    }

    override fun onResume() { viajeMs = 0; gasolinaMs = 0; super.onResume() }
    override fun onPause() { super.onPause(); Vivo.visibles = emptySet() }

    private companion object {
        const val MENU = "menu"
        /** columna, fila y tamaño de cada espacio de la primera pagina. */
        val SITIOS = listOf(
            intArrayOf(0, 0, 1), intArrayOf(1, 0, 2), intArrayOf(3, 0, 1), intArrayOf(0, 1, 1), intArrayOf(3, 1, 1),
            intArrayOf(0, 2, 1), intArrayOf(1, 2, 1), intArrayOf(2, 2, 1), intArrayOf(3, 2, 1),
        )
    }
}
