package com.nonosky.fitdash.obd

import com.nonosky.fitdash.obd.Dtc.Tipo.ALMACENADOS
import com.nonosky.fitdash.obd.Dtc.Tipo.PENDIENTES
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** Respuestas tipicas de los clones del ELM327, buenas y malas. */
class ObdTest {

    @Test
    fun `rpm con toda la basura que ponen los clones`() {
        for (r in listOf(
            "410C1AF8\r\r", "41 0C 1A F8 \r\r", "010C\r41 0C 1A F8\r\r", "010C410C1AF8\r",
            "SEARCHING...\r41 0C 1A F8\r\r", "BUS INIT: ...OK\r410C1AF8\r\r", "SEARCHING...410C1AF8\r",
        )) assertEquals(r, 1726.0, Pids.leer(r, Pids.RPM)!!, 0.0)
        for (r in listOf(null, "", "NO DATA\r", "?\r", "STOPPED\r", "UNABLE TO CONNECT\r", "BUS INIT: ...ERROR\r", "410C1A\r", "410D32\r"))
            assertNull("$r", Pids.leer(r, Pids.RPM))
    }

    @Test
    fun `formulas de la norma`() {
        fun v(pid: Int, r: String) = Pids.SENSORES.first { it.pid == pid }.let { x -> x.valor(Pids.tramas(r, pid, x.bytes).first())!! }
        assertEquals(83.0, v(0x05, "41057B"), 0.0)
        assertEquals(-40.0, v(0x05, "410500"), 0.0)
        assertEquals(0.0, v(0x06, "410680"), 0.0)
        assertEquals(10.0, v(0x0E, "410E94"), 0.0)
        assertEquals(14.2, v(0x42, "41423778"), 0.001)
        assertEquals(12.4, Pids.voltajeAdaptador("12.4V\r")!!, 0.0)
        assertNull(Pids.voltajeAdaptador("?\r"))
    }

    @Test
    fun `los PIDs los dice el carro`() {
        val s = Pids.soportados("SEARCHING...\r4100BE3EA813\r")!!
        assertTrue(0x0C in s && 0x0D in s && 0x05 in s && 0x20 in s)
        assertTrue(0x02 !in s && 0x10 !in s)
        // Dos modulos: vale lo que tenga cualquiera.
        assertEquals(setOf(0x01, 0x20), Pids.soportados("410080000000\r410000000001\r"))
        assertNull(Pids.soportados("UNABLE TO CONNECT\r"))
        assertNull("media máscara no es una máscara", Pids.soportados("4100BE3E\r"))
    }

    @Test
    fun `codigos en linea K`() {
        assertEquals(listOf("P0301", "P0171"), Dtc.leer("43 03 01 01 71 00 00\r\r", ALMACENADOS, false))
        assertEquals(listOf("P0301", "P0171", "P0420", "P0135"), Dtc.leer("43030101710420\r43013500000000\r\r", ALMACENADOS, false))
        // P0143 lleva un 43 adentro: no es otro encabezado.
        assertEquals(listOf("P0143"), Dtc.leer("43014300000000\r", ALMACENADOS, false))
        assertEquals(listOf("P1457"), Dtc.leer("BUS INIT: OK\r47145700000000\r", PENDIENTES, false))
        assertEquals(emptyList<String>(), Dtc.leer("43000000000000\r", ALMACENADOS, false))
    }

    @Test
    fun `codigos en CAN`() {
        assertEquals(listOf("P0301", "U0100"), Dtc.leer("43020301C100\r\r", ALMACENADOS, true))
        assertEquals(emptyList<String>(), Dtc.leer("4300\r", ALMACENADOS, true))
        assertEquals(listOf("P0301", "P0302", "P0303", "P0304"), Dtc.leer("00A\r0:430403010302\r1:03030304000000\r\r", ALMACENADOS, true))
        assertNull("falta un trozo", Dtc.leer("00A\r0:430403010302\r\r", ALMACENADOS, true))
    }

    @Test
    fun `callarse no es estar sano`() {
        for (r in listOf(null, "", "NO DATA\r", "?\r", "SEARCHING...\r", "BUS INIT: ...ERROR\r", "7F0311\r", "03\r"))
            for (can in listOf(true, false, null)) assertNull("$r", Dtc.leer(r, ALMACENADOS, can))
    }

