package com.nonosky.fitdash.datos

import java.util.UUID

/** Una fila de una consulta. Columnas por posicion. */
interface Fila {
    fun largo(i: Int): Long
    fun real(i: Int): Double
    fun texto(i: Int): String?
    fun nulo(i: Int): Boolean
}

/**
 * Lo minimo que [Registro] necesita de SQLite. Hay dos: la de Android
 * ([BaseDatos]) y la de las pruebas, sobre un SQLite de verdad en la PC.
 */
interface Sql {
    fun ejecutar(sql: String, vararg args: Any?)
    fun <T> leer(sql: String, vararg args: Any?, fila: (Fila) -> T): List<T>
    fun <T> transaccion(bloque: () -> T): T
}

data class Viaje(
    val id: Long,
    val inicioMs: Long,
    /** Null = en curso. */
    val finMs: Long?,
    val distM: Double,
    val medidoMs: Long,
    val estimadoMs: Long,
    val velMaxKmh: Double?,
    /** Se cerro al volver a encender: el radio se apago a medio viaje. */
    val recuperado: Boolean,
    val horaOk: Boolean,
)

data class Punto(val tMs: Long, val lat: Double, val lon: Double, val precM: Double, val velKmh: Double?)

/** Un dia, un mes o el total. */
data class Suma(val clave: String, val viajes: Int, val distM: Double, val medidoMs: Long, val estimadoMs: Long)

data class Ubicacion(val lat: Double, val lon: Double, val precM: Double?, val edadMs: Long?)

data class Carga(
    val id: Long,
    val tMs: Long,
    val horaOk: Boolean,
    val galonesMil: Long,
    val precioCent: Long,
    val totalCent: Long,
    val ubicacion: Ubicacion?,
    /** La estimacion que esta carga confirma, si hubo. */
    val estimada: Estimada? = null,
)

/** Una carga deducida del nivel. [precioCent] null = nunca se guardo un precio. */
data class Estimada(
    val uuid: String,
    val tMs: Long,
    val horaOk: Boolean,
    val antesPct: Double,
    val despuesPct: Double,
    val galonesMil: Long,
    val precioCent: Long?,
    /** El flotador se pega con el tanque lleno o casi vacio: pudo ser mas. */
    val alMenos: Boolean,
    val ubicacion: Ubicacion?,
) {
    val totalCent get() = precioCent?.let { Registro.totalCent(galonesMil, it) }
    val puntos get() = despuesPct - antesPct
}

/** Una lectura o un borrado del escaner, tal como se vio. */
data class Escaneo(val tMs: Long, val horaOk: Boolean, val tipo: String, val resumen: String, val detalle: String)

/**
 * El registro del carro: viajes, horas de motor y gasolina.
 *
 * NADA de aqui se puede borrar, y no es solo que no haya boton: los triggers de
 * [Esquema] rechazan el DELETE, y el UPDATE de lo que ya esta cerrado.
 *
 * Se escribe en el acto, punto por punto, porque el radio se apaga de golpe con
 * la llave: lo que no este en la base en ese instante, se pierde.
 */
class Registro(private val db: Sql) {

    // ------------------------------------------------------------- escribir

    fun abrir(tMs: Long, horaOk: Boolean): Long {
        val uuid = UUID.randomUUID().toString()
        db.ejecutar("INSERT INTO viajes(uuid, inicio_ms, hora_ok) VALUES(?,?,?)", uuid, tMs, if (horaOk) 1L else 0L)
        return db.leer("SELECT id FROM viajes WHERE uuid=?", uuid) { it.largo(0) }.first()
    }

    /** [tramoM] = metros ganados desde el punto anterior, ya filtrados. */
    fun punto(viaje: Long, p: Punto, tramoM: Double, altM: Double? = null) = db.ejecutar(
        "INSERT INTO puntos(viaje_id, t_ms, lat, lon, prec_m, vel_kmh, tramo_m, alt_m) VALUES(?,?,?,?,?,?,?,?)",
        viaje, p.tMs, p.lat, p.lon, p.precM, p.velKmh, tramoM, altM,
    )

    /** [dtMs] de motor encendido que terminan en [tMs]. */
    fun latido(viaje: Long, tMs: Long, dtMs: Long, medido: Boolean) = db.ejecutar(
        "INSERT INTO latidos(viaje_id, t_ms, dt_ms, medido) VALUES(?,?,?,?)",
        viaje, tMs, dtMs, if (medido) 1L else 0L,
    )

    /** La ultima señal de vida del viaje: ahi termina, no cuando se cierra. */
    fun ultimaActividad(viaje: Long): Long = db.leer(
        """SELECT max(v.inicio_ms,
             coalesce((SELECT max(t_ms) FROM puntos WHERE viaje_id=v.id), 0),
             coalesce((SELECT max(t_ms) FROM latidos WHERE viaje_id=v.id), 0))
           FROM viajes v WHERE v.id=?""", viaje,
    ) { it.largo(0) }.first()

