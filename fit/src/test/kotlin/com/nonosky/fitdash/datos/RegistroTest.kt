package com.nonosky.fitdash.datos

import com.nonosky.fitdash.viaje.FiltroGps.Muestra
import com.nonosky.fitdash.viaje.Gasolina
import com.nonosky.fitdash.viaje.Grabador
import com.nonosky.fitdash.viaje.Reloj
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet
import java.sql.SQLException

/** El esquema y las consultas de verdad, sobre un SQLite de verdad. */
class SqlDePc(archivo: File) : Sql, AutoCloseable {
    private val c: Connection = DriverManager.getConnection("jdbc:sqlite:${archivo.path}")
    init {
        ejecutar("PRAGMA recursive_triggers=ON")
        val v = leer("PRAGMA user_version") { it.largo(0) }.first()
        // Lo mismo que hace Android en onCreate y onUpgrade.
        if (v < Esquema.VERSION) transaccion { Esquema.desde(v.toInt()).forEach { ejecutar(it) }; ejecutar("PRAGMA user_version=${Esquema.VERSION}") }
    }
    override fun ejecutar(sql: String, vararg args: Any?) {
        c.prepareStatement(sql).use { s -> args.forEachIndexed { i, a -> s.setObject(i + 1, a) }; s.execute() }
    }
    override fun <T> leer(sql: String, vararg args: Any?, fila: (Fila) -> T): List<T> = c.prepareStatement(sql).use { s ->
        args.forEachIndexed { i, a -> s.setObject(i + 1, a) }
        s.executeQuery().use { r -> val f = De(r); buildList { while (r.next()) add(fila(f)) } }
    }
    override fun <T> transaccion(bloque: () -> T): T {
        ejecutar("SAVEPOINT t")
        try { return bloque().also { ejecutar("RELEASE t") } } catch (e: Exception) { ejecutar("ROLLBACK TO t"); ejecutar("RELEASE t"); throw e }
    }
    override fun close() = c.close()
    private class De(val r: ResultSet) : Fila {
        override fun largo(i: Int) = r.getLong(i + 1)
        override fun real(i: Int) = r.getDouble(i + 1)
        override fun texto(i: Int): String? = r.getString(i + 1)
        override fun nulo(i: Int) = r.getObject(i + 1) == null
    }
}

class RegistroTest {
    @get:Rule val carpeta = TemporaryFolder()
    private val archivo by lazy { File(carpeta.root, "r.db") }
    private var db: SqlDePc? = null
    private fun abrirBase(): Registro { db?.close(); return Registro(SqlDePc(archivo).also { db = it }) }
    @After fun cerrar() { db?.close() }

    // 2026-12-19 12:00 en Guatemala
    private val t0 = 1_797_703_200_000L
    private var hora = t0
    private var crono = 1_000_000L
    private fun grabador(r: Registro) = Grabador(r, Reloj({ crono }, { hora }), { crono }).also { it.iniciar() }
    private fun pasa(ms: Long) { crono += ms; hora += ms }

    /** [n] puntos de 25 m cada 2 s, con un tic cada 5 puntos. */
    private fun Grabador.andar(n: Int, desde: Int = 0, rpm: Int? = 2000) {
        for (i in desde until desde + n) {
            pasa(2000)
            gps(Muestra(crono, 14.6 + i * 25 / 111_195.0, -90.5, 8.0, 12.5), hora, null)
            if (i % 5 == 4) tic(rpm, if (rpm == null) null else 500)
        }
    }

    private fun rechazado(que: String, b: () -> Unit) {
        try { b() } catch (e: SQLException) { assertTrue("$que: ${e.message}", e.message!!.contains("registro protegido")); return }
        fail("se dejó: $que")
    }

