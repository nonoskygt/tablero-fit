package com.nonosky.fitdash.viaje

/** Estimado por RPM, con margen para que no parpadee justo en el cambio. Ver docs/GASOLINA.md. */
class Vtec {
    private var activo = false

    /** Sin RPM de ahora no se sabe: null, nunca "activo". */
    fun activo(rpm: Double?, desde: Int): Boolean? {
        if (rpm == null) { activo = false; return null }
        activo = rpm >= if (activo) desde - MARGEN else desde
        return activo
    }

    companion object {
        const val RPM = 3400
        private const val MARGEN = 150
    }
}