    /** Un clon con guion: contesta segun la orden; null = se queda callado. */
    private class Clon(val contesta: (String) -> String?) : ObdTransport {
        val ordenes = mutableListOf<String>()
        private var pendiente: String? = null
        override fun conectar() = Unit
        override fun close() = Unit
        override fun vaciar() { pendiente = null }
        override fun escribir(texto: String) {
            if (texto == " ") { pendiente = "STOPPED\r"; return }
            ordenes += texto.trim()
            pendiente = contesta(texto.trim())
        }
        override fun leer(plazoMs: Long) = pendiente.also { pendiente = null }
    }

    @Test
    fun `aguanta un clon que rechaza ordenes y encuentra la linea K`() {
        var protocolo = ""
        val c = Clon { o ->
            when {
                o == "ATZ" -> "\u0000ELM327 v2.1\r"
                o.startsWith("ATSP") -> { protocolo = o.drop(4); "OK\r" }
                o == "ATAT1" || o == "ATS0" -> "?\r"
                // Su busqueda automatica se salta la linea K.
                o == "0100" -> if (protocolo == "3") "BUS INIT: ...OK\r4100BE3EA810\r" else "UNABLE TO CONNECT\r"
                else -> "OK\r"
            }
        }
        val s = SesionObd(c)
        s.iniciar()
        assertEquals('3', s.buscarCarro(null, completa = true))
        c.ordenes.clear()
        assertEquals("la próxima vez va directo", '3', s.buscarCarro('3', completa = false))
        assertEquals(listOf("ATSP3", "0100"), c.ordenes)
        assertNull(s.buscarCarro('6', completa = false))
    }

    @Test
    fun `la busqueda automatica dice que protocolo encontro`() {
        val s = SesionObd(Clon { o -> when (o) { "0100" -> "SEARCHING...\r4100BE3EA813\r"; "ATDPN" -> "A5\r"; else -> "OK\r" } })
        assertEquals('5', s.buscarCarro(null, completa = true))
    }

    @Test(expected = IOException::class)
    fun `un adaptador mudo es un error de enlace`() = SesionObd(Clon { null }).iniciar()

    @Test
    fun `tras una respuesta a medias no se desfasa`() {
        var veces = 0
        val s = SesionObd(Clon { if (veces++ == 0) null else "410C1AF8\r" })
        assertNull(s.leer(Pids.RPM))
        assertEquals(1726.0, s.leer(Pids.RPM)!!, 0.0)
    }

    @Test
    fun `el relleno de una trama CAN no son codigos`() {
        assertEquals(emptyList<String>(), Dtc.leer("43005555555555\r\r", ALMACENADOS, true))
        assertEquals(listOf("P0301"), Dtc.leer("43010301555555\r\r", ALMACENADOS, true))
        assertNull("dice 3 y no caben", Dtc.leer("43030301030255\r\r", ALMACENADOS, true))
        assertNull("sin protocolo no se adivina", Dtc.leer("43005555555555\r\r", ALMACENADOS, null))
        assertNull("trozos salteados", Dtc.leer("00A\r0:430403010302\r2:03030304555555\r\r", ALMACENADOS, true))
    }

    @Test
    fun `lectura completa de codigos`() {
        fun lee(estado: String, tres: String, siete: String): LecturaDtc {
            val s = SesionObd(Clon { o -> when (o) { "0100" -> "4100BE3EA813\r"; "0101" -> estado; "03" -> tres; "07" -> siete; else -> "OK\r" } })
            s.buscarCarro('3', completa = false)
            return s.codigos()
        }
        assertEquals(LecturaDtc(listOf("P0420"), listOf("P0301"), true, 1), lee("410181076504\r", "43042000000000\r", "47030100000000\r"))
        // Ni con cero codigos en el 0101 un NO DATA se vuelve "sin codigos".
        assertEquals(LecturaDtc(null, null, false, 0), lee("410100076504\r", "NO DATA\r", "CAN ERROR\r"))
    }

