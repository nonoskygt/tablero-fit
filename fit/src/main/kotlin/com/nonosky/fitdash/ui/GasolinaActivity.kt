package com.nonosky.fitdash.ui

import android.view.View
import android.content.Intent
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.nonosky.fitdash.GrabacionService
import com.nonosky.fitdash.Vivo
import com.nonosky.fitdash.config.Ajustes
import com.nonosky.fitdash.datos.Carga
import com.nonosky.fitdash.datos.Entradas
import com.nonosky.fitdash.datos.Estimada
import com.nonosky.fitdash.datos.Registro
import com.nonosky.fitdash.datos.Ubicacion
import com.nonosky.fitdash.obd.Pids
import com.nonosky.fitdash.viaje.Gasolina
import java.util.Locale
import java.util.UUID

/** Registrar gasolina y ver lo cargado. Lo guardado ya no se cambia ni se borra. */
class GasolinaActivity : Pantalla() {
    override val titulo = "GASOLINA"
    private var galones = ""
    private var precio = ""
    /** El precio viene de la ultima carga: la primera tecla lo reemplaza. */
    private var precioRecordado = false
    private var enPrecio = false
    private var guardando = false
    /** La automática que se tocó para ponerle los datos exactos. */
    private var elegida: String? = null

    private lateinit var vGalones: TextView
    private lateinit var vPrecio: TextView
    private lateinit var cGalones: LinearLayout
    private lateinit var cPrecio: LinearLayout
    private lateinit var vTotal: TextView
    private lateinit var historial: LinearLayout

