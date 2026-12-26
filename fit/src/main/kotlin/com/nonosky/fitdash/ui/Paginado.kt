package com.nonosky.fitdash.ui

import android.annotation.SuppressLint
import android.text.Layout
import android.text.StaticLayout
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.LinearLayout
import android.widget.TextView

/** Los botones ‹ › y "1 de 3". Con una sola pagina no ocupan lugar. */
@SuppressLint("ViewConstructor")
class Pasador(p: Pantalla, ir: (Int) -> Unit) : LinearLayout(p) {
    private val cual = p.texto("", 21, APAGADO, true).apply { gravity = Gravity.CENTER }
    private val antes = p.boton("‹", TINTA, 32) { ir(-1) }
    private val luego = p.boton("›", TINTA, 32) { ir(1) }
    init {
        addView(antes, p.lp(0, MATCH_PARENT, 1f)); addView(cual, p.lp(0, MATCH_PARENT, 1f)); addView(luego, p.lp(0, MATCH_PARENT, 1f))
    }
    fun pintar(pagina: Int, paginas: Int) {
        visibility = if (paginas > 1) View.VISIBLE else View.GONE
        cual.text = "${pagina + 1} de $paginas"
        antes.alpha = if (pagina > 0) 1f else 0.3f; luego.alpha = if (pagina < paginas - 1) 1f else 0.3f
    }
}

/** Una cuadricula fija de [filas] x [columnas] que pasa de pagina; nunca se desliza. */
@SuppressLint("ViewConstructor")
class Paginado(private val p: Pantalla, private val filas: Int, private val columnas: Int = 1, private val alPasar: () -> Unit = {}) : LinearLayout(p) {
    private val hoja = p.columna()
    private val pasador = Pasador(p) { d -> if (pagina + d in 0 until paginas) { pagina += d; pintar(); alPasar() } }
    private var cosas: List<() -> View> = emptyList()
    var pagina = 0; private set
    private val paginas get() = ((cosas.size + filas * columnas - 1) / (filas * columnas)).coerceAtLeast(1)

    init {
        orientation = VERTICAL
        addView(hoja, p.lp(MATCH_PARENT, 0, 1f))
        addView(pasador, p.lp(MATCH_PARENT, 52, arr = 8))
    }

    /** Las vistas se crean solo cuando les toca verse. */
    fun poner(nuevas: List<() -> View>, desdeElPrincipio: Boolean = true) {
        cosas = nuevas
        pagina = if (desdeElPrincipio) 0 else pagina.coerceAtMost(paginas - 1)
        pintar()
    }

    private fun pintar() {
        hoja.removeAllViews()
        val deEsta = cosas.drop(pagina * filas * columnas).take(filas * columnas).chunked(columnas)
        for (f in 0 until filas) hoja.addView(p.fila().apply {
            for (c in 0 until columnas)
                addView(deEsta.getOrNull(f)?.getOrNull(c)?.invoke() ?: View(context), p.lp(0, MATCH_PARENT, 1f, izq = if (c == 0) 0 else 8))
        }, p.lp(MATCH_PARENT, 0, 1f, arr = if (f == 0) 0 else 8))
        pasador.pintar(pagina, paginas)
    }
}

/** Un texto largo repartido en paginas enteras, cortando entre renglones. */
@SuppressLint("ViewConstructor")
class TextoPaginado(private val p: Pantalla) : LinearLayout(p) {
    private val t: TextView = p.texto("", 20).apply { setLineSpacing(0f, 1.12f) }
    private val pasador = Pasador(p) { d -> if (pagina + d in cortes.indices) { pagina += d; pintar() } }
    private var todo: CharSequence = ""
    private var cortes = listOf(0 to 0)
    private var pagina = 0

    init {
        orientation = VERTICAL
        background = p.caja(TARJETA)
        setPadding(p.px(18), p.px(14), p.px(18), p.px(12))
        addView(t, p.lp(MATCH_PARENT, 0, 1f))
        addView(pasador, p.lp(MATCH_PARENT, 52, arr = 8))
    }

    fun poner(texto: CharSequence) { todo = texto; pagina = 0; if (width > 0) repartir() }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { post { repartir() } }

    private fun repartir() {
        val ancho = width - paddingLeft - paddingRight
        val alto = height - paddingTop - paddingBottom
        if (ancho <= 0 || alto <= 0) return
        @Suppress("DEPRECATION")
        val l = StaticLayout(todo, t.paint, ancho, Layout.Alignment.ALIGN_NORMAL, 1.12f, 0f, false)
        cortes = if (l.height <= alto) listOf(0 to todo.length) else buildList {
            val cabe = alto - p.px(60)
            var r = 0
            while (r < l.lineCount) {
                val desde = r
                while (r < l.lineCount && l.getLineBottom(r) - l.getLineTop(desde) <= cabe) r++
                if (r == desde) r++
                // Un rotulo no se queda solo al pie, con su valor en la otra pagina.
                fun vacia(n: Int) = todo.substring(l.getLineStart(n), l.getLineEnd(n)).isBlank()
                if (r < l.lineCount && !vacia(r) && r - 2 > desde && vacia(r - 2)) r--
                val a = l.getLineStart(desde); val b = l.getLineEnd(r - 1)
                if (todo.substring(a, b).isNotBlank()) add(a to b)
            }
        }
        pagina = pagina.coerceAtMost(cortes.lastIndex)
        pintar()
    }

    private fun pintar() {
        val (a, b) = cortes[pagina]
        val s = todo.subSequence(a, b)
        val texto = s.toString()
        t.text = if (texto.isBlank()) "" else s.subSequence(texto.length - texto.trimStart().length, texto.trimEnd().length)
        pasador.pintar(pagina, cortes.size)
    }
}

/** ‹ diciembre 2026 ›: salta de mes en mes. [meses] viene del mas nuevo al mas viejo, como `2026-12`. */
@SuppressLint("ViewConstructor")
class PorMes(p: Pantalla, private val meses: List<String>, private val alElegir: (String) -> Unit) : LinearLayout(p) {
    private var i = 0
    private val cual = p.texto("", 21, TINTA, true).apply { gravity = Gravity.CENTER }
    private val antes = p.boton("‹  MES", ARENA, 19) { mover(1) }
    private val luego = p.boton("MES  ›", ARENA, 19) { mover(-1) }
    init {
        addView(antes, p.lp(0, MATCH_PARENT, 0.6f)); addView(cual, p.lp(0, MATCH_PARENT, 1f)); addView(luego, p.lp(0, MATCH_PARENT, 0.6f))
        mover(0)
    }
    private fun mover(d: Int) {
        if (i + d !in meses.indices) return
        i += d
        cual.text = periodo(meses[i])
        antes.alpha = if (i < meses.lastIndex) 1f else 0.3f; luego.alpha = if (i > 0) 1f else 0.3f
        alElegir(meses[i])
    }
}