    /**
     * El adaptador del Fit, segun su traza: CAN de 29 bits, contesta el modulo
     * 0E con relleno 55, y pierde [pierde] de cada 100 (NO DATA o CAN ERROR).
     */
    private class ClonPerdedor(semilla: Long, val pierde: Int, val buscando: Int = pierde, val codigos: Map<String, String> = emptyMap()) : ObdTransport {
        private val azar = java.util.Random(semilla)
        private var pendiente: String? = null
        private var can = true; private var busca = false
        /** Reloj de mentira: una orden AT 40 ms, una pregunta 130, y 450 si busca el protocolo. */
        var ms = 0L
        val ordenes = mutableListOf<String>()
        override fun conectar() = Unit
        override fun close() = Unit
        override fun vaciar() { pendiente = null }
        override fun leer(plazoMs: Long) = pendiente.also { pendiente = null }
        override fun escribir(texto: String) {
            val o = texto.trim(); ordenes += o
            pendiente = when {
                o == "ATDPN" -> "A7\r\r"
                o.startsWith("ATTP") -> { can = true; busca = true; "OK\r\r" }
                o.startsWith("ATSP") -> { can = o.last() in "07"; busca = false; "OK\r\r" }
                o.startsWith("AT") -> "OK\r\r"
                !can -> "BUS INIT: ...ERROR\r\r"
                azar.nextInt(100) < (if (busca) buscando else pierde) -> if (azar.nextInt(4) == 0) "CAN ERROR\r\r" else "NO DATA\r\r"
                else -> (codigos[o] ?: mapOf("0100" to "4100BE3EA813", "0120" to "412080000000", "010C" to "410C1AF8555555", "010D" to "410D2855555555")[o.take(4)] ?: "41${o.substring(2, 4)}5B55555555") + "\r\r"
            }
            ms += if (o.startsWith("AT")) 40 else if (busca) 450 else 130
            busca = busca && o.startsWith("AT")
        }
    }

    @Test
    fun `con 85 por ciento de perdidas sigue leyendo y no se inventa nada`() {
        var encontro = 0; var rpm = 0
        for (semilla in 1L..100L) {
            val s = SesionObd(ClonPerdedor(semilla, 85))
            if (s.buscarCarro('7', completa = false, auto = true) == '7') encontro++
            repeat(10) { s.leer(Pids.RPM, 6)?.let { assertEquals(1726.0, it, 0.0); rpm++ } }
        }
        assertTrue("$encontro de 100", encontro >= 85)
        // Seis intentos al 15 % aciertan el 62 %.
        assertTrue("$rpm de 1000", rpm in 560..690)
    }

    @Test
    fun `con perdidas los codigos salen bien o no salen`() {
        var bien = 0; var nada = 0
        for (semilla in 1L..200L) {
            val c = ClonPerdedor(semilla, 85, codigos = mapOf("0101" to "41018107650455", "03" to "43010301555555", "07" to "47005555555555"))
            val s = SesionObd(c)
            while (s.buscarCarro('7', completa = false) == null) Unit
            val l = s.codigos()
            assertTrue("${l.almacenados}", l.almacenados == null || l.almacenados == listOf("P0301"))
            assertTrue("${l.pendientes}", l.pendientes == null || l.pendientes == emptyList<String>())
            if (l.almacenados != null) bien++ else nada++
        }
        assertTrue("$bien bien, $nada sin leer", bien >= 190)
        val sordo = SesionObd(ClonPerdedor(1, 100)).codigos()
        assertEquals(LecturaDtc(null, null, null, null), sordo)
    }

    @Test
    fun `gana la forma que da mas respuestas por segundo, no la que menos pierde`() {
        fun modo(pierde: Int, buscando: Int): SesionObd.Modo? {
            val c = ClonPerdedor(5, pierde, buscando)
            val s = SesionObd(c, crono = { c.ms })
            s.buscarCarro('7', completa = true)
            return s.elegirModo(null)
        }
        // Buscar el protocolo en cada pregunta tarda el triple: vale la pena solo si lo otro pierde mucho.
        assertEquals(SesionObd.Modo.BUSCAR, modo(95, 0))
        assertTrue(modo(40, 0) != SesionObd.Modo.BUSCAR)
        assertEquals(SesionObd.Modo.ACTUAL, modo(0, 0))
    }

    // ------------------------------------------------ escaner

    /** Un carro con fallas: [borra] = de verdad borra; [responde] = lo que se oye al mandar el 04. */
    private class Carro(var rpm: Int = 0, val borra: Boolean = true, val responde: String? = "44\r", val sordo: Set<String> = emptySet(), val cae: Boolean = false, val soloBuscando: Boolean = false) : ObdTransport {
        var fallas = true; val ordenes = mutableListOf<String>()
        private var pendiente: String? = null
        override fun conectar() = Unit
        override fun close() = Unit
        override fun vaciar() { pendiente = null }
        override fun leer(plazoMs: Long) = pendiente.also { pendiente = null }
        override fun escribir(texto: String) {
            val o = texto.trim(); if (o.isEmpty()) { pendiente = "STOPPED\r"; return }
            ordenes += o
            pendiente = when {
                o.startsWith("AT") -> "OK\r"
                soloBuscando && ordenes.getOrNull(ordenes.size - 2) != "ATTP0" && !o.startsWith("0100") -> "NO DATA\r"
                o.take(4) in sordo || o.take(2) in sordo -> "NO DATA\r"
                o.startsWith("0100") -> "4100BE3EA813\r"
                o.startsWith("010C") -> "410C%04X\r".format(rpm * 4)
                o.startsWith("0101") -> if (fallas) "410181076504\r" else "410100076504\r"
                o == "04" -> { if (borra) fallas = false; if (cae) throw IOException("se cayó"); responde }
                o.startsWith("03") -> if (fallas) "43010420555555\r" else "43005555555555\r"
                o.startsWith("07") -> "47005555555555\r"
                else -> "NO DATA\r"
            }
        }
        val borrados get() = ordenes.count { it == "04" }
    }

