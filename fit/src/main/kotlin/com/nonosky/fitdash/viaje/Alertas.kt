package com.nonosky.fitdash.viaje

import com.nonosky.fitdash.obd.LecturaDtc

/** Un mensaje sobre la pantalla. [grave] = rojo, y no se quita solo. */
class Aviso(val texto: String, val grave: Boolean, val relojMs: Long, val abreCodigos: Boolean = false)

/** Motor caliente. Pide dos lecturas seguidas: una suelta puede ser basura del adaptador. */
class AlertaCalor {
    private var seguidas = 0
    private var ultima: Long? = null

    /** @return el mensaje, y otra vez cada minuto mientras siga caliente. */
    fun lectura(grados: Double, crono: Long): String? {
        seguidas = if (grados >= LIMITE) seguidas + 1 else 0
        if (seguidas < 2 || ultima.let { it != null && crono - it < REPITE_MS }) return null
        ultima = crono
        return "MOTOR CALIENTE: ${grados.toInt()} °C\nPará en un lugar seguro y apagá el motor.\nNo abrás el radiador mientras esté caliente."
    }

    companion object {
        /** Lo normal es 80 a 100. No es un dato de Honda: ver docs/ALERTAS.md. */
        const val LIMITE = 110.0
        const val REPITE_MS = 60_000L
    }
}

/**
 * Se da cuenta de un codigo nuevo con la cuenta que da el carro, que es una sola
 * pregunta; la lista completa, que tarda, se lee solo cuando esa cuenta sube.
 */
class AlertaCodigos(cuenta: Int?, conocidos: Set<String>?) {
    var cuenta = cuenta; private set
    /** Los guardados que ya se vieron. Null = nunca se han leido, y entonces ninguno es "nuevo". */
    var conocidos = conocidos; private set
    private var subio = false

    /** @return true = hay que leer la lista. */
    fun cuenta(n: Int): Boolean {
        if (cuenta.let { it != null && n > it }) subio = true
        cuenta = n
        if (n == 0) { conocidos = emptySet(); subio = false }
        return subio || conocidos == null
    }

    /** @return los nuevos; vacia = hay uno, pero no se pudo leer cual; null = nada nuevo. */
    fun lectura(l: LecturaDtc): List<String>? {
        val habia = subio
        subio = false
        l.cuenta?.let { cuenta = it }
        val ahora = l.almacenados ?: return if (habia) emptyList() else null
        val nuevos = conocidos?.let { ahora - it }.orEmpty()
        conocidos = ahora.toSet()
        return nuevos.ifEmpty { null }
    }
}