    /** Cierra el viaje con sus totales. Desde aqui ya no se puede tocar. */
    fun cerrar(viaje: Long, recuperado: Boolean) = db.transaccion {
        val fin = ultimaActividad(viaje)
        db.ejecutar(
            """INSERT INTO viaje_dias(viaje_id, dia, dist_m, medido_ms, estimado_ms)
               SELECT viaje_id, dia, sum(dist_m), sum(medido_ms), sum(estimado_ms)
               FROM tramos_dia WHERE viaje_id=? GROUP BY dia""", viaje,
        )
        db.ejecutar(
            """UPDATE viajes SET
                 dist_m=(SELECT coalesce(sum(dist_m),0) FROM viaje_dias WHERE viaje_id=viajes.id),
                 medido_ms=(SELECT coalesce(sum(medido_ms),0) FROM viaje_dias WHERE viaje_id=viajes.id),
                 estimado_ms=(SELECT coalesce(sum(estimado_ms),0) FROM viaje_dias WHERE viaje_id=viajes.id),
                 vel_max=(SELECT max(vel_kmh) FROM puntos WHERE viaje_id=viajes.id),
                 recuperado=?, fin_ms=?
               WHERE id=?""", if (recuperado) 1L else 0L, fin, viaje,
        )
    }

    /**
     * Al encender: que hacer con el viaje que el corte de corriente dejo abierto.
     *
     * Si el corte fue corto es el mismo viaje y se sigue; si no, se cierra en su
     * ultimo dato. Con la hora del radio atrasada no se sabe cuanto paso, y
     * entonces tambien se cierra.
     *
     * @return el viaje que continua, o null.
     */
    fun recuperar(ahoraMs: Long): Long? {
        var sigue: Long? = null
        val abiertos = db.leer("SELECT id FROM viajes WHERE fin_ms IS NULL ORDER BY id DESC") { it.largo(0) }
        for (v in abiertos) {
            val hueco = ahoraMs - ultimaActividad(v)
            if (sigue == null && v == abiertos.first() && hueco in 0..PAUSA_MAX_MS) sigue = v
            else cerrar(v, recuperado = true)
        }
        return sigue
    }

    /** Donde empieza lo escrito desde este encendido. Ver [corregirReloj]. */
    data class Sesion(val puntoDesde: Long, val latidoDesde: Long)

    fun sesion() = Sesion(
        db.leer("SELECT coalesce(max(id),0) FROM puntos") { it.largo(0) }.first(),
        db.leer("SELECT coalesce(max(id),0) FROM latidos") { it.largo(0) }.first(),
    )

    /**
     * El GPS dijo que la hora del radio estaba mal por [deltaMs]: se corrige lo
     * escrito en este encendido.
     *
     * Si el viaje venia de antes del corte y con la hora buena resulta que paso
     * mas de [PAUSA_MAX_MS], no era el mismo viaje: se parte en dos.
     *
     * @return el viaje en curso, que puede ser otro.
     */
    fun corregirReloj(viaje: Long, s: Sesion, abiertoAhora: Boolean, deltaMs: Long): Long = db.transaccion {
        val antes = db.leer(
            """SELECT max(v.inicio_ms,
                 coalesce((SELECT max(t_ms) FROM puntos WHERE viaje_id=v.id AND id<=?), 0),
                 coalesce((SELECT max(t_ms) FROM latidos WHERE viaje_id=v.id AND id<=?), 0))
               FROM viajes v WHERE v.id=?""", s.puntoDesde, s.latidoDesde, viaje,
        ) { it.largo(0) }.first()
        db.ejecutar("UPDATE puntos SET t_ms=t_ms+? WHERE viaje_id=? AND id>?", deltaMs, viaje, s.puntoDesde)
        db.ejecutar("UPDATE latidos SET t_ms=t_ms+? WHERE viaje_id=? AND id>?", deltaMs, viaje, s.latidoDesde)
        if (abiertoAhora) {
            db.ejecutar("UPDATE viajes SET inicio_ms=inicio_ms+?, hora_ok=1 WHERE id=?", deltaMs, viaje)
            return@transaccion viaje
        }
        val primero = db.leer(
            """SELECT min(t) FROM (SELECT min(t_ms) t FROM puntos WHERE viaje_id=? AND id>?
               UNION ALL SELECT min(t_ms-dt_ms) FROM latidos WHERE viaje_id=? AND id>?)""",
            viaje, s.puntoDesde, viaje, s.latidoDesde,
        ) { if (it.nulo(0)) null else it.largo(0) }.first()
        if (primero != null && primero - antes in 0..PAUSA_MAX_MS) return@transaccion viaje

        val nuevo = abrir(primero ?: (antes + deltaMs), horaOk = true)
        db.ejecutar("UPDATE puntos SET viaje_id=? WHERE viaje_id=? AND id>?", nuevo, viaje, s.puntoDesde)
        db.ejecutar("UPDATE latidos SET viaje_id=? WHERE viaje_id=? AND id>?", nuevo, viaje, s.latidoDesde)
        cerrar(viaje, recuperado = true)
        nuevo
    }

