package com.nonosky.fitdash.diag

import android.content.Context
import com.nonosky.fitdash.R

/** Que significa cada codigo, en español. Sale de `res/raw/dtc.txt`, sin internet. */
object TablaDtc {

    enum class Gravedad { LEVE, ATENCION, GRAVE }

    data class Entrada(
        val codigo: String,
        val gravedad: Gravedad,
        val titulo: String,
        val explicacion: String,
        val causas: String,
        val revisar: String,
    )

    /** Se lee al abrir la pantalla y se suelta con ella. */
    fun leer(context: Context): Map<String, Entrada> =
        context.resources.openRawResource(R.raw.dtc).bufferedReader().useLines(::interpretar)

    fun interpretar(lineas: Sequence<String>): Map<String, Entrada> =
        lineas.filter { it.isNotBlank() && !it.startsWith("#") }
            .map { it.split('\t') }
            .filter { it.size == 6 }
            .associate { p ->
                p[0] to Entrada(
                    p[0],
                    when (p[1]) {
                        "grave" -> Gravedad.GRAVE
                        "atencion" -> Gravedad.ATENCION
                        else -> Gravedad.LEVE
                    },
                    p[2], p[3], p[4], p[5],
                )
            }
}
