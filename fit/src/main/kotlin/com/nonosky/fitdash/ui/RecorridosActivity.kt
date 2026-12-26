package com.nonosky.fitdash.ui

import android.content.Intent
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import com.nonosky.fitdash.config.Ajustes
import com.nonosky.fitdash.datos.Viaje
import com.nonosky.fitdash.viaje.Gasolina

/** Los viajes por fecha. Solo se miran: aqui no hay como borrar. */
class RecorridosActivity : Pantalla() {
    override val titulo = "RECORRIDOS"

    override fun construir() = cargar()
    override fun onRestart() { super.onRestart(); cargar() }

    private fun cargar() = consultar({ r ->
        val g = Gasolina.resumen(r, Ajustes.tanque(this)); val precio = Ajustes.precio(this)
        r.viajes().map { it to Gasolina.gasto(r, it, g, precio) }
    }) { viajes ->
        cuerpo.removeAllViews()
        cuerpo.orientation = LinearLayout.VERTICAL
        if (viajes.isEmpty()) {
            cuerpo.addView(texto("Todavía no hay recorridos.\nSe graban solos cuando el carro anda.", 24, APAGADO))
            return@consultar
        }
        val meses = viajes.groupBy { mesDe(it.first.inicioMs) }
        val hojas = Paginado(this, 5)
        cuerpo.addView(PorMes(this, meses.keys.toList()) { m -> hojas.poner(meses.getValue(m).map { (v, g) -> { renglonViaje(v, g) } }) }, lp(MATCH_PARENT, 50, abajo = 8))
        cuerpo.addView(hojas, lp(MATCH_PARENT, 0, 1f))
    }

    private fun renglonViaje(v: Viaje, g: Gasolina.Gasto?) = fila().apply {
        background = caja(TARJETA); gravity = Gravity.CENTER_VERTICAL; setPadding(px(16), 0, px(16), 0)
        val fin = v.finMs
        addView(texto(fecha(v.inicioMs), 21, ARENA), lp(0, WRAP_CONTENT, 1.2f))
        addView(texto(if (fin == null) "${hora(v.inicioMs)} – en curso" else "${hora(v.inicioMs)} – ${hora(fin)}", 24, if (fin == null) ACENTO else TINTA, true), lp(0, WRAP_CONTENT, 1.3f))
        addView(texto(km(v.distM), 24, TINTA, true), lp(0, WRAP_CONTENT, 0.8f))
        addView(texto(if (fin == null) "" else duracion(fin - v.inicioMs), 21, ARENA), lp(0, WRAP_CONTENT, 0.8f))
        addView(columna().apply {
            if (g != null) addView(texto(listOfNotNull(g.texto, g.cent?.let(::quetzales)).joinToString(" · "), 21, ACENTO, true))
            if (notas(v).isNotEmpty()) addView(texto(notas(v), 16, AMBAR))
        }, lp(0, WRAP_CONTENT, 1.3f))
        addView(texto("›", 34, ARENA))
        setOnClickListener { startActivity(Intent(context, MapaActivity::class.java).putExtra(MapaActivity.VIAJE, v.id)) }
    }

    companion object {
        fun notas(v: Viaje) = listOfNotNull(
            "Corte de corriente".takeIf { v.recuperado },
            "Hora del radio dudosa".takeIf { !v.horaOk },
        ).joinToString(" · ")
    }
}