    /** Guarda una carga de gasolina. El total se calcula aqui, redondeado al centavo. */
    fun cargar(uuid: String, tMs: Long, horaOk: Boolean, galonesMil: Long, precioCent: Long, u: Ubicacion?) =
        db.ejecutar(
            """INSERT INTO gasolina(uuid, t_ms, hora_ok, galones_mil, precio_cent, total_cent, lat, lon, prec_m, edad_ms)
               VALUES(?,?,?,?,?,?,?,?,?,?)""",
            uuid, tMs, if (horaOk) 1L else 0L, galonesMil, precioCent, totalCent(galonesMil, precioCent),
            u?.lat, u?.lon, u?.precM, u?.edadMs,
        )

    // -------------------------------------------------- gasolina automatica

    /** El nivel estable del tanque; queda escrito para comparar tras un apagon. */
    fun nivel(tMs: Long, pct: Double) =
        db.ejecutar("INSERT INTO niveles(uuid, t_ms, pct) VALUES(?,?,?)", UUID.randomUUID().toString(), tMs, pct)

    fun ultimoNivel(): Double? = db.leer("SELECT pct FROM niveles ORDER BY t_ms DESC, id DESC LIMIT 1") { it.real(0) }.firstOrNull()

    /**
     * Guarda la carga estimada y el nivel nuevo, o ninguna de las dos. Si el
     * dueño ya la habia tecleado hace un momento, queda enlazada de una vez.
     */
    fun estimar(e: Estimada) = db.transaccion {
        db.ejecutar(
            """INSERT INTO cargas_estimadas(uuid, t_ms, hora_ok, antes_pct, despues_pct, galones_mil, precio_cent, al_menos, lat, lon, prec_m, edad_ms)
               VALUES(?,?,?,?,?,?,?,?,?,?,?,?)""",
            e.uuid, e.tMs, if (e.horaOk) 1L else 0L, e.antesPct, e.despuesPct, e.galonesMil, e.precioCent,
            if (e.alMenos) 1L else 0L, e.ubicacion?.lat, e.ubicacion?.lon, e.ubicacion?.precM, e.ubicacion?.edadMs,
        )
        nivel(e.tMs, e.despuesPct)
        db.leer(
            """SELECT uuid FROM gasolina WHERE t_ms BETWEEN ? AND ? AND uuid NOT IN (SELECT gasolina_uuid FROM enlaces_carga WHERE gasolina_uuid IS NOT NULL)
               ORDER BY t_ms DESC LIMIT 1""", e.tMs - YA_TECLEADA_MS, e.tMs,
        ) { it.texto(0)!! }.firstOrNull()?.let { enlazar(e.uuid, it) }
        Unit
    }

    /** [carga] confirma la estimacion; null = el dueño dijo que no fue una carga. */
    fun enlazar(estimada: String, carga: String?) =
        db.ejecutar("INSERT INTO enlaces_carga(estimada_uuid, gasolina_uuid) VALUES(?,?)", estimada, carga)

    /** Las automaticas sin datos exactos ni descartadas. Cuentan en los totales tal como estan. */
    fun pendientes(): List<Estimada> = estimadas("WHERE e.uuid NOT IN (SELECT estimada_uuid FROM enlaces_carga)")

    /** La estimacion que una carga tecleada en [tMs] confirmaria. */
    fun porConfirmar(tMs: Long): Estimada? =
        pendientes().filter { tMs - it.tMs in -YA_TECLEADA_MS..CONFIRMAR_MS }.minByOrNull { kotlin.math.abs(tMs - it.tMs) }

    private fun estimadas(donde: String, vararg args: Any?): List<Estimada> =
        db.leer("SELECT $COLS_ESTIMADA FROM cargas_estimadas e $donde ORDER BY e.t_ms DESC, e.id DESC", *args) { aEstimada(it, 0) }

    private fun aEstimada(f: Fila, d: Int) = Estimada(
        f.texto(d)!!, f.largo(d + 1), f.largo(d + 2) == 1L, f.real(d + 3), f.real(d + 4), f.largo(d + 5),
        if (f.nulo(d + 6)) null else f.largo(d + 6), f.largo(d + 7) == 1L, aUbicacion(f, d + 8),
    )

    private fun aUbicacion(f: Fila, d: Int) = if (f.nulo(d)) null else Ubicacion(
        f.real(d), f.real(d + 1), if (f.nulo(d + 2)) null else f.real(d + 2), if (f.nulo(d + 3)) null else f.largo(d + 3),
    )