    override fun construir() {
        val izq = columna()
        vGalones = texto("", 40, TINTA, true); vPrecio = texto("", 40, TINTA, true); vTotal = texto("--", 40, ACENTO, true)
        cGalones = tarjeta("Galones").apply { addView(vGalones); setOnClickListener { enPrecio = false; pintar() } }
        cPrecio = tarjeta("Precio por galón (Q)").apply { addView(vPrecio); setOnClickListener { enPrecio = true; pintar() } }
        for (c in listOf(cGalones, cPrecio, tarjeta("Total").apply { addView(vTotal) })) izq.addView(c, lp(MATCH_PARENT, 0, 1f, abajo = 10))
        izq.addView(boton("GUARDAR", FONDO, 26, ACENTO) { guardar() }, lp(MATCH_PARENT, 78))
        cuerpo.addView(izq, lp(0, MATCH_PARENT, 1f, der = 12))

        val teclado = columna()
        for (f in listOf("789", "456", "123", ".0⌫")) teclado.addView(fila().apply {
            f.forEachIndexed { i, c -> addView(boton("$c", TINTA, 34) { tecla(c) }, lp(0, MATCH_PARENT, 1f, izq = if (i == 0) 0 else 8)) }
        }, lp(MATCH_PARENT, 0, 1f, abajo = if (f == ".0⌫") 0 else 8))
        cuerpo.addView(teclado, lp(0, MATCH_PARENT, 1f, der = 12))

        val der = columna()
        der.addView(fila().apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(rotulo("Historial"), lp(0, WRAP_CONTENT, 1f))
            addView(boton("RESUMEN", ARENA, 18) { resumen() }, lp(130, MATCH_PARENT))
        }, lp(MATCH_PARENT, 46, abajo = 8))
        historial = columna()
        der.addView(historial, lp(MATCH_PARENT, 0, 1f))
        cuerpo.addView(der, lp(0, MATCH_PARENT, 1.1f))
        pintar()
        cargar()
    }

    private fun cargar(): Unit = consultar({ Triple(it.cargas(), Ajustes.precio(this) ?: it.ultimoPrecioCent(), it.pendientes()) }) { (cargas, ultimo, pendientes) ->
        if (precio.isEmpty() && ultimo != null) {
            precio = "%d.%02d".format(ultimo / 100, ultimo % 100)
            precioRecordado = true
            pintar()
        }
        historial.removeAllViews()
        // Las automáticas y las tecleadas, juntas por fecha.
        val todas = (cargas.map { c -> c.tMs to { renglonCarga(c) } } + pendientes.map { e -> e.tMs to { renglonEstimada(e) } }).sortedByDescending { it.first }
        if (todas.isEmpty()) { historial.addView(texto("Todavía no hay cargas.", 20, APAGADO)); return@consultar }
        val meses = todas.groupBy { mesDe(it.first) }
        val hojas = Paginado(this, 3)
        historial.addView(PorMes(this, meses.keys.toList()) { m -> hojas.poner(meses.getValue(m).map { it.second }) }, lp(MATCH_PARENT, 46, abajo = 8))
        historial.addView(hojas, lp(MATCH_PARENT, 0, 1f))
    }

    private fun resumen() = consultar({ r ->
        val g = Gasolina.resumen(r, Ajustes.tanque(this)); val ahora = Vivo.reloj.ahora()
        Triple(g, r.cargas() to r.pendientes(), r.consumoDetenido(ahora - 30L * 86_400_000, ahora) * g.ajuste)
    }) { (g, dos, detenido) ->
        val (cargas, autos) = dos
        val pct = Vivo.dato(Pids.NIVEL)?.valor
        val mes = mesDe(Vivo.reloj.ahora())
        cuadro("Resumen de gasolina", columna().apply {
            addView(renglon("Quedan en el tanque", pct?.let { "≈ %.1f gal (%.0f %%)".format(Locale.US, g.galones(it), it) } ?: "--"))
            addView(renglon("Alcanza para", pct?.let(g::kilometros)?.let { "≈ %.0f km".format(Locale.US, it) } ?: "--"))
            addView(renglon("Rinde", g.kmPorGalon?.let { "≈ %.0f km por galón, ${g.base}".format(Locale.US, it) } ?: "-- (${g.base})"))
            addView(renglon("Cuesta cada km", g.centPorKm?.let { "≈ ${quetzales(Math.round(it))}" } ?: "--"))
            addView(renglon("Este mes", Gasolina.suma(cargas.filter { mesDe(it.tMs) == mes }, autos.filter { mesDe(it.tMs) == mes })))
            val precio = Ajustes.precio(this@GasolinaActivity) ?: g.ultimoPrecioCent
            addView(renglon("Detenido, últimos 30 días", "≈ %.2f gal".format(Locale.US, detenido) + precio?.let { " · ${quetzales(Math.round(detenido * it))}" }.orEmpty()))
            addView(renglon("Total registrado", Gasolina.suma(cargas, autos)))
            addView(renglon("Galones calculados con", if (g.calibracion.cargas == 0) "la capacidad del tanque" else if (g.calibracion.cargas == 1) "1 carga tuya" else "${g.calibracion.cargas} cargas tuyas"))
        }, "CERRAR" to {})
    }

    /** Carga automática: lo que el nivel del tanque dice que entro, al último precio. */
    private fun renglonEstimada(e: Estimada): View = tarjeta().apply {
        gravity = Gravity.CENTER_VERTICAL; setPadding(px(14), 0, px(14), 0)
        val gal = (if (e.alMenos) "al menos " else "") + "≈ %.1f gal".format(Locale.US, e.galonesMil / 1000.0)
        addView(fila().apply {
            addView(texto(e.totalCent?.let { "≈ ${quetzales(it)}" } ?: "Sin precio", 23, TINTA, true), lp(0, WRAP_CONTENT, 1f))
            addView(texto(gal, 20, ARENA))
        })
        addView(texto("${fecha(e.tMs)}, ${hora(e.tMs)}\nAutomática: de ${e.antesPct.toInt()} a ${e.despuesPct.toInt()} % del tanque", 16, APAGADO), lp(MATCH_PARENT, WRAP_CONTENT, arr = 5))
        setOnClickListener {
            cuadro("Carga automática", "Ya está contada. Si tenés el recibo, podés poner los galones y el precio exactos.",
                "CERRAR" to {}, "NO FUE CARGA" to { consultar({ it.enlazar(e.uuid, null) }) { cargar() } }, "PONER EXACTOS" to { elegida = e.uuid; enPrecio = false; pintar() })
        }
    }

    private fun renglonCarga(c: Carga) = tarjeta().apply {
        gravity = Gravity.CENTER_VERTICAL; setPadding(px(14), 0, px(14), 0)
        addView(fila().apply {
            addView(texto(quetzales(c.totalCent), 23, TINTA, true), lp(0, WRAP_CONTENT, 1f))
            addView(texto("${galones(c.galonesMil)} gal", 20, ARENA))
        })
        addView(texto("${fecha(c.tMs)}, ${hora(c.tMs)}\n${quetzales(c.precioCent)} por galón" + if (c.horaOk) "" else " · hora dudosa", 16, APAGADO), lp(MATCH_PARENT, WRAP_CONTENT, arr = 5))
        val u = c.ubicacion
        addView(texto(if (u == null) "Sin ubicación" else "Ver en el mapa  ›", 17, if (u == null) APAGADO else ACENTO), lp(MATCH_PARENT, WRAP_CONTENT, arr = 5))
        if (u != null) setOnClickListener {
            startActivity(Intent(context, MapaActivity::class.java).putExtra(MapaActivity.LAT, u.lat).putExtra(MapaActivity.LON, u.lon)
                .putExtra(MapaActivity.TITULO, "GASOLINA")
                .putExtra(MapaActivity.DETALLE, "${fecha(c.tMs)}, ${hora(c.tMs)}\n\n${galones(c.galonesMil)} galones\n${quetzales(c.precioCent)} por galón\nTotal ${quetzales(c.totalCent)}\n\nUbicación: ${detalleUbicacion(u)}"))
        }
    }

    private fun detalleUbicacion(u: Ubicacion) = listOfNotNull(
        u.precM?.let { "±${it.toInt()} m" }, u.edadMs?.let { "tomada ${hace(it).removePrefix("hace ")} antes de guardar" },
    ).joinToString(", ")

    private fun tecla(c: Char) {
        if (enPrecio) {
            if (precioRecordado) { precio = ""; precioRecordado = false }
            precio = Entradas.teclear(precio, c, 2)
        } else galones = Entradas.teclear(galones, c, 3)
        pintar()
    }

    private fun pintar() {
        vGalones.text = galones.ifEmpty { "0" }; vGalones.setTextColor(if (galones.isEmpty()) APAGADO else TINTA)
        vPrecio.text = precio.ifEmpty { "0.00" }; vPrecio.setTextColor(if (precio.isEmpty()) APAGADO else TINTA)
        cGalones.background = caja(if (enPrecio) TARJETA else MARCADA)
        cPrecio.background = caja(if (enPrecio) MARCADA else TARJETA)
        val g = Entradas.galones(galones); val p = Entradas.precio(precio)
        vTotal.text = if (g != null && p != null) quetzales(Registro.totalCent(g, p)) else "--"
    }

    private fun guardar() {
        if (guardando) return
        val g = Entradas.galones(galones); val p = Entradas.precio(precio)
        // Solo el precio: queda para contar las cargas automáticas y el gasto de los recorridos.
        if (galones.isEmpty() && p != null) {
            Ajustes.precio(this, p)
            Toast.makeText(this, "Precio guardado: ${quetzales(p)} por galón", Toast.LENGTH_LONG).show()
            return
        }
        if (g == null || p == null) {
            enPrecio = g != null; pintar()
            Toast.makeText(this, if (g == null) "Galones: más de 0 y hasta ${Entradas.GALONES_MAX}" else "Precio: entre Q1 y Q${Entradas.PRECIO_MAX}", Toast.LENGTH_LONG).show()
            return
        }
        // Se confirma porque despues ya no se puede corregir.
        cuadro(
            "¿Guardar esta carga?",
            "${galones(g)} galones × ${quetzales(p)} = ${quetzales(Registro.totalCent(g, p))}\n\nDespués no se puede cambiar ni borrar.",
            "CORREGIR" to {}, "GUARDAR" to { escribir(g, p) },
        )
    }

    private fun escribir(g: Long, p: Long) {
        if (guardando) return
        guardando = true
        val uuid = UUID.randomUUID().toString()
        val ahora = Vivo.reloj.ahora(); val cual = elegida
        consultar({ r ->
            r.cargar(uuid, ahora, Vivo.reloj.confiable(r.ultimaHora()), g, p, Vivo.ubicacion(r, ahora))
            // Si el nivel ya habia avisado de esta carga, quedan unidas: con eso se calibran los galones.
            runCatching { (cual ?: r.porConfirmar(ahora)?.uuid)?.let { r.enlazar(it, uuid) } }
        }, alFallar = {
            guardando = false
            Toast.makeText(this, "NO se guardó: ${it.message}", Toast.LENGTH_LONG).show()
        }) {
            guardando = false
            Ajustes.precio(this, p)
            galones = ""; precio = ""; enPrecio = false; elegida = null
            GrabacionService.copiaPedida = true
            Toast.makeText(this, "Guardado", Toast.LENGTH_SHORT).show()
            pintar(); cargar()
        }
    }

    private companion object { const val MARCADA = 0xFF3A2A1E.toInt() }
}
