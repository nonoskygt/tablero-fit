package com.nonosky.fitdash.obd

import java.io.IOException

/**
 * La conversacion con el ELM327, pensada para los clones azules.
 *
 * Mienten sobre su version y rechazan con `?` ordenes que dicen tener, asi que
 * ninguna respuesta de configuracion se exige. Lo unico que cuenta es si el
 * carro contesta al `0100`.
 */
class SesionObd(
    private val t: ObdTransport, private val traza: TrazaObd = TrazaObd {},
    private val crono: () -> Long = { System.nanoTime() / 1_000_000 },
) {

    /** La respuesta anterior no termino: hay que cortarla antes de preguntar. */
    private var colgada = false

    /** @return lo que contesto, o null si no termino en [plazoMs]. */
    fun enviar(orden: String, plazoMs: Long = PLAZO_MS): String? {
        if (colgada) {
            // Cualquier caracter interrumpe al ELM327; un espacio suelto no es orden.
            val t0 = crono()
            t.escribir(" ")
            traza.anotar("(cortar)", t.leer(500), ms(t0))
        }
        t.vaciar()
        val t0 = crono()
        t.escribir(orden + "\r")
        val r = t.leer(plazoMs)
        traza.anotar(orden, r, ms(t0))
        colgada = r == null
        return r
    }

    private fun ms(t0: Long) = crono() - t0

    /** Deja el adaptador en un estado conocido. @throws IOException si no da señales de vida. */
    fun iniciar() {
        val vive = enviar("ATZ", 5_000) != null || enviar("ATI", 2_000) != null
        if (!vive) throw IOException("el adaptador no contesta")
        // Sin eco, saltos, espacios ni encabezados; tiempos adaptativos.
        for (o in listOf("ATE0", "ATL0", "ATS0", "ATH0", "ATAT1")) enviar(o)
    }

    /** Cuantas preguntas al carro y cuantas con respuesta buena: la medida de lo que se pierde. */
    var preguntas = 0; private set
    var validas = 0; private set

    /** El motivo del ultimo "no" claro del carro (`7F`), o null si solo hubo silencio. */
    var rechazo: Int? = null; private set

    /**
     * Pregunta hasta que [leer] entienda la respuesta, con tope de [veces] y de
     * [maxMs]. Hay clones que pierden casi todas: un NO DATA o un CAN ERROR
     * sueltos no dicen nada del carro.
     */
    fun <T : Any> insistir(orden: String, veces: Int, plazoMs: Long = PLAZO_MS, maxMs: Long = 10_000, leer: (String?) -> T?): T? {
        val t0 = crono()
        rechazo = null
        for (i in 1..veces) {
            if (modo == Modo.BUSCAR) enviar(BUSCAR)
            val r = enviar(orden, plazoMs)
            preguntas++
            leer(r)?.let { validas++; return it }
            rechazo = Mensajes.negativa(r, orden.take(2))?.takeIf { it !in ESPERAR }
            if (rechazo != null || ms(t0) > maxMs) return null
            // Buscando, un corte o un UNABLE es una perdida mas.
            if (modo != Modo.BUSCAR && (r == null || DEFINITIVAS.any { it in r })) return null
        }
        return null
    }

    /** La cifra de ATSP con que se habla; '0' = no se sabe cual. */
    private var protocolo = '0'
    val can get() = if (protocolo == '0') null else protocolo >= '6'

    /**
     * Busca con que protocolo habla el carro. [previo] es el que sirvio la
     * ultima vez. Con [auto] prueba la busqueda del adaptador, y con [completa]
     * ademas los de linea K a mano: hay clones que se los saltan.
     *
     * @return el protocolo (cifra de ATSP; '0' si no se pudo saber cual), o null
     *   si el carro no contesta: lo normal con la llave apagada.
     */
    fun buscarCarro(previo: Char?, completa: Boolean, auto: Boolean = completa): Char? {
        val orden = buildList {
            if (previo != null) add(previo)
            if (auto) add('0')
            if (completa) addAll(FORZADOS.filter { it != previo })
        }
        modo = Modo.ACTUAL
        for (p in orden) {
            enviar("ATSP$p")
            // Linea K: hasta 10 s de despertar el bus; en automatico, la suma de todos.
            insistir("0100", if (p == previo) 12 else 3, if (p == '0') 25_000 else 12_000) { Pids.soportados(it) } ?: continue
            protocolo = if (p != '0') p
                else enviar("ATDPN")?.trim()?.lastOrNull()?.uppercaseChar()?.takeIf { it in "123456789ABC" } ?: '0'
            return protocolo
        }
        return null
    }

    /**
     * Formas de preguntar lo mismo. Segun el clon, unas pierden mucho menos que
     * otras. Con el del Fit, la busqueda de protocolo contesto 13 de 13 cuando
     * todo lo demas perdia el 83 %: [BUSCAR] la repite antes de cada pregunta.
     */
    enum class Modo(val texto: String) {
        ACTUAL("normal"), AUTO("protocolo con A"), UNA("una sola respuesta"), BUSCAR("buscar antes de cada pregunta"),
    }

    var modo = Modo.ACTUAL; private set

    /**
     * Mide cada [Modo] con las mismas preguntas y se queda con el que da mas
     * respuestas buenas POR SEGUNDO: buscar acierta mas, pero tarda el triple.
     * Si el que sirvio la ultima vez ([previo]) sigue bien, no prueba los demas.
     * @return el elegido, o null si con ninguno contesto.
     */
    fun elegirModo(previo: Modo?): Modo? {
        val notas = linkedMapOf<Modo, Double>()
        for (m in listOfNotNull(previo) + Modo.entries.filter { it != previo }) {
            if (!aplicar(m)) { traza.nota("${m.texto}: el adaptador no lo acepta"); continue }
            val (n, porSegundo) = medir()
            notas[m] = porSegundo
            traza.nota("${m.texto}: $n de $PRUEBAS, %.2f por segundo".format(java.util.Locale.US, porSegundo))
            if (n >= PRUEBAS - 1) break
        }
        val mejor = notas.maxByOrNull { it.value }?.takeIf { it.value > 0 }?.key
        if (modo != (mejor ?: Modo.ACTUAL)) aplicar(mejor ?: Modo.ACTUAL)
        traza.nota("queda: ${modo.texto}")
        return mejor
    }

    private fun medir(): Pair<Int, Double> {
        val t0 = crono()
        val n = (0 until PRUEBAS).count { i -> leer(if (i % 2 == 0) Pids.RPM else Pids.VELOCIDAD, 1) != null }
        return n to n * 1000.0 / ms(t0).coerceAtLeast(1)
    }

    private fun sufijo() = if (modo == Modo.UNA) "1" else ""

    private fun aplicar(m: Modo): Boolean {
        fun ok(o: String) = enviar(o)?.contains("OK") == true
        val listo = when (m) {
            Modo.ACTUAL, Modo.UNA -> ok("ATSP$protocolo")
            Modo.AUTO -> protocolo != '0' && ok("ATSPA$protocolo")
            // ATTP y no ATSP: hace lo mismo sin grabar la memoria del adaptador en cada pregunta, que la gasta.
            Modo.BUSCAR -> { enviar("ATM0"); ok(BUSCAR) }
        }
        if (listo) modo = m
        return listo
    }

    /** Los PIDs que el carro dice tener, preguntados bloque por bloque. */
    fun soportados(): Set<Int> {
        val todos = mutableSetOf<Int>()
        var base = 0
        while (base <= 0x60) {
            val s = insistir("01%02X".format(base), 20, 5_000) { Pids.soportados(it, base) } ?: break
            todos += s
            if (base + 0x20 !in s) break
            base += 0x20
        }
        return todos
    }

    /** Los bytes de un PID, o null. */
    fun bytes(s: Sensor, veces: Int = 3): IntArray? =
        insistir(s.orden + sufijo(), veces) { Pids.tramas(it, s.pid, s.bytes).firstOrNull() }

    fun leer(s: Sensor, veces: Int = 3): Double? = bytes(s, veces)?.let(s::creible)

    /**
     * Tiempos fijos mientras corre [b]: con los adaptativos, una respuesta de
     * varias lineas puede quedar cortada. En CAN bastan 200 ms, y asi una
     * pregunta perdida no cuesta un segundo entero.
     */
    fun <T> conCalma(b: () -> T): T {
        enviar("ATAT0"); enviar(if (can == true) "ATST32" else "ATSTFF")
        try { return b() } finally { enviar("ATAT1"); enviar("ATST32") }
    }

    /** Pide los codigos. [entre] corre entre pregunta y pregunta. Null = no contesto, nunca "sin codigos". */
    fun codigos(entre: () -> Unit = {}): LecturaDtc = conCalma {
        val estado = insistir("0101", 30, maxMs = 12_000) { r -> Pids.tramas(r, 0x01, 4).ifEmpty { null } }
        entre()
        val almacenados = insistir(Dtc.Tipo.ALMACENADOS.modo, 30, maxMs = 15_000) { Dtc.leer(it, Dtc.Tipo.ALMACENADOS, can) }
        entre()
        val pendientes = insistir(Dtc.Tipo.PENDIENTES.modo, 30, maxMs = 15_000) { Dtc.leer(it, Dtc.Tipo.PENDIENTES, can) }
        entre()
        LecturaDtc(almacenados, pendientes, estado?.any { it[0] and 0x80 != 0 }, estado?.sumOf { it[0] and 0x7F })
    }

    /**
     * Manda el borrado UNA vez, sin repetir ni cambiar nada: si la respuesta se
     * pierde, el carro pudo haber borrado igual.
     * @return true = dijo `44`; false = dijo que no ([rechazo]); null = no se supo.
     */
    fun mandarBorrado(): Boolean? {
        enviar("ATAT0"); enviar("ATSTFF")
        try {
            // Es una orden al adaptador: el 04 sigue saliendo una sola vez.
            if (modo == Modo.BUSCAR) enviar(BUSCAR)
            val r = enviar("04", 8_000)
            rechazo = Mensajes.negativa(r, "04")?.takeIf { it !in ESPERAR }
            return when {
                Mensajes.completos(r, "44") != null -> true
                rechazo != null -> false
                else -> null
            }
        } finally { enviar("ATAT1"); enviar("ATST32") }
    }

    companion object {
        const val PLAZO_MS = 1_500L
        private const val PRUEBAS = 10
        /** 3 = ISO 9141-2, 5 y 4 = KWP2000, 6 = CAN de 11 bits a 500k. */
        private val FORZADOS = listOf('3', '5', '4', '6')
        /** Respuestas que no mejoran por repetir la pregunta. */
        private val DEFINITIVAS = listOf("UNABLE", "BUS INIT: ...ERROR", "?")
        private const val BUSCAR = "ATTP0"
        /** "Ocupado, repeti" y "esperame": no son un no. */
        private val ESPERAR = setOf(0x21, 0x78)
    }
}
