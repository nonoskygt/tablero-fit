package com.nonosky.fitdash.diag

/**
 * Lo unico cierto que se puede decir de un codigo que NO esta en la tabla: de
 * que sistema es y si el numero es del estandar o del fabricante. Sale de la
 * forma del codigo (SAE J2012). El significado no se adivina.
 */
object GrupoDtc {

    private val FORMA = Regex("^[PBCU][0-3][0-9A-F]{3}$")

    /** null si no tiene forma de codigo OBD. */
    fun de(codigo: String): String? {
        val c = codigo.trim().uppercase()
        if (!FORMA.matches(c)) return null
        return "Sistema: ${sistema(c)}. " + when (c[1]) {
            '0' -> "El número es del estándar OBD2."
            '1' -> "El número es propio del fabricante: su significado está en el manual de servicio."
            else -> "El número puede ser del estándar o del fabricante."
        }
    }

    private fun sistema(c: String): String = when (c[0]) {
        'B' -> "carrocería"
        'C' -> "chasis (frenos, dirección o suspensión)"
        'U' -> "comunicación entre computadoras"
        else -> if (c[1] == '3') "motor o caja" else when (c[2]) {
            '0', '1', '2' -> "mezcla de aire y combustible"
            '3' -> "encendido"
            '4' -> "control de emisiones"
            '5' -> "velocidad, ralentí y entradas auxiliares"
            '6' -> "computadora y sus salidas"
            '7', '8' -> "caja de cambios"
            else -> "motor o caja"
        }
    }
}