    @Test
    fun `viaje normal con kilometros, horas y cierre`() {
        val r = abrirBase()
        val g = grabador(r)
        repeat(60) { pasa(5000); g.tic(null, null) }
        assertTrue("el radio encendido no es un viaje", r.vacio())
        g.andar(400)
        val v = r.viaje(g.viaje!!)!!
        assertNull(v.finMs)
        assertEquals(399 * 25.0, v.distM, 60.0)
        assertEquals(800_000.0, v.medidoMs.toDouble(), 20_000.0)
        assertEquals(0, v.estimadoMs)
        assertEquals("el que está en curso ya cuenta en el total", v.distM, r.total().distM, 0.01)
        val fin = r.ultimaActividad(v.id)
        var cerro = false
        repeat(62) { pasa(5000); cerro = cerro || g.tic(0, 500) }
        assertTrue(cerro)
        val c = r.viajes().single()
        assertEquals("termina con la última actividad, no al cerrarse", fin, c.finMs)
        assertEquals(v.distM, c.distM, 0.01)
        assertEquals(45.0, c.velMaxKmh!!, 0.1)
        assertFalse(c.recuperado)
        assertEquals(c.distM, r.total().distM, 0.01)
        assertEquals(c.medidoMs, r.total().medidoMs)
        assertEquals("2026-12-19", r.porDia().single().clave)
        assertEquals("2026-12", r.porMes().single().clave)
        assertEquals(c.distM, r.hoy(hora)!!.distM, 0.01)
    }

    @Test
    fun `sin OBD las horas van como estimadas`() {
        val r = abrirBase()
        grabador(r).andar(100, rpm = null)
        val s = r.total()
        assertEquals(0, s.medidoMs)
        assertEquals(200_000.0, s.estimadoMs.toDouble(), 20_000.0)
    }

    @Test
    fun `huecos entre RPM validas no parten el viaje ni pierden ni inventan horas`() {
        val r = abrirBase()
        val g = grabador(r)
        var rpm: Int? = null; var rpmEn = 0L
        fun tics(n: Int) = repeat(n) { pasa(5000); g.tic(rpm, if (rpm == null) null else crono - rpmEn) }
        fun llega(v: Int) { rpm = v; rpmEn = crono + 4_900 }
        // 30 min en marcha minima con una RPM buena cada 40 s.
        repeat(45) { llega(800); tics(8) }
        llega(800); tics(1)
        assertEquals(1_805_000.0, r.total().medidoMs.toDouble(), 5_000.0)
        assertEquals(0, r.total().estimadoMs)
        // Se apaga con la llave: lo que quedo en duda no se cuenta.
        val antes = r.total().medidoMs
        tics(80)
        assertNull("sin saber si se apagó, espera más", r.viajes().single().finMs)
        tics(120)
        assertTrue(r.total().medidoMs - antes <= 10_000)
        assertEquals(1, r.viajes().size)
        assertNotNull(r.viajes().single().finMs)
    }

    @Test
    fun `si el OBD no vuelve y el carro anda, el hueco queda como estimado`() {
        val r = abrirBase()
        val g = grabador(r)
        val t = crono
        for (i in 0 until 150) {
            pasa(2000)
            g.gps(Muestra(crono, 14.6 + i * 25 / 111_195.0, -90.5, 8.0, 12.5), hora, null)
            if (i % 5 == 4) g.tic(2000, crono - t)   // una sola RPM, al arrancar
        }
        val s = r.total()
        assertTrue("${s.medidoMs}", s.medidoMs <= 10_000)
        assertEquals(290_000.0, s.estimadoMs.toDouble(), 15_000.0)
    }

    @Test
    fun `corte de corriente corto sigue el mismo viaje`() {
        var g = grabador(abrirBase())
        g.andar(100)
        val v = g.viaje!!
        // El radio se apaga de golpe: nadie cierra nada. Vuelve a los 40 s, 500 m adelante.
        pasa(40_000); crono = 20_000
        val r = abrirBase()
        g = grabador(r)
        assertEquals(v, g.viaje)
        g.andar(100, desde = 120)
        assertEquals("el hueco cuenta en línea recta", 219 * 25.0, r.viaje(v)!!.distM, 60.0)
        assertEquals(1, r.viajes().size)
    }

    @Test
    fun `corte largo cierra el viaje donde quedo`() {
        val g = grabador(abrirBase())
        g.andar(100)
        val v = g.viaje!!
        val ultimo = hora
        pasa(3 * 3_600_000); crono = 20_000
        val r = abrirBase()
        assertNull(grabador(r).viaje)
        val c = r.viaje(v)!!
        assertTrue(c.recuperado)
        assertEquals(ultimo, c.finMs)
        assertEquals(99 * 25.0, c.distM, 60.0)
        assertTrue(c.medidoMs in 150_000..210_000)
    }

