package com.nonosky.fitdash.ui

import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import com.nonosky.fitdash.Vivo
import com.nonosky.fitdash.obd.Pids
import com.nonosky.fitdash.obd.Sensor

/** Todo lo que ESTE carro dice tener, por paginas. */
class DatosActivity : Pantalla() {
    override val titulo = "DATOS"
    override val cadaMs = 500L
    private val catalogo by lazy { Catalogo(this) }
    private var armadoCon: Set<Int>? = null
    private lateinit var hojas: Paginado
    /** Null = el voltaje que mide el adaptador, que no es un dato del carro. */
    private val vistas = mutableListOf<Pair<Sensor?, TarjetaView>>()

    override fun construir() {
        hojas = Paginado(this, 3, 4) { refrescar() }
        cuerpo.addView(hojas, lp(MATCH_PARENT, MATCH_PARENT))
    }

    private fun tarjetaDe(s: Sensor?) = TarjetaView(this).also { v ->
        vistas += s to v
        v.setOnClickListener {
            cuadro(s?.nombre ?: "Voltaje en el enchufe", s?.explica ?: "El que mide el adaptador: cerca de 12.5 apagado, 14 o más con el motor encendido.", "CERRAR" to {})
        }
    }

    override fun refrescar() {
        if (Vivo.soportados != armadoCon) {
            val primera = armadoCon == null
            armadoCon = Vivo.soportados
            // Antes de hablar con el carro no se sabe que tiene: se enseña lo basico.
            val hay = Vivo.soportados + listOf(Pids.RPM.pid, Pids.VELOCIDAD.pid)
            val cosas: List<Sensor?> = Pids.SENSORES.filter { it.pid in hay } + null
            hojas.poner(cosas.map { s -> { tarjetaDe(s) } }, primera)
        }
        vistas.removeAll { !it.second.isAttachedToWindow }
        Vivo.visibles = vistas.mapNotNull { it.first?.pid }.toSet()
        vistas.forEach { (s, v) -> v.poner(s?.let(catalogo::suelto) ?: catalogo.cara("voltaje")) }
    }

    override fun onPause() { super.onPause(); Vivo.visibles = emptySet() }
}