    /** Metros andados entre dos momentos. */
    fun metros(desdeMs: Long, hastaMs: Long): Double = db.leer(
        """SELECT coalesce(sum(CASE WHEN v.fin_ms IS NOT NULL AND v.inicio_ms>=?1 AND v.fin_ms<=?2 THEN v.dist_m
             ELSE (SELECT coalesce(sum(tramo_m),0) FROM puntos WHERE viaje_id=v.id AND t_ms>?1 AND t_ms<=?2) END),0)
           FROM viajes v WHERE v.inicio_ms<=?2 AND (v.fin_ms IS NULL OR v.fin_ms>=?1)""", desdeMs, hastaMs,
    ) { it.real(0) }.first()

    /**
     * Puntos de tanque gastados en un viaje, sumando lo que se cargo adentro.
     * Null = falta el nivel, o hubo una carga que el nivel no vio.
     */
    fun puntosGastados(v: Viaje): Double? {
        val fin = v.finMs ?: Long.MAX_VALUE
        fun nivelEn(t: Long) = db.leer("SELECT pct FROM niveles WHERE t_ms<=? ORDER BY t_ms DESC, id DESC LIMIT 1", t) { it.real(0) }.firstOrNull()
        val antes = nivelEn(v.inicioMs) ?: return null
        val despues = nivelEn(fin) ?: return null
        val sueltas = db.leer(
            "SELECT count(*) FROM gasolina WHERE t_ms BETWEEN ? AND ? AND uuid NOT IN (SELECT gasolina_uuid FROM enlaces_carga WHERE gasolina_uuid IS NOT NULL)", v.inicioMs, fin,
        ) { it.largo(0) }.first()
        if (sueltas > 0) return null
        // La descartada tambien movio el nivel: se suma igual.
        return antes - despues + estimadas("WHERE e.t_ms BETWEEN ? AND ?", v.inicioMs, fin).sumOf { it.puntos }
    }

    /** Gasolina calculada en un rato, y lo andado en ese mismo rato. */
    fun consumo(tMs: Long, gal: Double, metros: Double) =
        db.ejecutar("INSERT INTO consumo(uuid, t_ms, gal, m) VALUES(?,?,?,?)", UUID.randomUUID().toString(), tMs, gal, metros)

    /** Galones y metros calculados entre dos momentos. */
    fun consumoEntre(desdeMs: Long, hastaMs: Long): Pair<Double, Double> = db.leer(
        "SELECT coalesce(sum(gal),0), coalesce(sum(m),0) FROM consumo WHERE t_ms>? AND t_ms<=?", desdeMs, hastaMs,
    ) { it.real(0) to it.real(1) }.first()

    /** Galones gastados con el motor andando y el carro detenido: los renglones sin metros. */
    fun consumoDetenido(desdeMs: Long, hastaMs: Long): Double =
        db.leer("SELECT coalesce(sum(gal),0) FROM consumo WHERE m=0 AND t_ms>? AND t_ms<=?", desdeMs, hastaMs) { it.real(0) }.first()

    /** A como se pago la gasolina que habia en [tMs]: la carga anterior o, si no hay, la mas cercana. */
    fun precioEn(tMs: Long): Long? = db.leer(
        """SELECT precio_cent FROM (SELECT t_ms, precio_cent FROM gasolina UNION ALL SELECT t_ms, precio_cent FROM cargas_estimadas
             WHERE precio_cent IS NOT NULL AND uuid NOT IN (SELECT estimada_uuid FROM enlaces_carga))
           ORDER BY t_ms<=?1 DESC, abs(t_ms-?1) LIMIT 1""", tMs,
    ) { it.largo(0) }.firstOrNull()

    /** Galones y metros de los ultimos [metros] andados. */
    fun consumoReciente(metros: Double): Pair<Double, Double> {
        var gal = 0.0; var m = 0.0
        for ((g, d) in db.leer("SELECT gal, m FROM consumo ORDER BY t_ms DESC, id DESC LIMIT 1500") { it.real(0) to it.real(1) }) {
            if (m >= metros) break
            gal += g; m += d
        }
        return gal to m
    }

    // ------------------------------------------------------------- escaner

    fun escanear(e: Escaneo) = db.ejecutar(
        "INSERT INTO escaneos(uuid, t_ms, hora_ok, tipo, resumen, detalle) VALUES(?,?,?,?,?,?)",
        UUID.randomUUID().toString(), e.tMs, if (e.horaOk) 1L else 0L, e.tipo, e.resumen, e.detalle,
    )

    fun escaneos(cuantos: Int = -1): List<Escaneo> = db.leer(
        "SELECT t_ms, hora_ok, tipo, resumen, detalle FROM escaneos ORDER BY t_ms DESC, id DESC LIMIT ?", cuantos.toLong(),
    ) { Escaneo(it.largo(0), it.largo(1) == 1L, it.texto(2)!!, it.texto(3)!!, it.texto(4)!!) }

    // ----------------------------------------------------------------- leer