    @Test
    fun `con la hora del radio mala, el GPS la corrige y los viajes no se mezclan`() {
        var g = grabador(abrirBase())
        g.andar(100)
        val viejo = g.viaje!!
        // Dos horas despues enciende creyendo que paso un minuto.
        val real = hora + 2 * 3_600_000
        pasa(60_000); crono = 20_000
        val r = abrirBase()
        g = grabador(r)
        assertEquals(viejo, g.viaje)
        repeat(4) { pasa(5000); g.tic(900, 100) }
        g.gps(Muestra(crono, 14.7, -90.5, 8.0, 0.0), real, null)
        val nuevo = g.viaje!!
        assertNotEquals(viejo, nuevo)
        assertTrue(r.viaje(viejo)!!.finMs!! < t0 + 300_000)
        assertEquals(real - 20_000, r.viaje(nuevo)!!.inicioMs)
        assertEquals(20_000, r.viaje(nuevo)!!.medidoMs)
    }

    @Test
    fun `un viaje que cruza la medianoche se reparte entre los dos dias`() {
        hora = t0 + 12 * 3_600_000 - 100_000   // 23:58:20
        val r = abrirBase()
        grabador(r).andar(100)
        assertEquals(listOf("2026-12-20", "2026-12-19"), r.porDia().map { it.clave })
        assertEquals(1, r.porMes().single().viajes)
    }

    @Test
    fun `nada se borra ni se cambia`() {
        val r = abrirBase()
        val g = grabador(r)
        g.andar(50)
        val v = g.viaje!!
        r.cargar("u1", hora, true, 10_000, 3_500, null)
        val d = db!!
        val tablas = listOf("viajes", "puntos", "latidos", "gasolina", "meta")
        fun borrar() = tablas.forEach { t -> rechazado("DELETE $t") { d.ejecutar("DELETE FROM $t") } }
        borrar()
        r.cerrar(v, false)
        borrar()
        rechazado("DELETE viaje_dias") { d.ejecutar("DELETE FROM viaje_dias") }
        rechazado("UPDATE viaje cerrado") { d.ejecutar("UPDATE viajes SET dist_m=0") }
        rechazado("reabrir") { d.ejecutar("UPDATE viajes SET fin_ms=NULL") }
        rechazado("UPDATE punto") { d.ejecutar("UPDATE puntos SET lat=0") }
        rechazado("UPDATE latido") { d.ejecutar("UPDATE latidos SET dt_ms=0") }
        rechazado("UPDATE gasolina") { d.ejecutar("UPDATE gasolina SET precio_cent=1") }
        rechazado("UPDATE día") { d.ejecutar("UPDATE viaje_dias SET dist_m=0") }
        rechazado("punto en viaje cerrado") { r.punto(v, Punto(hora, 1.0, 1.0, 1.0, null), 1.0) }
        rechazado("REPLACE viaje") { d.ejecutar("INSERT OR REPLACE INTO viajes(id,uuid,inicio_ms,hora_ok) VALUES($v,'x',1,1)") }
        rechazado("REPLACE gasolina") { d.ejecutar("INSERT OR REPLACE INTO gasolina(uuid,t_ms,hora_ok,galones_mil,precio_cent,total_cent) VALUES('u1',1,1,1,1,1)") }
        assertEquals(1, r.viajes().size)
        assertEquals(1, r.cargas().size)
    }

    @Test
    fun `el codigo no contiene ninguna orden de borrar el registro`() {
        val prohibido = Regex("DELETE FROM|DROP |OR REPLACE|CONFLICT_REPLACE|deleteDatabase|\\.delete\\(\"", RegexOption.IGNORE_CASE)
        File("src/main/kotlin").walk().filter { it.extension == "kt" }.forEach { f ->
            f.readLines().filterNot { it.trim().startsWith("*") || it.trim().startsWith("/*") || it.trim().startsWith("//") }
                .forEach { assertFalse("${f.name}: $it", prohibido.containsMatchIn(it)) }
        }
    }

    @Test
    fun `gasolina con total, ultimo precio y ubicacion opcional`() {
        val r = abrirBase()
        assertNull(r.ultimoPrecioCent())
        r.cargar("a", t0, true, 8_255, 3_199, Ubicacion(14.6, -90.5, 12.0, 4000))
        r.cargar("b", t0 + 1, true, 5_000, 3_250, null)
        assertEquals(3_250L, r.ultimoPrecioCent())
        val (b, a) = r.cargas()
        assertNull(b.ubicacion)
        assertEquals(16_250L, b.totalCent)
        assertEquals("8.255 × 31.99 = 264.077", 26_408L, a.totalCent)
        assertEquals(Ubicacion(14.6, -90.5, 12.0, 4000), a.ubicacion)
        try { r.cargar("a", t0, true, 1, 1, null); fail("doble toque guardado dos veces") } catch (_: SQLException) { }
    }

