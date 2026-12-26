package com.nonosky.fitdash.bateria

/** Una lectura completa de la batería de litio. */
data class LecturaBms(
    val basico: BmsJbd.EstadoBasico? = null,
    val celdas: BmsJbd.VoltajesCelda? = null,
    val otras: List<BmsJbd.Respuesta> = emptyList(),
    val problemas: List<String> = emptyList(),
    val traza: List<String> = emptyList(),
) {
    /**
     * Solo se enseña lo creible. Si el total y la suma de las celdas no cuadran,
     * una de las dos escalas esta mal y no se pinta ninguna.
     */
    fun utilizable(): Boolean {
        val b = basico ?: return false
        if (!b.creible()) return false
        val c = celdas ?: return true
        return !c.creible() || c.cuadraCon(b)
    }
}