    fun viajes(cuantos: Int = -1): List<Viaje> = leerViajes("ORDER BY v.inicio_ms DESC, v.id DESC LIMIT ?", cuantos.toLong())

    fun viaje(id: Long): Viaje? = leerViajes("WHERE v.id=?", id).firstOrNull()

    // Las cifras del viaje en curso salen de sus puntos; las de uno cerrado, de
    // su propia fila, que es inmediato aunque haya miles.
    private fun leerViajes(resto: String, vararg args: Any?): List<Viaje> = db.leer(
        """SELECT v.id, v.inicio_ms, v.fin_ms,
             CASE WHEN v.fin_ms IS NULL THEN (SELECT coalesce(sum(tramo_m),0) FROM puntos WHERE viaje_id=v.id) ELSE v.dist_m END,
             CASE WHEN v.fin_ms IS NULL THEN (SELECT coalesce(sum(dt_ms*medido),0) FROM latidos WHERE viaje_id=v.id) ELSE v.medido_ms END,
             CASE WHEN v.fin_ms IS NULL THEN (SELECT coalesce(sum(dt_ms*(1-medido)),0) FROM latidos WHERE viaje_id=v.id) ELSE v.estimado_ms END,
             CASE WHEN v.fin_ms IS NULL THEN (SELECT max(vel_kmh) FROM puntos WHERE viaje_id=v.id) ELSE v.vel_max END,
             v.recuperado, v.hora_ok
           FROM viajes v $resto""", *args,
    ) {
        Viaje(
            it.largo(0), it.largo(1), if (it.nulo(2)) null else it.largo(2), it.real(3), it.largo(4),
            it.largo(5), if (it.nulo(6)) null else it.real(6), it.largo(7) == 1L, it.largo(8) == 1L,
        )
    }

    fun puntos(viaje: Long): List<Punto> =
        db.leer("SELECT t_ms, lat, lon, prec_m, vel_kmh FROM puntos WHERE viaje_id=? ORDER BY id", viaje, fila = ::aPunto)

    fun ultimoPunto(): Punto? =
        db.leer(
            """SELECT t_ms, lat, lon, prec_m, vel_kmh FROM puntos WHERE viaje_id=(
                 SELECT v.id FROM viajes v WHERE EXISTS(SELECT 1 FROM puntos p WHERE p.viaje_id=v.id)
                 ORDER BY v.inicio_ms DESC LIMIT 1)
               ORDER BY id DESC LIMIT 1""", fila = ::aPunto,
        ).firstOrNull()

    private fun aPunto(f: Fila) =
        Punto(f.largo(0), f.real(1), f.real(2), f.real(3), if (f.nulo(4)) null else f.real(4))

    fun porDia(): List<Suma> = sumas("dia")
    fun porMes(): List<Suma> = sumas("substr(dia,1,7)")
    fun hoy(ahoraMs: Long): Suma? = sumas("dia", "WHERE dia=date(?/1000-21600,'unixepoch')", ahoraMs).firstOrNull()
    fun total(): Suma = sumas("'total'").firstOrNull() ?: Suma("total", 0, 0.0, 0, 0)

    private fun sumas(clave: String, donde: String = "", vararg args: Any?): List<Suma> = db.leer(
        """SELECT $clave AS k, count(DISTINCT viaje_id), sum(dist_m), sum(medido_ms), sum(estimado_ms)
           FROM tramos_dia $donde GROUP BY k ORDER BY k DESC""", *args,
    ) { Suma(it.texto(0)!!, it.largo(1).toInt(), it.real(2), it.largo(3), it.largo(4)) }

    fun cargas(): List<Carga> = db.leer(
        """SELECT g.id, g.t_ms, g.hora_ok, g.galones_mil, g.precio_cent, g.total_cent, g.lat, g.lon, g.prec_m, g.edad_ms, $COLS_ESTIMADA
           FROM gasolina g LEFT JOIN enlaces_carga n ON n.gasolina_uuid=g.uuid LEFT JOIN cargas_estimadas e ON e.uuid=n.estimada_uuid
           ORDER BY g.t_ms DESC, g.id DESC""",
    ) {
        Carga(
            it.largo(0), it.largo(1), it.largo(2) == 1L, it.largo(3), it.largo(4), it.largo(5), aUbicacion(it, 6),
            if (it.nulo(10)) null else aEstimada(it, 10),
        )
    }

    /** El precio de la ultima carga, para dejarlo ya puesto. Null = todavia no hay. */
    fun ultimoPrecioCent(): Long? =
        db.leer("SELECT precio_cent FROM gasolina ORDER BY t_ms DESC, id DESC LIMIT 1") { it.largo(0) }.firstOrNull()

    /** La hora mas reciente que hay escrita: si el reloj dice menos, esta mal. */
    fun ultimaHora(): Long = db.leer(
        """SELECT max(coalesce((SELECT max(coalesce(fin_ms, inicio_ms)) FROM viajes),0),
                      coalesce((SELECT max(t_ms) FROM gasolina),0), coalesce((SELECT max(t_ms) FROM niveles),0),
                      coalesce((SELECT max(t_ms) FROM escaneos),0))""",
    ) { it.largo(0) }.first()