    @Test
    fun `lo tecleado se valida`() {
        assertEquals(10_500L, Entradas.galones("10.5"))
        assertEquals(8_255L, Entradas.galones("8.255"))
        for (m in listOf("", "0", "0.", "31", "999", ".", "-1", "a")) assertNull(m, Entradas.galones(m))
        assertEquals(3_199L, Entradas.precio("31.99"))
        assertNull(Entradas.precio("0.5")); assertNull(Entradas.precio("201"))
        var t = ""
        "0.123456".forEach { t = Entradas.teclear(t, it, 3) }
        assertEquals("0.123", t)
        assertEquals("0.12", Entradas.teclear(t, '⌫', 3))
    }

    @Test
    fun `la copia se recupera en una instalacion nueva, sin duplicar`() {
        val r = abrirBase()
        val g = grabador(r)
        g.andar(100); r.cerrar(g.viaje!!, false)
        r.cargar("a", hora, true, 8_255, 3_199, null)
        pasa(3_600_000); grabador(r).andar(50)   // y uno que quedo abierto
        val antes = r.viajes(); val total = r.total(); val id = r.instalacion()
        db!!.close(); db = null
        val copia = File(carpeta.root, "copia.db"); archivo.renameTo(copia)

        val nuevo = abrirBase()
        assertNotEquals(id, nuevo.instalacion())
        assertEquals(2 to 1, nuevo.importar(copia.path))
        assertEquals("otra vez no agrega nada", 0 to 0, nuevo.importar(copia.path))
        assertEquals(antes.map { it.inicioMs }, nuevo.viajes().map { it.inicioMs })
        assertNotNull(nuevo.viajes()[0].finMs); assertTrue(nuevo.viajes()[0].recuperado)
        assertEquals(total.distM, nuevo.total().distM, 0.01)
        assertEquals(total.medidoMs, nuevo.total().medidoMs)
        assertEquals(100, nuevo.puntos(nuevo.viajes()[1].id).size)
        rechazado("borrar lo recuperado") { db!!.ejecutar("DELETE FROM viajes") }
    }

    private fun estimada(uuid: String, t: Long, antes: Double = 20.0, despues: Double = 70.0, precio: Long? = 3_000, alMenos: Boolean = false) =
        Estimada(uuid, t, true, antes, despues, ((despues - antes) * 108).toLong(), precio, alMenos, Ubicacion(14.6, -90.5, 8.0, 0))

    @Test
    fun `confirmar una estimada no la cuenta dos veces`() {
        val r = abrirBase()
        r.estimar(estimada("e1", t0, precio = null))
        assertNull("sin precio anterior queda sin precio, no en Q0", r.pendientes().single().totalCent)
        assertEquals(70.0, r.ultimoNivel()!!, 0.0)
        rechazado("precio cero") { try { r.estimar(estimada("e0", t0, precio = 0)) } catch (e: SQLException) { throw SQLException("registro protegido " + e.message) } }

        assertEquals("e1", r.porConfirmar(t0 + 3_600_000)?.uuid)
        assertNull("horas después ya es otra carga", r.porConfirmar(t0 + 13 * 3_600_000))
        r.cargar("g1", t0 + 3_600_000, true, 5_600, 3_100, null)
        r.enlazar("e1", "g1")
        assertTrue(r.pendientes().isEmpty())
        assertEquals(5_400, r.cargas().single().estimada!!.galonesMil)
        assertEquals(5_600, r.cargas().single().galonesMil)
        rechazado("enlazar otra vez") { r.enlazar("e1", "g2") }

        // La que no era carga deja de contar, pero sigue escrita.
        r.estimar(estimada("e2", t0 + 90_000_000)); r.enlazar("e2", null)
        assertTrue(r.pendientes().isEmpty())
        for (t in listOf("cargas_estimadas", "enlaces_carga", "niveles")) rechazado("borrar $t") { db!!.ejecutar("DELETE FROM $t") }
        rechazado("cambiar") { db!!.ejecutar("UPDATE cargas_estimadas SET galones_mil=1") }
        rechazado("pisar") { db!!.ejecutar("INSERT OR REPLACE INTO enlaces_carga VALUES('e1','otra')") }
    }

