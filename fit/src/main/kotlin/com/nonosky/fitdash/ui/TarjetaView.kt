package com.nonosky.fitdash.ui

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Lo que enseña una tarjeta en un momento. Todo numero que no sea de ahora viene con [vieja]. */
class Cara(
    val titulo: String,
    /** Si hay numero, la tarjeta lo anima entre el anterior y este; nunca mas alla. */
    val numero: Double? = null,
    val formato: (Double) -> String = { "%.0f".format(java.util.Locale.US, it) },
    val valor: String = "--",
    val unidad: String = "",
    val color: Int = TINTA,
    /** Segundo dato grande, debajo. */
    val segundo: Pair<String, String>? = null,
    val estado: String? = null,
    val pieIzq: String = "",
    val pieDer: String = "",
    /** Rango de la barra; null = sin barra. */
    val barra: ClosedFloatingPointRange<Double>? = null,
    val colorBarra: Int = ARENA,
    val dial: ClosedFloatingPointRange<Double>? = null,
    val mezcla: Boolean = false,
    val vieja: Boolean = false,
    /** Un numero solo, sin nada mas, se dibuja enorme y al centro. */
    val centrado: Boolean = true,
)

/** Una tarjeta del tablero, dibujada segun docs/maqueta. */
@SuppressLint("ViewConstructor")
class TarjetaView(private val p: Pantalla, private val grande: Boolean = false) : View(p) {
    private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { fontFeatureSettings = "tnum" }
    private val g = Paint(Paint.ANTI_ALIAS_FLAG)
    private var cara: Cara? = null
    private var desde = 0.0; private var desdeMs = 0L
    private val r = RectF()

    fun poner(c: Cara) {
        val a = cara?.numero
        if (a != null && c.numero != null && a != c.numero) { desde = mostrado(); desdeMs = SystemClock.uptimeMillis() }
        else if (a == null || c.numero == null) desdeMs = 0
        cara = c
        contentDescription = listOf(c.titulo, c.numero?.let(c.formato) ?: c.valor, c.unidad, c.estado.orEmpty(), c.pieIzq, c.pieDer).joinToString(" ")
        invalidate()
    }

    private fun mostrado(): Double {
        val n = cara?.numero ?: return 0.0
        val f = (SystemClock.uptimeMillis() - desdeMs) / 350.0
        return if (desdeMs == 0L || f >= 1) n else desde + (n - desde) * f
    }

    private fun e(v: Float) = p.px(1000) / 1000f * v

    /** @return el ancho. [max]: si no cabe, se angosta; nunca se corta. */
    private fun escribir(c: Canvas, s: String, x: Float, y: Float, tam: Float, color: Int, peso: Int, lado: Paint.Align = Paint.Align.LEFT, max: Float = 1e6f, espacio: Float = 0f): Float {
        t.typeface = p.fuentes[peso]; t.textSize = tam; t.color = color; t.textAlign = lado; t.letterSpacing = espacio; t.textScaleX = 1f
        val w = t.measureText(s)
        if (w > max) { t.textScaleX = (max / w).coerceAtLeast(0.7f); if (w * t.textScaleX > max) t.textSize = tam * max / (w * t.textScaleX) }
        c.drawText(s, x, y, t)
        return min(w, max)
    }

    override fun onDraw(c: Canvas) {
        val k = cara ?: return
        val w = width.toFloat(); val h = height.toFloat()
        g.style = Paint.Style.FILL
        g.shader = if (grande) null else LinearGradient(0f, 0f, 0f, h, TARJETA, 0xFF0C0D0F.toInt(), Shader.TileMode.CLAMP)
        g.color = if (grande) 0xFF08090A.toInt() else TARJETA
        r.set(1f, 1f, w - 1, h - 1)
        c.drawRoundRect(r, e(12f), e(12f), g)
        g.shader = null; g.style = Paint.Style.STROKE; g.strokeWidth = e(1.2f); g.color = 0xFF282B30.toInt()
        c.drawRoundRect(r, e(12f), e(12f), g)
        if (grande) grande(c, k, w, h) else chica(c, k, w, h)
        if (desdeMs != 0L && SystemClock.uptimeMillis() - desdeMs < 350) postInvalidateOnAnimation()
    }

    private fun tono(k: Cara, color: Int) = if (k.vieja) (color and 0xFFFFFF) or 0x80000000.toInt() else color

