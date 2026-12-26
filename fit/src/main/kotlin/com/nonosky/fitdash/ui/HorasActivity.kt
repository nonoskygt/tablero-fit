package com.nonosky.fitdash.ui

import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import com.nonosky.fitdash.datos.Suma

/** Horas de motor y kilometros: total, por dia y por mes. */
class HorasActivity : Pantalla() {
    override val titulo = "HORAS Y KILÓMETROS"
    private lateinit var total: LinearLayout
    private lateinit var lista: LinearLayout
    private lateinit var pestDia: TextView
    private lateinit var pestMes: TextView
    private var porMes = false

    override fun construir() {
        val izq = tarjeta("Total")
        total = columna(); izq.addView(total)
        cuerpo.addView(izq, lp(0, MATCH_PARENT, 0.62f, der = 12))
        val der = columna()
        val pest = fila()
        pestDia = boton("POR DÍA") { porMes = false; cargar() }
        pestMes = boton("POR MES") { porMes = true; cargar() }
        pest.addView(pestDia, lp(0, 54, 1f, der = 8)); pest.addView(pestMes, lp(0, 54, 1f))
        der.addView(pest, lp(MATCH_PARENT, WRAP_CONTENT, abajo = 10))
        der.addView(celdas("", "Viajes", "Distancia", "Medido", "Estimado", true))
        lista = columna()
        der.addView(lista, lp(MATCH_PARENT, 0, 1f))
        cuerpo.addView(der, lp(0, MATCH_PARENT, 1.5f))
        cargar()
    }

    private fun cargar() {
        pestDia.background = caja(if (porMes) TARJETA else ACENTO); pestDia.setTextColor(if (porMes) ARENA else FONDO)
        pestMes.background = caja(if (porMes) ACENTO else TARJETA); pestMes.setTextColor(if (porMes) FONDO else ARENA)
        val mes = porMes
        consultar({ r -> r.total() to if (mes) r.porMes() else r.porDia() }) { (t, filas) ->
            if (mes != porMes) return@consultar
            total.removeAllViews()
            total.addView(texto(km(t.distM), 40, TINTA, true), lp(MATCH_PARENT, WRAP_CONTENT, abajo = 10))
            total.addView(renglon("Motor, medido", duracion(t.medidoMs)))
            total.addView(renglon("Motor, estimado", "≈ ${duracion(t.estimadoMs)}", AMBAR))
            total.addView(renglon("Viajes", "${t.viajes}"))
            total.addView(texto("Medido: el OBD dijo que el motor giraba.\n\nEstimado: no había OBD y el carro se movía. Va aparte, no se suma al medido.", 16, APAGADO)
                .apply { setLineSpacing(0f, 1.15f) }, lp(MATCH_PARENT, WRAP_CONTENT, arr = 14))
            lista.removeAllViews()
            if (filas.isEmpty()) { lista.addView(texto("Todavía no hay datos.", 21, APAGADO)); return@consultar }
            val hojas = Paginado(this, if (mes) 6 else 5)
            fun poner(l: List<Suma>) = hojas.poner(l.map { s -> {
                celdas(periodo(s.clave), "${s.viajes}", km(s.distM), duracion(s.medidoMs), if (s.estimadoMs == 0L) "--" else "≈ ${duracion(s.estimadoMs)}", false)
            } })
            if (mes) poner(filas) else {
                val meses = filas.groupBy { it.clave.take(7) }
                lista.addView(PorMes(this, meses.keys.toList()) { poner(meses.getValue(it)) }, lp(MATCH_PARENT, 46, abajo = 8))
            }
            lista.addView(hojas, lp(MATCH_PARENT, 0, 1f))
        }
    }

    private fun celdas(a: String, b: String, c: String, d: String, e: String, cabeza: Boolean): View = fila().apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(px(14), if (cabeza) px(4) else 0, px(14), if (cabeza) px(6) else 0)
        if (!cabeza) background = caja(TARJETA)
        listOf(a to 1.5f, b to 0.7f, c to 1f, d to 1f, e to 1.1f).forEachIndexed { i, (t, p) ->
            addView(if (cabeza) rotulo(t) else texto(t, 18, if (i == 4) AMBAR else TINTA, i == 0), lp(0, WRAP_CONTENT, p))
        }
    }
}