    fun vacio(): Boolean = db.leer(
        "SELECT (SELECT count(*) FROM viajes) + (SELECT count(*) FROM gasolina) + (SELECT count(*) FROM niveles) + (SELECT count(*) FROM escaneos)",
    ) { it.largo(0) }.first() == 0L

    /** El nombre de esta instalacion: su copia lleva este nombre y no pisa la de otra. */
    fun instalacion(): String = db.leer("SELECT valor FROM meta WHERE clave='instalacion'") { it.texto(0)!! }.first()

    // ------------------------------------------------------------ restaurar

    /**
     * SUMA a este registro lo que haya en la copia [ruta] y aqui no este. Nunca
     * quita ni cambia nada, y repetirla no duplica: cada fila lleva su uuid.
     *
     * @return cuantos viajes y cuantas cargas entraron.
     */
    fun importar(ruta: String): Pair<Int, Int> {
        db.ejecutar("ATTACH DATABASE ? AS copia", ruta)
        try {
            val v = db.leer("PRAGMA copia.user_version") { it.largo(0) }.first()
            require(v in 1..Esquema.VERSION.toLong()) { "la copia es de otra versión ($v)" }
            return db.transaccion {
                val desde = db.leer("SELECT coalesce(max(id),0) FROM main.viajes") { it.largo(0) }.first()
                val cargasAntes = contar("main.gasolina")
                // Entran abiertos para poder meterles los puntos, y luego se cierran.
                db.ejecutar(
                    """INSERT INTO main.viajes(uuid, inicio_ms, hora_ok)
                       SELECT uuid, inicio_ms, hora_ok FROM copia.viajes
                       WHERE uuid NOT IN (SELECT uuid FROM main.viajes) ORDER BY id""",
                )
                for ((tabla, cols) in listOf(
                    "puntos" to "t_ms, lat, lon, prec_m, vel_kmh, tramo_m" + if (v >= 2) ", alt_m" else "",
                    "latidos" to "t_ms, dt_ms, medido",
                )) db.ejecutar(
                    """INSERT INTO main.$tabla(viaje_id, $cols)
                       SELECT n.id, ${cols.split(", ").joinToString { "x.$it" }}
                       FROM copia.$tabla x JOIN copia.viajes c ON c.id=x.viaje_id
                       JOIN main.viajes n ON n.uuid=c.uuid WHERE n.id>? ORDER BY x.id""", desde,
                )
                val nuevos = db.leer(
                    """SELECT n.id, c.recuperado, c.fin_ms IS NULL FROM main.viajes n
                       JOIN copia.viajes c ON c.uuid=n.uuid WHERE n.id>?""", desde,
                ) { it.largo(0) to (it.largo(1) == 1L || it.largo(2) == 1L) }
                nuevos.forEach { (id, recuperado) -> cerrar(id, recuperado) }
                db.ejecutar(
                    """INSERT INTO main.gasolina(uuid, t_ms, hora_ok, galones_mil, precio_cent, total_cent, lat, lon, prec_m, edad_ms)
                       SELECT uuid, t_ms, hora_ok, galones_mil, precio_cent, total_cent, lat, lon, prec_m, edad_ms
                       FROM copia.gasolina WHERE uuid NOT IN (SELECT uuid FROM main.gasolina) ORDER BY id""",
                )
                // La copia de la 1.0.3 no trae estas tablas.
                if (v >= 2) {
                    for ((tabla, cols) in listOf(
                        "niveles" to "uuid, t_ms, pct",
                        "consumo" to "uuid, t_ms, gal, m",
                        "cargas_estimadas" to "uuid, t_ms, hora_ok, antes_pct, despues_pct, galones_mil, precio_cent, al_menos, lat, lon, prec_m, edad_ms",
                        "escaneos" to "uuid, t_ms, hora_ok, tipo, resumen, detalle",
                    )) db.ejecutar("INSERT INTO main.$tabla($cols) SELECT $cols FROM copia.$tabla WHERE uuid NOT IN (SELECT uuid FROM main.$tabla) ORDER BY id")
                    db.ejecutar(
                        """INSERT INTO main.enlaces_carga(estimada_uuid, gasolina_uuid) SELECT estimada_uuid, gasolina_uuid FROM copia.enlaces_carga
                           WHERE estimada_uuid NOT IN (SELECT estimada_uuid FROM main.enlaces_carga)
                             AND (gasolina_uuid IS NULL OR gasolina_uuid NOT IN (SELECT gasolina_uuid FROM main.enlaces_carga WHERE gasolina_uuid IS NOT NULL))""",
                    )
                }
                nuevos.size to contar("main.gasolina") - cargasAntes
            }
        } finally {
            db.ejecutar("DETACH DATABASE copia")
        }
    }