    @Test
    fun `si ya la habia tecleado, la estimada nace enlazada`() {
        val r = abrirBase()
        r.cargar("vieja", t0 - 5 * 3_600_000, true, 5_000, 3_000, null)
        r.cargar("g", t0 - 600_000, true, 5_000, 3_000, null)
        r.estimar(estimada("e", t0))
        assertTrue(r.pendientes().isEmpty())
        assertEquals(listOf("e", null), r.cargas().map { it.estimada?.uuid })
    }

    @Test
    fun `calibracion, rendimiento y gasto por viaje`() {
        val r = abrirBase()
        val h = 3_600_000L
        r.nivel(t0 - h, 20.0)
        r.estimar(estimada("e1", t0)); r.cargar("g1", t0 + 1000, true, 6_000, 3_000, null); r.enlazar("e1", "g1")
        hora = t0 + h
        val g = grabador(r); g.andar(1600); r.cerrar(g.viaje!!, false)           // 40 km
        r.nivel(hora + 1, 50.0)
        pasa(h)
        r.estimar(estimada("e2", hora, 50.0, 70.0)); r.cargar("g2", hora + 1000, true, 2_400, 3_000, null); r.enlazar("e2", "g2")
        // 8.4 galones entre 70 puntos.
        val c = Gasolina.calibrar(r.cargas(), 10.8)
        assertEquals(2, c.cargas); assertEquals(0.12, c.galPorPunto, 1e-9)
        assertEquals(40 / 2.4, Gasolina.kmPorGalon(r.cargas(), r.pendientes(), c.galPorPunto, r::metros)!!, 0.2)
        assertEquals("el nivel bajó después de cerrar", 0.0, r.puntosGastados(r.viajes().single())!!, 0.0)
        // Una al menos, y un dedazo, no calibran.
        r.estimar(estimada("e3", hora + h, 60.0, 99.0, alMenos = true)); r.cargar("g3", hora + h + 1, true, 3_000, 3_000, null); r.enlazar("e3", "g3")
        r.estimar(estimada("e4", hora + 2 * h, 20.0, 70.0)); r.cargar("g4", hora + 2 * h + 1, true, 25_000, 3_000, null); r.enlazar("e4", "g4")
        assertEquals(2, Gasolina.calibrar(r.cargas(), 10.8).cargas)
    }

    @Test
    fun `un viaje con carga adentro no sale negativo`() {
        val r = abrirBase()
        r.nivel(t0 - 1, 40.0)
        val g = grabador(r); g.andar(100)
        r.nivel(hora, 30.0)
        r.estimar(estimada("e", hora + 1, 30.0, 80.0))
        pasa(60_000); g.andar(100, 100); r.nivel(hora, 78.0)
        assertEquals(12.0, r.puntosGastados(r.viaje(g.viaje!!)!!)!!, 1e-9)
        r.cargar("suelta", hora, true, 1_000, 3_000, null)
        assertNull("una carga que el nivel no vio", r.puntosGastados(r.viaje(g.viaje!!)!!))
    }

    @Test
    fun `gasto de cada viaje, en galones y quetzales`() {
        val r = abrirBase()
        val g = grabador(r); g.andar(400)                                  // 10 km
        val id = g.viaje!!; r.cerrar(id, false); val v = r.viaje(id)!!
        val km = v.distM / 1000
        fun gasto(precio: Long?) = Gasolina.gasto(r, v, Gasolina.resumen(r, 10.8), precio)
        assertNull("sin datos no se inventa", gasto(3_000))
        // El motor contesto en la mitad del camino: se completa al camino entero.
        r.consumo(v.finMs!! + 5_000, 0.15, v.distM / 2)
        val a = gasto(3_000)!!
        assertEquals(0.30, a.gal, 1e-6); assertEquals(900L, a.cent); assertEquals("según el motor", a.como); assertEquals(km / 0.30, a.kmPorGalon!!, 1e-6)
        // Lo gastado detenido se suma tal cual, sin estirarlo al camino que faltó.
        r.consumo(v.finMs!! + 6_000, 0.06, 0.0)
        val d = gasto(3_000)!!
        assertEquals(0.36, d.gal, 1e-6); assertEquals(0.06, d.detenidoGal!!, 1e-9); assertEquals(180L, d.detenidoCent)
        assertNull("sin precio no se pone Q0", gasto(null)!!.cent)
        // El precio es el de la carga anterior al viaje, no el de una posterior.
        r.cargar("despues", v.finMs!! + 3_600_000, true, 5_000, 4_000, null)
        assertEquals(1_440L, gasto(3_000)!!.cent)
        r.cargar("antes", v.inicioMs - 1, true, 5_000, 3_500, null)
        assertEquals(1_260L, gasto(3_000)!!.cent)
        // Otro viaje sin datos del motor sale por el promedio.
        pasa(1_800_000); r.consumo(hora, 0.2, 7_000.0)      // ya junto 5 km de consumo
        pasa(3_600_000); val h = grabador(r); h.andar(400); r.cerrar(h.viaje!!, false)
        assertEquals("según tu promedio", Gasolina.gasto(r, r.viaje(h.viaje!!)!!, Gasolina.resumen(r, 10.8), null)!!.como)
    }

