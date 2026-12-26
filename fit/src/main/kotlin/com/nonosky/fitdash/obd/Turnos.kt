package com.nonosky.fitdash.obd

/**
 * A quien le toca preguntar. El adaptador da una o dos respuestas por segundo
 * para todo: se reparten segun cuanto se atrasa cada dato frente a su periodo.
 */
class Turnos(private val ahora: () -> Long) {
    private class E { var desde = 0L; var fallos = 0; var mudo = false }
    private val estado = HashMap<Int, E>()

    /** El mas atrasado, o null si ninguno se atrasa. */
    fun siguiente(periodos: Map<Int, Long>): Int? {
        val t = ahora()
        return periodos.maxByOrNull { (pid, cada) -> atraso(pid, cada, t) }?.takeIf { atraso(it.key, it.value, t) >= 1 }?.key
    }

    private fun atraso(pid: Int, cada: Long, t: Long): Double {
        val e = estado[pid] ?: return 1e6 - cada
        // El que falla se reintenta antes; el que nunca contesta, mucho menos.
        return (t - e.desde).toDouble() / if (e.mudo) cada * 10 else if (e.fallos > 0) cada / 2 else cada
    }

    /** @return los que no contestan nunca o dan valores imposibles. */
    fun anotar(pid: Int, bien: Boolean): Set<Int> {
        val e = estado.getOrPut(pid) { E() }
        e.desde = ahora()
        if (bien) { e.fallos = 0; e.mudo = false } else if (++e.fallos >= MUDO) e.mudo = true
        return estado.filterValues { it.mudo }.keys.toSet()
    }

    companion object {
        /** Turnos seguidos de 4 preguntas sin nada: con 85 % de perdidas pasa por azar 1 de cada 1300 veces. */
        private const val MUDO = 11

        /** Cada cuanto conviene tener cada dato, en milisegundos. */
        fun periodos(hay: Set<Int>, visibles: Set<Int>, acelerador: Int, quieto: Boolean): Map<Int, Long> = buildMap {
            fun si(pid: Int, ms: Long) { if (pid in hay) put(pid, minOf(ms, get(pid) ?: ms)) }
            // Lo que se ve.
            for (pid in visibles) si(pid, 4_000)
            for (s in listOf(Pids.REFRIGERANTE, Pids.AIRE, Pids.CATALIZADOR)) if (s.pid in this) put(s.pid, 8_000)
            for (pid in listOf(acelerador, Pids.MEZCLA.pid)) if (pid in this) put(pid, 2_000)
            // Lo que hace falta siempre: viajes, gasto y nivel del tanque.
            put(Pids.RPM.pid, 1_500)
            put(Pids.VELOCIDAD.pid, 2_500)
            if (Pids.CARGA_ABS.pid in hay) si(Pids.CARGA_ABS.pid, 2_500) else { si(Pids.MAP.pid, 2_500); si(Pids.AIRE.pid, 20_000) }
            si(acelerador, 4_000)
            si(Pids.MEZCLA.pid, 5_000)
            si(Pids.REFRIGERANTE.pid, 15_000)   // para la alerta de motor caliente
            for (s in listOf(Pids.LAMBDA_PEDIDA, Pids.AJUSTE_CORTO, Pids.AJUSTE_LARGO)) si(s.pid, 20_000)
            // Quieto es cuando el nivel dice la verdad.
            if (Pids.NIVEL.pid in hay) put(Pids.NIVEL.pid, if (quieto) 4_000 else 15_000)
        }
    }
}