    private fun borrar(c: Carro, guardar: (String, Resultado) -> Unit = { _, _ -> }): Resultado {
        val s = SesionObd(c); s.buscarCarro('7', completa = false)
        return Escaner(s).borrar(guardar) {}
    }

    @Test
    fun `borrar guarda antes, manda una sola vez y comprueba`() {
        val c = Carro(); val pasos = mutableListOf<String>()
        val r = borrar(c) { que, x -> pasos += "$que: ${x.resumen} (${c.borrados})" }
        assertEquals("Borrados", r.resumen)
        assertEquals(listOf("Antes de borrar: 1 código (0)", "Borrado: Borrados (1)"), pasos)
        assertEquals(1, c.borrados)
    }

    @Test
    fun `si el adaptador solo oye buscando, el borrado tambien busca, y sale uno`() {
        val c = Carro(soloBuscando = true)
        val s = SesionObd(c); s.buscarCarro('7', completa = false)
        assertEquals(SesionObd.Modo.BUSCAR, s.elegirModo(null))
        assertEquals("Borrados", Escaner(s).borrar({ _, _ -> }) {}.resumen)
        assertEquals(1, c.borrados)
        assertEquals("ATTP0", c.ordenes[c.ordenes.indexOf("04") - 1])
    }

    @Test
    fun `si la respuesta se pierde, manda la lectura de despues`() {
        assertEquals("Borrados", borrar(Carro(responde = "NO DATA\r")).resumen)
        val no = Carro(borra = false, responde = "NO DATA\r")
        assertEquals("No se borraron", borrar(no).resumen)
        assertEquals("no se repite a ciegas", 1, no.borrados)
        assertEquals("No se borraron", borrar(Carro(borra = false, responde = "7F0422\r")).resumen)
        assertEquals("No se pudo confirmar", borrar(Carro(cae = true)).resumen)
    }

    @Test
    fun `no se borra si el motor anda, si no se sabe, o si no se pudo guardar`() {
        for (c in listOf(Carro(rpm = 800), Carro(sordo = setOf("010C")), Carro(sordo = setOf("03")), Carro(sordo = setOf("07")), Carro(sordo = setOf("0101")))) {
            assertEquals("No se borró", borrar(c).resumen)
            assertEquals(0, c.borrados)
        }
        val c = Carro()
        assertEquals("No se borró", borrar(c) { _, _ -> throw IOException("disco lleno") }.resumen)
        assertEquals(0, c.borrados)
    }

    @Test
    fun `monitores y medidas de emisiones`() {
        // Los que el Fit dijo: 0101 -> 81 07 65 04: EVAP falta.
        val m = Pruebas.monitores(intArrayOf(0x81, 0x07, 0x65, 0x04))
        assertEquals(listOf("Fallas de encendido", "Sistema de gasolina", "Componentes", "Catalizador", "Vapores (EVAP)", "Sensor de oxígeno", "Calentador del sensor"), m.map { it.nombre })
        assertEquals(listOf("Vapores (EVAP)"), m.filter { !it.lista }.map { it.nombre })
        val x = Pruebas.medidas("46" + "2181" + "20" + "0080" + "0000" + "0100" + "3B90" + "FE" + "FF00" + "FE00" + "FF80" + "A20B" + "24" + "000000000000")!!
        assertEquals(listOf(true, false, null), x.map { it.pasa }.let { listOf(it[0], Pruebas.medidas("46" + "218120010100000100")!![0].pasa, it[2]) })
        assertEquals("con signo", "-64.0 Pa", x[1].valor); assertEquals(true, x[1].pasa)
        assertEquals("0.500", x[0].valor)
        assertNull("cortado", Pruebas.medidas("46218120008000"))
        assertEquals("Prueba (C7/09)", Pruebas.nombre(0xC7, 9))
    }

    /** Contesta partido, como un CAN de verdad. */
    private fun partido(hex: String): String {
        val t = listOf(hex.take(12)) + hex.drop(12).chunked(14).map { it.padEnd(14, '5') }
        return "%03X\r".format(hex.length / 2) + t.withIndex().joinToString("\r") { (i, x) -> "%X:%s".format(i % 16, x) } + "\r"
    }