    private fun chica(c: Canvas, k: Cara, w: Float, h: Float) {
        val m = e(14f); val ancho = w - 2 * m
        // Las de DATOS son mas bajas que las del tablero.
        val z = min(1f, h / e(150f))
        escribir(c, k.titulo, m, e(25f), e(19f), APAGADO, 1, max = ancho, espacio = 0.06f)
        val valor = k.numero?.let { k.formato(mostrado()) } ?: k.valor
        if (k.dial != null) return dial(c, k, w, h, valor)
        if (k.segundo != null) {
            for ((i, par) in listOf(valor to k.unidad, k.segundo).withIndex()) {
                val y = e(72f) * z + i * e(55f) * z
                val a = escribir(c, par.first, m, y, e(50f) * z, tono(k, k.color), 2, max = ancho - e(45f))
                escribir(c, par.second, m + a + e(8f), y, e(26f), APAGADO, 1)
            }
            return
        }
        val solo = k.centrado && k.barra == null && k.pieIzq.isEmpty() && k.pieDer.isEmpty() && k.numero != null && k.unidad.isEmpty()
        val tam = (if (solo) 88f else if (k.numero == null && k.valor.length > 4) 52f else 60f) * z
        t.typeface = p.fuentes[1]; t.textSize = e(24f); t.textScaleX = 1f; t.letterSpacing = 0f
        val u = if (k.unidad.isEmpty()) 0f else t.measureText(k.unidad) + e(6f)
        val y = if (solo) h / 2 + e(44f) * z else e(80f) * z + e(3f)
        if (solo) escribir(c, valor, w / 2, y, e(tam), tono(k, k.color), 2, Paint.Align.CENTER, ancho)
        else {
            val a = escribir(c, valor, m, y, e(tam), tono(k, k.color), 2, max = ancho - u)
            if (k.unidad.isNotEmpty()) escribir(c, k.unidad, m + a + e(6f), y, e(24f), APAGADO, 1)
        }
        if (k.barra != null) barra(c, m, e(99f) * z, ancho, k)
        val pie = h - e(14f) * z
        val b = if (k.pieDer.isEmpty()) 0f else escribir(c, k.pieDer, w - m, pie, e(22f) * z.coerceAtLeast(0.85f), tono(k, TINTA), 2, Paint.Align.RIGHT, ancho * 0.62f)
        if (k.pieIzq.isNotEmpty()) escribir(c, k.pieIzq, m, pie, e(22f) * z.coerceAtLeast(0.85f), ARENA, 0, max = ancho - b - if (b > 0) e(8f) else 0f)
    }

    private fun barra(c: Canvas, x: Float, y: Float, ancho: Float, k: Cara) {
        val alto = e(12f)
        g.style = Paint.Style.FILL; g.color = 0xFF24272C.toInt()
        r.set(x, y, x + ancho, y + alto); c.drawRoundRect(r, alto / 2, alto / 2, g)
        val b = k.barra ?: return
        if (k.numero == null) return
        val f = ((mostrado() - b.start) / (b.endInclusive - b.start)).coerceIn(0.0, 1.0).toFloat()
        g.color = tono(k, k.colorBarra)
        c.save(); c.clipRect(x, y, x + ancho * f, y + alto); c.drawRoundRect(r, alto / 2, alto / 2, g); c.restore()
    }

    private fun dial(c: Canvas, k: Cara, w: Float, h: Float, valor: String) {
        val d = k.dial!!
        val cx = w / 2; val radio = min(h - e(58f), w * 0.34f); val cy = h - e(24f) + e(4f) - (h - e(58f) - radio) / 2
        g.style = Paint.Style.STROKE; g.strokeWidth = e(9f); g.color = 0xFF5A616B.toInt(); g.strokeCap = Paint.Cap.BUTT
        r.set(cx - radio, cy - radio, cx + radio, cy + radio)
        c.drawArc(r, 180f, 180f, false, g)
        escribir(c, "%.0f".format(d.start), cx - radio + e(18f), cy, e(15f), APAGADO, 1, Paint.Align.CENTER)
        escribir(c, "%.0f".format(d.endInclusive), cx + radio - e(20f), cy, e(15f), APAGADO, 1, Paint.Align.CENTER)
        if (k.numero != null) {
            val f = ((mostrado() - d.start) / (d.endInclusive - d.start)).coerceIn(0.0, 1.0)
            val a = Math.PI * (1 + f)
            g.strokeWidth = e(5f); g.strokeCap = Paint.Cap.ROUND; g.color = tono(k, ACENTO)
            c.drawLine(cx + (radio * 0.58f * cos(a)).toFloat(), cy + (radio * 0.58f * sin(a)).toFloat(), cx + ((radio + e(6f)) * cos(a)).toFloat(), cy + ((radio + e(6f)) * sin(a)).toFloat(), g)
        }
        val y = h - e(10f)
        val corrido = if (k.numero == null) 0f else e(12f)
        escribir(c, valor, cx - corrido, y, e(if (k.numero == null) 34f else 46f), tono(k, k.color), 2, Paint.Align.CENTER, radio * 1.3f)
        if (k.numero != null) { t.textScaleX = 1f; val a = t.measureText(valor); escribir(c, k.unidad, cx - corrido + a / 2 + e(6f), y, e(22f), APAGADO, 1) }
        if (k.pieIzq.isNotEmpty()) escribir(c, k.pieIzq, w - e(14f), e(25f), e(16f), AMBAR, 0, Paint.Align.RIGHT, w * 0.3f)
    }

