package com.nonosky.fitdash.mapa

import android.util.Log
import com.nonosky.fitdash.FitApp
import java.io.File
import java.io.FileOutputStream
import kotlin.concurrent.thread

/**
 * El mapa de Guatemala viaja dentro del APK y se saca a un archivo la primera
 * vez: la biblioteca necesita un archivo de verdad para leerlo a saltos.
 */
object Mapa {
    private const val ARCHIVO = "guatemala.map"
    const val ATRIBUCION = "© Colaboradores de OpenStreetMap · Mapsforge"

    /** Null mientras se prepara. */
    @Volatile var listo: File? = null
        private set
    @Volatile var fallo: String? = null
        private set

    fun preparar(app: FitApp) = thread(name = "mapa") {
        runCatching {
            val destino = File(app.filesDir, ARCHIVO)
            val largo = app.assets.openFd(ARCHIVO).use { it.length }
            if (destino.length() != largo) {
                val parte = File(app.filesDir, "$ARCHIVO.parte")
                app.assets.open(ARCHIVO).use { de -> FileOutputStream(parte).use { a -> de.copyTo(a, 1 shl 20); a.fd.sync() } }
                check(parte.length() == largo && parte.renameTo(destino)) { "copia incompleta" }
            }
            listo = destino
        }.onFailure {
            Log.e("Mapa", "preparar", it)
            fallo = "No se pudo preparar el mapa (${it.message}). ¿Hay 150 MB libres en el radio?"
        }
    }
}
