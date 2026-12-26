package com.nonosky.fitdash.obd

import java.io.IOException

/** Lo que se le puede pedir al carro desde una pantalla. */
enum class Consulta(val texto: String) { CODIGOS("Lectura de códigos"), BORRAR("Borrado de códigos"),
    EMISIONES("Pruebas de emisiones"), COMPUTADORA("Datos de la computadora"),
}

enum class Tono { NORMAL, BIEN, AVISO, MAL }
class Linea(val nombre: String, val valor: String, val tono: Tono = Tono.NORMAL)

/** Lo que salio de una [Consulta]: para la pantalla, y en texto para el registro. */
class Resultado(val que: Consulta, val resumen: String, val lineas: List<Linea>, val tono: Tono, val dtc: LecturaDtc? = null) {
    val detalle get() = lineas.joinToString("\n") { "${it.nombre}: ${it.valor}" }
}

/**
 * Las consultas largas del escaner. Sin Android, para probarlas con un carro de
 * mentira. [entre] corre entre preguntas, para no perder el hilo de las RPM.
 */
class Escaner(private val s: SesionObd, private val entre: () -> Unit = {}, private val avance: (String) -> Unit = {}) {

    fun codigos(): Resultado {
        avance("Leyendo códigos…")
        val l = s.codigos(entre)
        avance("Leyendo el cuadro congelado…")
        val n = (l.almacenados.orEmpty() + l.pendientes.orEmpty()).distinct().size
        val completo = l.almacenados != null && l.pendientes != null && l.luz != null
        val permanentes = s.conCalma { s.insistir(Dtc.Tipo.PERMANENTES.modo, 12, maxMs = 6_000) { Dtc.leer(it, Dtc.Tipo.PERMANENTES, s.can) } }
        // Este modo es posterior a muchos carros: si no contesta, lo normal es que no lo tenga.
        val lineas = deLectura(l) + Linea("Permanentes", if (permanentes == null) "este carro no los informa" else lista(permanentes)) + if (l.almacenados.isNullOrEmpty()) emptyList() else s.conCalma { congelado() }
        return Resultado(
            Consulta.CODIGOS, if (!completo) "Lectura incompleta" else if (n == 0) "Sin códigos" else if (n == 1) "1 código" else "$n códigos",
            lineas, if (!completo) Tono.AVISO else if (n == 0) Tono.BIEN else Tono.MAL, l,
        )
    }

    private fun deLectura(l: LecturaDtc) = listOf(
        Linea("Luz del motor", when (l.luz) { true -> "ENCENDIDA"; false -> "apagada"; null -> "no contestó" }, if (l.luz == true) Tono.MAL else Tono.NORMAL),
        Linea("Almacenados", lista(l.almacenados)), Linea("Pendientes", lista(l.pendientes)),
    )

    private fun lista(c: List<String>?) = if (c == null) "no contestó" else c.ifEmpty { listOf("ninguno") }.joinToString(", ")

    /** Como iba el carro cuando se guardo la falla (modo 02). */
    fun congelado(): List<Linea> {
        fun crudos(pid: Int, bytes: Int, veces: Int = 20) =
            s.insistir("02%02X00".format(pid), veces) { Pids.tramas(it, "42%02X00".format(pid), bytes).firstOrNull() }
        val causa = crudos(0x02, 2, 30) ?: return listOf(Linea("Cuadro congelado", if (s.rechazo != null) "este carro no lo informa" else "no contestó", Tono.AVISO))
        val codigo = Dtc.decodificar(causa[0], causa[1]) ?: return listOf(Linea("Cuadro congelado", "no hay ninguno guardado"))
        entre()
        val tiene = mutableSetOf<Int>()
        for (base in listOf(0x00, 0x20, 0x40)) {
            if (base != 0 && base !in tiene) break
            tiene += s.insistir("02%02X00".format(base), 30) { Pids.soportados(it, base, "42%02X00".format(base)) } ?: break
        }
        entre()
        val datos = Pids.SENSORES.filter { it.pid in tiene }.groupBy { it.pid }.flatMap { (pid, partes) ->
            val b = crudos(pid, partes.maxOf { it.bytes })
            entre()
            partes.mapNotNull { p ->
                if (b == null) Linea(p.nombre, "no contestó", Tono.AVISO).takeIf { p.parte == 0 }
                else p.creible(b)?.let { Linea(p.nombre, "${p.mostrar(it)} ${p.unidad}".trim()) }
            }
        }
        return listOf(Linea("Cuadro congelado, por", codigo)) + datos.ifEmpty { listOf(Linea("Datos del cuadro", "no contestó", Tono.AVISO)) }
    }