    @Test
    fun `lo del escaner y la gasolina automatica tambien se recupera de la copia`() {
        val r = abrirBase()
        r.cargar("otra", t0 - 9 * 3_600_000, true, 5_000, 3_000, null)
        r.cargar("g", t0, true, 5_000, 3_000, null); r.estimar(estimada("e", t0 + 1)); r.estimar(estimada("p", t0 + 90_000_000))
        r.escanear(Escaneo(t0, true, "Borrado", "Borrados", "P0497"))
        rechazado("borrar un escaneo") { db!!.ejecutar("DELETE FROM escaneos") }
        rechazado("cambiar un escaneo") { db!!.ejecutar("UPDATE escaneos SET detalle=''") }
        db!!.close(); db = null
        val copia = File(carpeta.root, "copia.db"); archivo.renameTo(copia)
        val n = abrirBase()
        n.cargar("propia", t0 - 1, true, 1_000, 3_000, null)   // corre los id
        repeat(2) { n.importar(copia.path) }
        assertEquals("e", n.cargas().single { it.estimada != null }.estimada!!.uuid)
        assertEquals("p", n.pendientes().single().uuid)
        assertEquals("P0497", n.escaneos().single().detalle)
    }

    /** Base escrita por la 1.0.3 de verdad, en el emulador. */
    private fun de103(a: File) = javaClass.getResourceAsStream("/registro-1.0.3.db")!!.use { e -> a.outputStream().use { e.copyTo(it) } }

    @Test
    fun `la base de la 1 0 3 pasa a la nueva sin perder el viaje`() {
        de103(archivo)
        fun foto(q: Sql) = listOf("viajes", "puntos", "latidos", "viaje_dias", "gasolina", "meta").associateWith { t ->
            val cols = q.leer("SELECT name FROM pragma_table_info('$t')") { it.texto(0)!! }
            q.leer("SELECT ${cols.joinToString("||'|'||") { "coalesce($it,'-')" }} FROM $t ORDER BY rowid") { it.texto(0) }
        }
        fun esquema(q: Sql) = q.leer("SELECT type||name||coalesce(sql,'') FROM sqlite_master WHERE name<>'android_metadata' ORDER BY type, name") { it.texto(0) }
        val vieja = DriverManager.getConnection("jdbc:sqlite:${archivo.path}").use { c ->
            c.createStatement().use { s -> s.executeQuery("PRAGMA user_version").use { it.next(); assertEquals(1, it.getInt(1)) } }
            c.createStatement().use { s -> s.executeQuery("SELECT (SELECT count(*) FROM puntos)||','||(SELECT count(*) FROM gasolina)").use { it.next(); it.getString(1) } }
        }
        val r = abrirBase()
        assertEquals(vieja, "${r.viajes().sumOf { r.puntos(it.id).size }},${r.cargas().size}")
        assertTrue(r.total().distM > 500 && r.cargas().isNotEmpty())
        val luego = foto(db!!)

        // Migrada o recien hecha, el mismo esquema.
        val nueva = SqlDePc(File(carpeta.root, "n.db"))
        assertEquals(esquema(nueva), esquema(db!!))
        nueva.close()

        // Y la copia vieja que esta en la tarjeta se puede recuperar.
        val copia = File(carpeta.root, "copia.db"); de103(copia)
        assertEquals("ya está todo", 0 to 0, r.importar(copia.path))
        assertEquals(luego, foto(db!!))
        rechazado("borrar lo viejo") { db!!.ejecutar("DELETE FROM viajes") }
        r.estimar(estimada("e", t0)); assertEquals(1, r.pendientes().size)
    }
}