    private fun grande(c: Canvas, k: Cara, w: Float, h: Float) {
        val m = e(26f); val ancho = w - 2 * m
        escribir(c, k.titulo, m, e(34f), e(19f), APAGADO, 1, max = ancho, espacio = 0.06f)
        val valor = k.numero?.let { k.formato(mostrado()) } ?: k.valor
        val corto = k.numero != null || valor.length < 5
        val y = e(150f)
        val a = escribir(c, valor, w / 2, y, e(if (corto) 128f else 70f), tono(k, k.color), 2, Paint.Align.CENTER, ancho * 0.75f)
        if (k.unidad.isNotEmpty()) escribir(c, k.unidad, w / 2 + a / 2 + e(12f), y, e(34f), APAGADO, 1)
        (k.estado ?: k.segundo?.let { "${it.first} ${it.second}" })?.let { escribir(c, it, w / 2, e(196f), e(38f), tono(k, TINTA), 2, Paint.Align.CENTER, ancho, 0.08f) }
        val by = e(214f)
        if (k.mezcla) escalaMezcla(c, k, m, by, ancho) else if (k.barra != null || k.dial != null) barra(c, m, by + e(5f), ancho, if (k.barra != null) k else Cara(k.titulo, k.numero, barra = k.dial))
        val pie = h - e(18f)
        escribir(c, k.pieIzq, m, pie, e(19f), APAGADO, 1, max = ancho * 0.48f)
        escribir(c, k.pieDer, w - m, pie, e(19f), APAGADO, 1, Paint.Align.RIGHT, ancho * 0.48f)
    }

    /** De 10 a 20 partes de aire. Las franjas son orientativas. */
    private fun escalaMezcla(c: Canvas, k: Cara, x: Float, y: Float, ancho: Float) {
        val alto = e(22f)
        fun en(v: Double) = x + ancho * ((v - 10) / 10).coerceIn(0.0, 1.0).toFloat()
        g.style = Paint.Style.FILL
        r.set(x, y, x + ancho, y + alto)
        for ((a, b, color) in listOf(Triple(10.0, RICA, FRIO), Triple(RICA, POBRE, 0xFF5A616B.toInt()), Triple(POBRE, 20.0, AMBAR))) {
            g.color = color
            c.save(); c.clipRect(en(a), y, en(b), y + alto); c.drawRoundRect(r, alto / 2, alto / 2, g); c.restore()
        }
        for (v in 10..20 step 2) escribir(c, "$v", en(v.toDouble()), y + e(52f), e(20f), ARENA, 1, if (v == 10) Paint.Align.LEFT else if (v == 20) Paint.Align.RIGHT else Paint.Align.CENTER)
        if (k.numero == null) return
        val px = en(mostrado()).coerceIn(x + e(6f), x + ancho - e(6f))
        g.color = 0xFF08090A.toInt(); r.set(px - e(10f), y - e(13f), px + e(10f), y + e(35f)); c.drawRoundRect(r, e(10f), e(10f), g)
        g.color = tono(k, TINTA); r.set(px - e(6f), y - e(9f), px + e(6f), y + e(31f)); c.drawRoundRect(r, e(6f), e(6f), g)
    }

    companion object { const val RICA = 13.6; const val POBRE = 15.8 }
}

/** El espacio libre del tablero. */
@SuppressLint("ViewConstructor")
class MasView(private val p: Pantalla) : View(p) {
    private val g = Paint(Paint.ANTI_ALIAS_FLAG)
    init { contentDescription = "Más: agregar tarjeta" }
    override fun onDraw(c: Canvas) {
        val m = p.px(2).toFloat()
        g.style = Paint.Style.STROKE; g.strokeWidth = m; g.color = 0xFF5A616B.toInt()
        g.pathEffect = DashPathEffect(floatArrayOf(m * 4, m * 3), 0f)
        c.drawRoundRect(RectF(m, m, width - m, height - m), m * 6, m * 6, g)
        g.pathEffect = null; g.style = Paint.Style.FILL; g.color = TINTA
        g.typeface = p.fuentes[2]; g.textSize = p.px(36).toFloat(); g.textAlign = Paint.Align.CENTER
        c.drawText("+ MÁS", width / 2f, height / 2f + p.px(13), g)
    }
}