    /**
     * Borra los codigos. Solo lo llama el toque del dueño.
     *
     * [guardar] escribe en el registro y si falla, no se borra nada. "Borrados"
     * solo se dice si una lectura nueva y completa lo confirma.
     */
    fun borrar(guardar: (String, Resultado) -> Unit, esperar: (Long) -> Unit = Thread::sleep): Resultado {
        fun no(motivo: String) = Resultado(Consulta.BORRAR, "No se borró", listOf(Linea("Motivo", motivo)), Tono.AVISO)

        motorApagado()?.let { return no(it) }
        val antes = codigos()
        val l = antes.dtc!!
        if (l.almacenados == null || l.pendientes == null || l.luz == null)
            return no("No se pudieron leer completos los códigos, y primero hay que guardarlos. Probá otra vez.")
        if (l.almacenados.isEmpty() && l.pendientes.isEmpty() && !l.luz && l.cuenta == 0)
            return Resultado(Consulta.BORRAR, "No hay nada que borrar", deLectura(l), Tono.BIEN, l)
        try { guardar("Antes de borrar", antes) } catch (e: Exception) { return no("No se pudo guardar la lectura en el registro: ${e.message}") }
        // La lectura tardo: en ese rato pudieron encender el motor.
        motorApagado()?.let { return no(it) }

        avance("Borrando…")
        val r = try { comprobar(s.mandarBorrado(), s.rechazo, esperar) } catch (e: IOException) {
            Resultado(Consulta.BORRAR, "No se pudo confirmar", listOf(Linea("Motivo", "Se cortó la conexión después de mandar el borrado. Tocá LEER para ver si quedaron.")), Tono.AVISO)
        }
        // Aunque esto falle, lo que paso en el carro hay que decirlo.
        return runCatching { guardar("Borrado", r); r }.getOrElse { e ->
            Resultado(r.que, r.resumen, r.lineas + Linea("Registro", "no se pudo guardar: ${e.message}", Tono.AVISO), r.tono, r.dtc)
        }
    }

    private fun comprobar(dijo: Boolean?, motivo: Int?, esperar: (Long) -> Unit): Resultado {
        esperar(2_000)
        avance("Comprobando…")
        val d = s.codigos(entre)
        val siguen = d.almacenados.orEmpty() + d.pendientes.orEmpty()
        val respuesta = Linea("Respuesta del carro", when (dijo) { true -> "aceptó el borrado"; false -> "lo rechazó (código %02X)".format(motivo); null -> "se perdió" })
        return when {
            siguen.isNotEmpty() || d.luz == true -> Resultado(
                Consulta.BORRAR, if (siguen.isEmpty()) "La luz sigue encendida" else if (dijo == true) "Volvieron a salir" else "No se borraron", listOf(respuesta) + deLectura(d), Tono.MAL, d)
            d.almacenados != null && d.pendientes != null && d.luz == false ->
                Resultado(Consulta.BORRAR, "Borrados", listOf(respuesta) + deLectura(d), Tono.BIEN, d)
            else -> Resultado(Consulta.BORRAR, "No se pudo confirmar", listOf(respuesta) + deLectura(d) + Linea("Qué hacer", "Tocá LEER para ver si quedaron."), Tono.AVISO, d)
        }
    }

    // -------------------------------------------------- pruebas de emisiones

    fun emisiones(): Resultado = s.conCalma {
        avance("Leyendo las pruebas…")
        val borrado = s.insistir("0101", 40, maxMs = 15_000) { Pids.tramas(it, 0x01, 4).firstOrNull() }
            ?: return@conCalma Resultado(Consulta.EMISIONES, "No contestó", listOf(Linea("Qué hacer", "Tocá otra vez, con la llave en contacto.")), Tono.AVISO)
        entre()
        val viaje = s.insistir("0141", 20, maxMs = 8_000) { Pids.tramas(it, 0x41, 4).firstOrNull() }
        entre()
        val m = Pruebas.monitores(borrado)
        val faltan = m.count { !it.lista }
        val propias = autodiagnostico()
        val fallan = propias.count { it.tono == Tono.MAL }
        Resultado(
            Consulta.EMISIONES,
            (if (faltan == 0) "Listo: ${m.size} de ${m.size} pruebas terminadas" else "${if (faltan == 1) "Falta" else "Faltan"} $faltan de ${m.size} pruebas") + if (fallan > 0) ", $fallan ${if (fallan == 1) "no pasa" else "no pasan"}" else "",
            listOf(Linea("DESDE EL ÚLTIMO BORRADO", if (faltan == 0) "todas terminadas" else "las que faltan se hacen solas al manejar")) +
                m.map { Linea(it.nombre, if (it.lista) "terminada" else "falta", if (it.lista) Tono.NORMAL else Tono.AVISO) } +
                (if (viaje == null) listOf(Linea("EN ESTE VIAJE", "no contestó"))
                else Pruebas.monitores(viaje).let { v -> listOf(Linea("EN ESTE VIAJE", "${v.count { it.lista }} de ${v.size} terminadas")) }) +
                propias,
            if (fallan > 0) Tono.MAL else if (faltan > 0) Tono.AVISO else Tono.BIEN,
        )
    }

