package com.nonosky.fitdash.ui

import android.graphics.Typeface
import android.os.SystemClock
import android.text.Editable
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import com.nonosky.fitdash.Vivo
import com.nonosky.fitdash.datos.BaseDatos
import com.nonosky.fitdash.datos.Escaneo
import com.nonosky.fitdash.diag.BuscarDtc
import com.nonosky.fitdash.diag.GrupoDtc
import com.nonosky.fitdash.diag.TablaDtc
import com.nonosky.fitdash.obd.Consulta
import com.nonosky.fitdash.obd.Resultado
import com.nonosky.fitdash.obd.Tono
import java.io.File

/** Lee los codigos de falla, los explica sin internet y, si el dueño lo pide, los borra. */
class CodigosActivity : Pantalla() {
    override val titulo = "CÓDIGOS DE FALLA"
    private val tabla by lazy { TablaDtc.leer(this) }
    private lateinit var lista: Paginado
    private lateinit var detalle: TextoPaginado
    private lateinit var leer: TextView
    private lateinit var busca: EditText
    private lateinit var borra: TextView
    private var pedido: Vivo.Pedido? = null

    override fun construir() {
        val izq = columna()
        leer = boton("LEER CÓDIGOS", FONDO, 22, ACENTO) { pedir(Consulta.CODIGOS) }
        borra = boton("BORRAR", ROJO, 22) { confirmar() }
        izq.addView(fila().apply { addView(leer, lp(0, MATCH_PARENT, 2f, der = 8)); addView(borra, lp(0, MATCH_PARENT, 1f)) }, lp(MATCH_PARENT, 56, abajo = 8))
        izq.addView(fila().apply {
            addView(boton("EMISIONES", ARENA, 18) { pedir(Consulta.EMISIONES) }, lp(0, MATCH_PARENT, 1f, der = 8))
            addView(boton("COMPUTADORA", ARENA, 18) { pedir(Consulta.COMPUTADORA) }, lp(0, MATCH_PARENT, 1.15f, der = 8))
            addView(boton("HISTORIAL", ARENA, 18) { historial() }, lp(0, MATCH_PARENT, 1f))
        }, lp(MATCH_PARENT, 48, abajo = 8))
        busca = EditText(this).apply {
            hint = "Buscar: P0420, catalizador…"
            setTextSize(TypedValue.COMPLEX_UNIT_PX, px(22).toFloat()); typeface = fuentes[0]
            setTextColor(TINTA); setHintTextColor(APAGADO); background = caja(TARJETA)
            setPadding(px(14), 0, px(14), 0); gravity = Gravity.CENTER_VERTICAL
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(s: Editable) = if (s.isBlank()) pintarLectura() else buscar(s.toString())
            })
        }
        izq.addView(busca, lp(MATCH_PARENT, 48, abajo = 8))
        lista = Paginado(this, 3)
        izq.addView(lista, lp(MATCH_PARENT, 0, 1f))
        izq.addView(texto("No lee ABS, airbag ni funciones propias de Honda.", 16, APAGADO), lp(MATCH_PARENT, WRAP_CONTENT, arr = 8))
        cuerpo.addView(izq, lp(0, MATCH_PARENT, 0.85f, der = 12))
        detalle = TextoPaginado(this)
        cuerpo.addView(detalle, lp(0, MATCH_PARENT, 1f))
        pintarLectura()
    }

    private fun confirmar() = cuadro(
        "¿Borrar los códigos?",
        "La luz del motor se apaga, pero si la falla no se reparó, vuelve.\n\nLas pruebas de emisiones empiezan de cero.\n\nMotor apagado y llave en contacto. Antes de borrar, lo leído queda guardado en el registro.",
        "CANCELAR" to {}, "BORRAR" to { pedir(Consulta.BORRAR) },
    )

    private fun pedir(que: Consulta) {
        if (pedido != null) return
        if (Vivo.enlace != Vivo.Enlace.EN_LINEA) {
            detalle.poner(when (Vivo.enlace) {
                Vivo.Enlace.OCUPADO -> aviso("El adaptador lo usa otra app.", "Cerrá Torque u otra app de OBD. Fit se conecta sola.")
                Vivo.Enlace.SIN_DATOS -> aviso("El carro responde, pero no da datos.", "Poné la llave en contacto (luces del tablero encendidas) o encendé el motor.")
                else -> aviso("No hay conexión con el carro.", "Poné la llave en contacto y esperá a que arriba diga “OBD conectado”.")
            })
            return
        }
        busca.setText("")
        Vivo.avance = ""
        pedido = Vivo.Pedido(que, SystemClock.elapsedRealtime()).also { Vivo.pedido = it }
        refrescar()
    }

    override fun refrescar() {
        val p = pedido ?: return
        val listo = Vivo.pedido !== p
        leer.isEnabled = listo; borra.isEnabled = listo
        borra.alpha = if (listo) 1f else 0.4f
        leer.text = if (listo) "LEER CÓDIGOS" else Vivo.avance.ifEmpty { "Esperando al carro…" }
        if (listo) { pedido = null; pintarLectura() }
    }

    private fun pintarLectura() {
        val r = Vivo.resultados.values.maxByOrNull { it.first }?.second
        if (r == null) {
            lista.poner(emptyList())
            detalle.poner(aviso("Todavía no se han leído.", "Tocá “LEER CÓDIGOS” con la llave en contacto o el motor encendido.\n\nTambién podés buscar un código sin estar conectado.", TINTA))
            return
        }
        val codigos = (r.dtc?.almacenados.orEmpty().map { it to "guardado" } + r.dtc?.pendientes.orEmpty().map { it to "pendiente" })
            .groupBy({ it.first }, { it.second }).map { (c, donde) -> c to donde.joinToString(" y ") }
        val primero: () -> View = { item("Resumen", r.resumen, tono(r.tono)) { resumen(r) } }
        if (r.dtc == null && r.que != Consulta.BORRAR) { lista.poner(listOf({ item(r.que.texto, r.resumen, tono(r.tono)) { resumen(r) } })); resumen(r); return }
        lista.poner(listOf(primero) + codigos.map { (c, donde) ->
            { item("$c   ·   $donde", tabla[c]?.titulo ?: "Sin explicación disponible", color(tabla[c])) { explicar(c) } }
        })
        // Tras un borrado lo primero es saber en que quedo.
        if (codigos.isEmpty() || r.que == Consulta.BORRAR) resumen(r) else explicar(codigos[0].first)
    }

    /** Todo lo leido y lo borrado, con su fecha. Sale del registro, que no se puede borrar. */
    private fun historial() = consultar({ it.escaneos() }) { todos ->
        if (todos.isEmpty()) { lista.poner(emptyList()); detalle.poner(aviso("Todavía no hay lecturas guardadas.", "Cada lectura y cada borrado quedan aquí.", TINTA)); return@consultar }
        val reporte: () -> View = { item("GUARDAR REPORTE", "Un archivo de texto en la carpeta Fit del radio", ACENTO) { reporte(todos) } }
        lista.poner(listOf(reporte) + todos.map { e -> {
            item("${fecha(e.tMs)}, ${hora(e.tMs)}", "${e.tipo}: ${e.resumen}", TINTA) { detalle.poner(escrito(e)) }
        } })
        detalle.poner(escrito(todos[0]))
    }

    private fun escrito(e: Escaneo) = SpannableStringBuilder().apply {
        parte("${e.tipo}\n", TINTA, 1.3f, true)
        parte("${fecha(e.tMs)}, ${hora(e.tMs)}${if (e.horaOk) "" else " (hora del radio dudosa)"}\n\n${e.resumen}\n\n", ARENA)
        parte(e.detalle, TINTA)
    }

    private fun reporte(todos: List<Escaneo>) = consultar({
        val f = File(BaseDatos.carpeta().apply { mkdirs() }, "reporte-escaner.txt")
        f.writeText(todos.joinToString("\n\n----------------------------------------\n\n", "Honda Fit, lecturas del escáner. No lee ABS, airbag ni funciones propias de Honda.\n\n") {
            "${fecha(it.tMs)}, ${hora(it.tMs)}\n${it.tipo}: ${it.resumen}\n${it.detalle}"
        })
        f.path
    }, alFallar = { detalle.poner(aviso("No se pudo guardar.", it.message.orEmpty())) }) { detalle.poner(aviso("Reporte guardado", it, TINTA)) }

    private fun resumen(r: Resultado) = detalle.poner(SpannableStringBuilder().apply {
        parte(r.resumen + "\n", tono(r.tono), 1.3f, true)
        r.lineas.forEach { parte("\n${it.nombre}\n", ARENA, 0.8f, true); parte(it.valor + "\n", tono(it.tono)) }
    })

    private fun tono(t: Tono) = when (t) { Tono.MAL -> ROJO; Tono.AVISO -> AMBAR; else -> TINTA }

    private fun buscar(q: String) {
        val salen = BuscarDtc.filtrar(tabla.values.toList(), q)
        val c = q.trim().uppercase()
        lista.poner(
            if (salen.isEmpty()) listOf { item(c, "Sin explicación disponible", ARENA) { explicar(c) } }
            else salen.map { e -> { item(e.codigo, e.titulo, color(e)) { explicar(e.codigo) } } },
        )
    }

    private fun item(a: String, b: String, color: Int, alTocar: () -> Unit): View = tarjeta().apply {
        setPadding(px(14), 0, px(14), 0); gravity = Gravity.CENTER_VERTICAL
        addView(texto(a, 22, color, true))
        addView(texto(b, 17, TINTA).apply { maxLines = 2 }, lp(MATCH_PARENT, WRAP_CONTENT, arr = 2))
        setOnClickListener { alTocar() }
    }

    private fun color(e: TablaDtc.Entrada?) = when (e?.gravedad) {
        TablaDtc.Gravedad.GRAVE -> ROJO
        TablaDtc.Gravedad.ATENCION -> AMBAR
        TablaDtc.Gravedad.LEVE -> FRIO
        null -> ARENA
    }

    private fun explicar(codigo: String) {
        val e = tabla[codigo]
        detalle.poner(SpannableStringBuilder().apply {
            parte(codigo, color(e), 1.8f, true)
            if (e == null) {
                parte("\nSin explicación disponible\n\n", TINTA, 1.15f, true)
                parte(GrupoDtc.de(codigo) ?: "No tiene forma de código OBD2.", ARENA)
                return@apply
            }
            parte("\n${e.titulo}\n", TINTA, 1.15f, true)
            parte(when (e.gravedad) {
                TablaDtc.Gravedad.GRAVE -> "Grave: revisalo ya"
                TablaDtc.Gravedad.ATENCION -> "Atención: revisalo pronto"
                TablaDtc.Gravedad.LEVE -> "Leve: no es urgente"
            }, color(e), 0.95f, true)
            val partes = listOf("QUÉ SIGNIFICA" to e.explicacion, "CAUSAS COMUNES" to e.causas.split("; ").joinToString("\n") { "• $it" }, "QUÉ REVISAR" to e.revisar)
            for ((r, t) in partes) { parte("\n\n$r\n", ARENA, 0.75f, true); parte(t, TINTA) }
        })
    }

    private fun aviso(t: String, d: String, c: Int = AMBAR) = SpannableStringBuilder().apply { parte("$t\n\n", c, 1.2f, true); parte(d, TINTA) }

    private fun SpannableStringBuilder.parte(t: String, color: Int, tam: Float = 1f, negrita: Boolean = false) {
        val a = length
        append(t)
        fun si(q: Any) = setSpan(q, a, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        si(ForegroundColorSpan(color))
        if (tam != 1f) si(RelativeSizeSpan(tam))
        if (negrita) si(StyleSpan(Typeface.BOLD))
    }
}