    @Test
    fun `pruebas y computadora con perdidas salen bien o no salen`() {
        fun hex(s: String) = s.map { "%02X".format(it.code) }.joinToString("")
        val vin = "JHMGE8H50AS000001"
        val dice = mapOf(
            "0101" to "41018107650455", "0141" to "41410007650455", "0600" to "46008000000155", "0620" to "46208000000055",
            "0601" to partido("46" + "01810B" + "0200" + "0100" + "0300"), "0621" to partido("46" + "218120" + "0180" + "0000" + "0100"),
            "0902" to partido("490201" + hex(vin)), "0904" to partido("490401" + hex("37805-RSH-A010") + "0000"), "0906" to "4906011234ABCD",
        )
        var vines = 0
        for (semilla in 1L..40L) {
            val s = SesionObd(ClonPerdedor(semilla, 80, codigos = dice)); while (s.buscarCarro('7', completa = false) == null) Unit
            val e = Escaner(s)
            val c = e.computadora()
            assertTrue(c.resumen, c.resumen == vin || c.resumen == "VIN sin leer"); if (c.resumen == vin) vines++
            val r = e.emisiones()
            r.lineas.filter { it.nombre.startsWith("Catalizador (21") }.forEach { assertTrue(it.valor, it.valor.startsWith("NO PASA: 1.500") || it.valor == "no contestó") }
        }
        assertTrue("$vines de 40", vines >= 36)
        // Le falta un trozo: no hay VIN.
        val cojo = partido("490201" + hex(vin)).split("\r").filterIndexed { i, _ -> i != 2 }.joinToString("\r")
        val s = SesionObd(ClonPerdedor(1, 0, codigos = dice + ("0902" to cojo))); s.buscarCarro('7', completa = false)
        assertEquals("VIN sin leer", Escaner(s).computadora().resumen)
    }

    @Test
    fun `los turnos no dejan a nadie sin preguntar y no gastan en los mudos`() {
        var t = 0L
        val turnos = Turnos { t }
        val p = Turnos.periodos(setOf(0x05, 0x0F, 0x2F, 0x34, 0x3C, 0x43, 0x49), setOf(0x0F, 0x34, 0x3C, 0x49, 0x2F), 0x49, false)
        val veces = HashMap<Int, Int>()
        repeat(400) { t += 600; turnos.siguiente(p)?.let { veces.merge(it, 1, Int::plus); turnos.anotar(it, it != 0x3C) } }
        assertTrue("$veces", p.keys.all { (veces[it] ?: 0) > 0 })
        assertTrue("$veces", veces[0x0C]!! > veces[0x0F]!! && veces[0x0C]!! > veces[0x3C]!!)
    }

    @Test
    fun `una orden rechazada descarta esa forma, y un buen adaptador no prueba mas`() {
        val ordenes = mutableListOf<String>()
        val s = SesionObd(Clon { o -> ordenes += o; when { o.startsWith("ATSPA") || o.startsWith("ATSH") -> "?\r"; o == "0100" -> "4100BE3EA813\r"; o == "010C" -> "410C1AF8\r"; o == "010D" -> "410D28\r"; else -> "OK\r" } })
        s.buscarCarro('7', completa = false)
        assertEquals(SesionObd.Modo.ACTUAL, s.elegirModo(null))
        assertTrue(ordenes.none { it.startsWith("ATSPA") || it.startsWith("ATSH") })
        assertEquals(SesionObd.Modo.ACTUAL, s.elegirModo(SesionObd.Modo.AUTO))
    }

    @Test
    fun `la traza calla cuando todo va bien y cuenta lo de antes de la falla`() {
        val log = mutableListOf<String>()
        var t = 0L
        val z = TrazaObd({ t }) { log += it }
        z.conexion()
        repeat(500) { z.anotar("010C", "410C1AF8\r\r", 60) }
        assertEquals("010C -> \"410C1AF8\\r\\r\" (60 ms)", log[1])
        assertEquals(161, log.size)
        z.anotar("010D", null, 1500)
        assertEquals("30 recordados y el motivo", 161 + 31, log.size)
        assertEquals("010D -> SIN TERMINAR (1500 ms)", log.last())
        repeat(1000) { z.anotar("010C", "NO DATA\r", 90); z.falla("sin datos") }
        assertEquals("una falla que no para no llena el log", 161 + 31 + 40, log.size)
        t = 30_000
        z.falla("sin datos")
        assertEquals(161 + 31 + 40 + 31, log.size)
    }
}