    private fun contar(tabla: String): Int = db.leer("SELECT count(*) FROM $tabla") { it.largo(0).toInt() }.first()

    companion object {
        /** Hasta aqui una parada es parte del mismo viaje (llave fuera para echar gasolina). */
        const val PAUSA_MAX_MS = 5 * 60_000L

        /** Teclear la carga y que el nivel suba puede pasar en cualquier orden. */
        private const val YA_TECLEADA_MS = 2 * 3_600_000L
        private const val CONFIRMAR_MS = 12 * 3_600_000L

        private const val COLS_ESTIMADA =
            "e.uuid, e.t_ms, e.hora_ok, e.antes_pct, e.despues_pct, e.galones_mil, e.precio_cent, e.al_menos, e.lat, e.lon, e.prec_m, e.edad_ms"

        fun totalCent(galonesMil: Long, precioCent: Long): Long = (galonesMil * precioCent + 500) / 1000
    }
}

object Esquema {
    const val VERSION = 2

    /** Guatemala: UTC-6 todo el año, sin horario de verano. El radio puede venir en otra zona. */
    private fun dia(t: String) = "date($t/1000-21600,'unixepoch')"

    private fun sinBorrar(tabla: String) =
        "CREATE TRIGGER ${tabla}_no_borrar BEFORE DELETE ON $tabla BEGIN SELECT RAISE(ABORT,'registro protegido: no se borra'); END"

    /** INSERT OR REPLACE borra la fila vieja SIN disparar el trigger de DELETE: se corta antes. */
    private fun sinPisar(tabla: String, igual: String) =
        """CREATE TRIGGER ${tabla}_no_pisar BEFORE INSERT ON $tabla WHEN EXISTS(SELECT 1 FROM $tabla WHERE $igual)
           BEGIN SELECT RAISE(ABORT,'registro protegido: ya existe'); END"""

    private fun soloAbierto(tabla: String): List<String> = listOf(
        """CREATE TRIGGER ${tabla}_cerrado_upd BEFORE UPDATE ON $tabla
           WHEN (SELECT fin_ms FROM viajes WHERE id=OLD.viaje_id) IS NOT NULL
           BEGIN SELECT RAISE(ABORT,'registro protegido: viaje cerrado'); END""",
        """CREATE TRIGGER ${tabla}_cerrado_ins BEFORE INSERT ON $tabla
           WHEN (SELECT fin_ms FROM viajes WHERE id=NEW.viaje_id) IS NOT NULL
           BEGIN SELECT RAISE(ABORT,'registro protegido: viaje cerrado'); END""",
    )

    private val V1: List<String> = listOf(
        "CREATE TABLE meta(clave TEXT PRIMARY KEY NOT NULL, valor TEXT NOT NULL)",
        "INSERT INTO meta VALUES('instalacion', lower(hex(randomblob(4))))",
        """CREATE TABLE viajes(
             id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT NOT NULL UNIQUE,
             inicio_ms INTEGER NOT NULL, fin_ms INTEGER, hora_ok INTEGER NOT NULL,
             dist_m REAL NOT NULL DEFAULT 0, medido_ms INTEGER NOT NULL DEFAULT 0,
             estimado_ms INTEGER NOT NULL DEFAULT 0, vel_max REAL, recuperado INTEGER NOT NULL DEFAULT 0)""",
        """CREATE TABLE puntos(
             id INTEGER PRIMARY KEY AUTOINCREMENT, viaje_id INTEGER NOT NULL REFERENCES viajes(id),
             t_ms INTEGER NOT NULL, lat REAL NOT NULL, lon REAL NOT NULL, prec_m REAL NOT NULL,
             vel_kmh REAL, tramo_m REAL NOT NULL)""",
        "CREATE INDEX puntos_viaje ON puntos(viaje_id)",
        """CREATE TABLE latidos(
             id INTEGER PRIMARY KEY AUTOINCREMENT, viaje_id INTEGER NOT NULL REFERENCES viajes(id),
             t_ms INTEGER NOT NULL, dt_ms INTEGER NOT NULL, medido INTEGER NOT NULL)""",
        "CREATE INDEX latidos_viaje ON latidos(viaje_id)",
        """CREATE TABLE viaje_dias(
             viaje_id INTEGER NOT NULL REFERENCES viajes(id), dia TEXT NOT NULL, dist_m REAL NOT NULL,
             medido_ms INTEGER NOT NULL, estimado_ms INTEGER NOT NULL, PRIMARY KEY(viaje_id, dia))""",
        """CREATE TABLE gasolina(
             id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT NOT NULL UNIQUE, t_ms INTEGER NOT NULL,
             hora_ok INTEGER NOT NULL,
             galones_mil INTEGER NOT NULL CHECK(galones_mil>0), precio_cent INTEGER NOT NULL CHECK(precio_cent>0),
             total_cent INTEGER NOT NULL, lat REAL, lon REAL, prec_m REAL, edad_ms INTEGER)""",
        // Los viajes cerrados ya traen su resumen por dia; el que esta en curso
        // se suma de sus filas. Asi el total no recorre años de puntos.
        """CREATE VIEW tramos_dia AS
             SELECT viaje_id, dia, dist_m, medido_ms, estimado_ms FROM viaje_dias
             UNION ALL
             SELECT p.viaje_id, ${dia("p.t_ms")}, p.tramo_m, 0, 0
               FROM viajes v JOIN puntos p ON p.viaje_id=v.id WHERE v.fin_ms IS NULL
             UNION ALL
             SELECT l.viaje_id, ${dia("l.t_ms")}, 0, l.dt_ms*l.medido, l.dt_ms*(1-l.medido)
               FROM viajes v JOIN latidos l ON l.viaje_id=v.id WHERE v.fin_ms IS NULL""",
        """CREATE TRIGGER viajes_cerrado BEFORE UPDATE ON viajes WHEN OLD.fin_ms IS NOT NULL
           BEGIN SELECT RAISE(ABORT,'registro protegido: viaje cerrado'); END""",
        "CREATE TRIGGER gasolina_fija BEFORE UPDATE ON gasolina BEGIN SELECT RAISE(ABORT,'registro protegido: no se cambia'); END",
        "CREATE TRIGGER viaje_dias_fija BEFORE UPDATE ON viaje_dias BEGIN SELECT RAISE(ABORT,'registro protegido: no se cambia'); END",
        sinPisar("viajes", "id=NEW.id OR uuid=NEW.uuid"),
        sinPisar("puntos", "id=NEW.id"),
        sinPisar("latidos", "id=NEW.id"),
        sinPisar("viaje_dias", "viaje_id=NEW.viaje_id AND dia=NEW.dia"),
        sinPisar("gasolina", "id=NEW.id OR uuid=NEW.uuid"),
    ) + listOf("meta", "viajes", "puntos", "latidos", "viaje_dias", "gasolina").map(::sinBorrar) +
        soloAbierto("puntos") + soloAbierto("latidos") + soloAbierto("viaje_dias").takeLast(1)