    /** Modo 06: lo que midio cada prueba y entre que limites tenia que quedar. */
    private fun autodiagnostico(): List<Linea> {
        val titulo = "MEDIDAS DE CADA PRUEBA"
        // Fuera de CAN, el modo 06 tiene otro formato y numeros propios de cada fabricante.
        if (s.can != true) return listOf(Linea(titulo, "este carro no las da en formato estándar"))
        val mids = mutableListOf<Int>()
        var base = 0
        while (base <= 0xE0) {
            val hay = s.insistir("06%02X".format(base), 20, 6_000) { Pids.soportados(it, base, "46%02X".format(base)) }
                ?: return listOf(Linea(titulo, if (base == 0) "no contestó, o este carro no las informa" else "lista incompleta: tocá otra vez", Tono.AVISO)).takeIf { mids.isEmpty() } ?: break
            mids += hay.filter { it % 0x20 != 0 }
            if (base + 0x20 !in hay) break
            base += 0x20
        }
        return listOf(Linea(titulo, "valor y límites")) + mids.sorted().flatMap { mid ->
            avance("Midiendo %d de %d…".format(mids.sorted().indexOf(mid) + 1, mids.size))
            val r = s.insistir("06%02X".format(mid), 25, 8_000) { c -> Mensajes.completos(c, "46%02X".format(mid))?.firstNotNullOfOrNull(Pruebas::medidas) }
            entre()
            r?.map { p ->
                Linea(Pruebas.nombre(p.mid, p.tid), when (p.pasa) {
                    null -> "sin resultado todavía"
                    true -> "PASA: ${p.valor} (límites ${p.limites})"
                    false -> "NO PASA: ${p.valor} (límites ${p.limites})"
                }, if (p.pasa == false) Tono.MAL else Tono.NORMAL)
            } ?: listOf(Linea(Pruebas.nombre(mid, 0), "no contestó", Tono.AVISO))
        }
    }

    // -------------------------------------------------- la computadora

    fun computadora(): Resultado = s.conCalma {
        avance("Leyendo la computadora…")
        if (s.can != true) return@conCalma Resultado(Consulta.COMPUTADORA, "No disponible", listOf(Linea("Motivo", "Con el protocolo de este carro no se lee.")), Tono.AVISO)
        fun pide(info: Int) = s.insistir("09%02X".format(info), 40, 15_000) { Mensajes.completos(it, "49%02X".format(info)) }.also { entre() }
        // Solo 17 caracteres validos son un VIN; con uno menos, es una lectura mala.
        val vin = pide(0x02)?.firstNotNullOfOrNull { Pruebas.texto(it, 6)?.takeIf { v -> Regex("[A-HJ-NPR-Z0-9]{17}").matches(v) } }
        val cal = pide(0x04)?.flatMap { m -> m.drop(6).chunked(32).mapNotNull { Pruebas.texto(it, 0) } }?.ifEmpty { null }
        val cvn = pide(0x06)?.flatMap { m -> m.drop(6).chunked(8).filter { it.length == 8 } }?.ifEmpty { null }
        val lineas = listOf(
            Linea("VIN", vin ?: NADA), Linea("Programa (CALID)", cal?.joinToString(", ") ?: NADA), Linea("Verificación (CVN)", cvn?.joinToString(", ") ?: NADA),
            Linea("Protocolo", "CAN"),
        )
        val todo = vin != null && cal != null && cvn != null
        Resultado(Consulta.COMPUTADORA, vin ?: "VIN sin leer", lineas, if (todo) Tono.BIEN else Tono.AVISO)
    }

    /** Null = RPM leidas ahora mismo y en cero. Si no, por que no se puede. */
    private fun motorApagado(): String? {
        avance("Revisando que el motor esté apagado…")
        val rpm = s.leer(Pids.RPM, 40) ?: return "No se pudo comprobar que el motor esté apagado. Llave en contacto, sin encender, y probá otra vez."
        return if (rpm == 0.0) null else "El motor está encendido. Apagalo y dejá la llave en contacto."
    }

    private companion object { const val NADA = "no contestó, o este carro no lo informa" }
}
