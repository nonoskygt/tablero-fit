package com.nonosky.fitdash.datos

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Build
import android.os.Environment
import android.util.Log
import com.nonosky.fitdash.Vivo
import java.io.File
import java.io.FileOutputStream

/**
 * La base en el radio, y su copia de seguridad en la memoria compartida.
 *
 * Abre SIN escritura diferida (WAL) para que cada dato quede en el disco antes
 * de seguir: el radio se apaga con la llave, sin avisar.
 */
class BaseDatos private constructor(private val app: Context) : Sql {

    private class Ayudante(c: Context) : SQLiteOpenHelper(
        c, ARCHIVO, null, Esquema.VERSION,
        // El de Android BORRA la base si la ve dañada. Aqui se aparta, nunca se borra.
        { db ->
            val f = File(db.path)
            runCatching { db.close() }
            val aparte = File(f.parentFile, "$ARCHIVO.danada-${System.currentTimeMillis()}")
            Log.e(TAG, "base dañada; se aparta en ${aparte.name}: ${f.renameTo(aparte)}")
        },
    ) {
        init { setWriteAheadLoggingEnabled(false) }

        override fun onConfigure(db: SQLiteDatabase) {
            db.rawQuery("PRAGMA synchronous=FULL", null).use { it.moveToFirst() }
            db.rawQuery("PRAGMA recursive_triggers=ON", null).use { it.moveToFirst() }
        }

        override fun onCreate(db: SQLiteDatabase) = Esquema.desde(0).forEach(db::execSQL)

        // Android lo corre dentro de una transaccion: o queda entera o no pasa.
        override fun onUpgrade(db: SQLiteDatabase, de: Int, a: Int) = Esquema.desde(de).forEach(db::execSQL)
    }

    private val db: SQLiteDatabase = Ayudante(app).writableDatabase

    override fun ejecutar(sql: String, vararg args: Any?) = db.execSQL(sql, args)

    override fun <T> leer(sql: String, vararg args: Any?, fila: (Fila) -> T): List<T> =
        db.rawQueryWithFactory(
            { _, d, tabla, q ->
                // Con su tipo: rawQuery solo sabe pasar textos, y "5" no es 5.
                args.forEachIndexed { i, a ->
                    when (a) {
                        is Long -> q.bindLong(i + 1, a)
                        is Double -> q.bindDouble(i + 1, a)
                        null -> q.bindNull(i + 1)
                        else -> q.bindString(i + 1, a.toString())
                    }
                }
                android.database.sqlite.SQLiteCursor(d, tabla, q)
            }, sql, null, "",
        ).use { c ->
            val f = DeCursor(c)
            buildList { while (c.moveToNext()) add(fila(f)) }
        }

    override fun <T> transaccion(bloque: () -> T): T {
        db.beginTransactionNonExclusive()
        try {
            return bloque().also { db.setTransactionSuccessful() }
        } finally {
            db.endTransaction()
        }
    }

    private class DeCursor(val c: Cursor) : Fila {
        override fun largo(i: Int) = c.getLong(i)
        override fun real(i: Int) = c.getDouble(i)
        override fun texto(i: Int): String? = c.getString(i)
        override fun nulo(i: Int) = c.isNull(i)
    }

    // ------------------------------------------------- copia de seguridad

    /**
     * Copia entera en `Fit/` de la memoria compartida, que sobrevive a
     * desinstalar la app. Lleva el nombre de la instalacion: una app recien
     * instalada y vacia no puede pisar la copia de la anterior.
     *
     * shortcut: copia el archivo completo cada vez, pasar a incremental si
     * llega a pesar cientos de MB y se nota.
     */
    @Synchronized
    fun copiar(registro: Registro): String {
        if (registro.vacio()) return "todavía no hay nada que copiar"
        if (!hayPermiso(app)) return "falta el permiso de almacenamiento"
        val destino = File(carpeta(), "registro-fit-${registro.instalacion()}.db")
        val tmp = File(carpeta(), destino.name + ".parte")
        return runCatching {
            carpeta().mkdirs()
            // Dentro de una transaccion nadie mas escribe: el archivo esta quieto.
            transaccion {
                File(db.path).inputStream().use { de ->
                    FileOutputStream(tmp).use { a -> de.copyTo(a); a.fd.sync() }
                }
            }
            check(tmp.renameTo(destino)) { "no se pudo poner en su sitio" }
            Vivo.copiaMs = System.currentTimeMillis()
            "copia al día"
        }.getOrElse { Log.w(TAG, "copia: ${it.message}"); "no se pudo copiar: ${it.message}" }
    }

    /** Trae de las copias que haya en el radio todo lo que aqui falte. */
    @Synchronized
    fun restaurar(registro: Registro): String {
        if (!hayPermiso(app)) return "Falta el permiso de almacenamiento."
        val copias = carpeta().listFiles { f -> f.name.startsWith("registro-fit-") && f.name.endsWith(".db") }.orEmpty()
        if (copias.isEmpty()) return "No hay ninguna copia en la carpeta Fit del radio."
        var viajes = 0
        var cargas = 0
        val fallos = mutableListOf<String>()
        for (f in copias) {
            // Se lee de un duplicado: el original no se toca ni para abrirlo.
            val dup = File(app.cacheDir, "copia.db")
            runCatching {
                f.copyTo(dup, overwrite = true)
                registro.importar(dup.path)
            }.onSuccess { (v, g) -> viajes += v; cargas += g }
                .onFailure { fallos += "${f.name}: ${it.message}"; Log.w(TAG, "restaurar ${f.name}", it) }
            dup.delete()
        }
        return "Se agregaron $viajes viajes y $cargas cargas de gasolina." +
            if (fallos.isEmpty()) "" else " No se pudo leer: ${fallos.joinToString()}"
    }

    companion object {
        private const val TAG = "BaseDatos"
        private const val ARCHIVO = "registro.db"

        @Volatile private var unica: BaseDatos? = null

        fun de(c: Context): BaseDatos = unica ?: synchronized(this) {
            unica ?: BaseDatos(c.applicationContext).also { unica = it }
        }

        @Suppress("DEPRECATION")
        fun carpeta() = File(Environment.getExternalStorageDirectory(), "Fit")

        fun hayPermiso(c: Context) = Build.VERSION.SDK_INT < 23 ||
            c.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }
}