    private fun fija(tabla: String) =
        "CREATE TRIGGER ${tabla}_fija BEFORE UPDATE ON $tabla BEGIN SELECT RAISE(ABORT,'registro protegido: no se cambia'); END"

    /**
     * Lo que agrega la 1.1.0. Solo tablas nuevas: lo que ya estaba escrito no se
     * toca. Se enlaza por uuid, porque el id cambia al recuperar una copia.
     */
    private val V2: List<String> = listOf(
        "ALTER TABLE puntos ADD COLUMN alt_m REAL",
        """CREATE TABLE niveles(
             id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT NOT NULL UNIQUE, t_ms INTEGER NOT NULL, pct REAL NOT NULL)""",
        "CREATE INDEX niveles_t ON niveles(t_ms)",
        """CREATE TABLE consumo(
             id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT NOT NULL UNIQUE, t_ms INTEGER NOT NULL, gal REAL NOT NULL, m REAL NOT NULL)""",
        "CREATE INDEX consumo_t ON consumo(t_ms)",
        """CREATE TABLE cargas_estimadas(
             id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT NOT NULL UNIQUE, t_ms INTEGER NOT NULL, hora_ok INTEGER NOT NULL,
             antes_pct REAL NOT NULL, despues_pct REAL NOT NULL, galones_mil INTEGER NOT NULL CHECK(galones_mil>0),
             precio_cent INTEGER CHECK(precio_cent>0), al_menos INTEGER NOT NULL,
             lat REAL, lon REAL, prec_m REAL, edad_ms INTEGER)""",
        "CREATE TABLE enlaces_carga(estimada_uuid TEXT PRIMARY KEY NOT NULL, gasolina_uuid TEXT UNIQUE)",
        """CREATE TABLE escaneos(
             id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT NOT NULL UNIQUE, t_ms INTEGER NOT NULL, hora_ok INTEGER NOT NULL,
             tipo TEXT NOT NULL, resumen TEXT NOT NULL, detalle TEXT NOT NULL)""",
        sinPisar("enlaces_carga", "estimada_uuid=NEW.estimada_uuid OR gasolina_uuid=NEW.gasolina_uuid"),
    ) + listOf("niveles", "consumo", "cargas_estimadas", "escaneos").map { sinPisar(it, "id=NEW.id OR uuid=NEW.uuid") } +
        listOf("niveles", "consumo", "cargas_estimadas", "escaneos", "enlaces_carga").flatMap { listOf(sinBorrar(it), fija(it)) }

    /** Lo que hay que ejecutar para llegar a [VERSION] desde la version [de]; 0 = base nueva. */
    fun desde(de: Int): List<String> = (if (de < 1) V1 else emptyList()) + (if (de < 2) V2 else emptyList())
}
