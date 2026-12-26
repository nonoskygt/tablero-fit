package com.nonosky.fitdash.obd

/**
 * Un dato del modo 01. [bytes] = cuantos trae; [valor] = formula de la norma
 * SAE J1979 sobre esos bytes, null = "no aplica". Un PID puede traer dos datos:
 * [parte] los distingue. Lo que caiga fuera de [rango] no es creible y no se usa.
 */
class Sensor(
    val pid: Int, val nombre: String, val unidad: String, val bytes: Int, val decimales: Int, val explica: String,
    val rango: ClosedFloatingPointRange<Double> = -1e9..1e9, val parte: Int = 0,
    val nombres: Map<Int, String>? = null, val valor: (IntArray) -> Double?,
) {
    val orden = "01%02X".format(pid)
    val clave = pid * 4 + parte
    fun creible(b: IntArray): Double? = valor(b)?.takeIf { it in rango }
    fun mostrar(v: Double): String =
        if (nombres != null) nombres[v.toInt()] ?: "código ${v.toInt()}" else "%.${decimales}f".format(java.util.Locale.US, v)
}

/** Respuestas crudas del ELM327 a numeros. Puro: lo invalido da null. */
object Pids {

    private fun ab(b: IntArray) = b[0] * 256.0 + b[1]
    private fun porcentaje(b: IntArray) = b[0] * 100 / 255.0
    private fun ajuste(b: IntArray) = (b[0] - 128) * 100 / 128.0
    // -40 es el cero crudo: sensor sin dato.
    private val GRADOS = -39.0..150.0

    val RPM = Sensor(0x0C, "Revoluciones", "rpm", 2, 0, "Qué tan rápido gira el motor.") { ab(it) / 4 }
    val VELOCIDAD = Sensor(0x0D, "Velocidad", "km/h", 1, 0, "La que mide la computadora del carro.") { it[0].toDouble() }
    val REFRIGERANTE = Sensor(0x05, "Temp. del motor", "°C", 1, 0, "Calor del agua del motor. Lo normal, ya caliente: 80 a 100.", GRADOS) { it[0] - 40.0 }
    val VOLTAJE = Sensor(0x42, "Voltaje computadora", "V", 2, 1, "La corriente que le llega a la computadora del motor.", 5.0..18.0) { ab(it) / 1000 }
    val MAP = Sensor(0x0B, "Presión de admisión", "kPa", 1, 0, "Aire dentro del múltiple: baja al soltar el pedal, sube al acelerar.", 5.0..255.0) { it[0].toDouble() }
    val AIRE = Sensor(0x0F, "Aire de admisión", "°C", 1, 0, "Temperatura del aire que entra al motor.", -39.0..120.0) { it[0] - 40.0 }
    val MARIPOSA = Sensor(0x11, "Mariposa", "%", 1, 0, "Qué tan abierta está la entrada de aire.", valor = ::porcentaje)
    val PEDAL = Sensor(0x49, "Pedal del acelerador", "%", 1, 0, "Cuánto estás pisando. Suelto no marca cero: es normal.", valor = ::porcentaje)
    val AJUSTE_CORTO = Sensor(0x06, "Corrección de gasolina (ahora)", "%", 1, 1, "Cuánta gasolina quita o agrega la computadora en este momento. Cerca de 0 está bien.", valor = ::ajuste)
    val AJUSTE_LARGO = Sensor(0x07, "Corrección de gasolina (aprendida)", "%", 1, 1, "La corrección que ya aprendió. Más de 10, para cualquier lado, conviene revisarla.", valor = ::ajuste)
    val NIVEL = Sensor(0x2F, "Nivel de gasolina", "%", 1, 0, "Lo que marca el flotador del tanque.", valor = ::porcentaje)
    val MEZCLA = Sensor(0x34, "Mezcla", "λ", 4, 2, "Aire contra gasolina, medido en el escape. 1.00 es lo ideal.", 0.5..2.0) { ab(it) / 32768 }
    val CATALIZADOR = Sensor(0x3C, "Catalizador", "°C", 2, 0, "Calor del catalizador. Trabaja bien de 300 a 800.", -39.0..1200.0) { ab(it) / 10 - 40 }
    val CARGA_ABS = Sensor(0x43, "Carga absoluta", "%", 2, 0, "Cuánto aire entra de verdad a cada cilindro.", 0.0..200.0) { ab(it) * 100 / 255 }
    val LAMBDA_PEDIDA = Sensor(0x44, "Mezcla pedida", "λ", 2, 2, "La mezcla que la computadora quiere. 1.00 es lo ideal.", 0.5..2.0) { ab(it) / 32768 }

    private fun o2(pid: Int, donde: String) = listOf(
        Sensor(pid, "Oxígeno $donde", "V", 2, 2, "Sensor del escape. Entre 0.1 y 0.9.") { it[0] / 200.0 },
        Sensor(pid, "Corrección oxígeno $donde", "%", 2, 1, "Lo que ese sensor corrige de gasolina.", parte = 1) { b -> if (b[1] == 0xFF) null else (b[1] - 128) * 100 / 128.0 },
    )
    private fun ancha(pid: Int, donde: String) = listOf(
        Sensor(pid, "Mezcla $donde", "λ", 4, 2, "Aire contra gasolina en ese sensor. 1.00 es lo ideal.", 0.5..2.0) { ab(it) / 32768 },
        Sensor(pid, "Sensor de mezcla $donde", "mA", 4, 2, "Corriente del sensor. Cero es mezcla ideal.", parte = 1) { (it[2] * 256 + it[3]) / 256.0 - 128 },
    )
    private val DONDE = listOf("1 (antes del cat.)", "2 (tras el cat.)", "3", "4", "5", "6", "7", "8")

    /** Todos los que tienen un valor que se pueda enseñar, si el carro dice que los tiene. */
    val SENSORES: List<Sensor> = listOf(
        RPM, VELOCIDAD, REFRIGERANTE, PEDAL, MARIPOSA, NIVEL, AIRE, MEZCLA,
        Sensor(0x34, "Sensor de mezcla", "mA", 4, 2, "Corriente del sensor de mezcla. Cero es mezcla ideal.", parte = 1) { (it[2] * 256 + it[3]) / 256.0 - 128 },
        CATALIZADOR, LAMBDA_PEDIDA, AJUSTE_CORTO, AJUSTE_LARGO, MAP, CARGA_ABS, VOLTAJE,
        Sensor(0x04, "Carga del motor", "%", 1, 0, "Cuánto del esfuerzo posible está haciendo el motor.", valor = ::porcentaje),
        Sensor(0x0E, "Avance de encendido", "°", 1, 1, "Cuánto antes salta la chispa.") { it[0] / 2.0 - 64 },
        Sensor(0x03, "Control de gasolina", "", 2, 0, "Si la computadora está corrigiendo la mezcla sola.", nombres = mapOf(
            1 to "frío", 2 to "corrige", 4 to "a fondo o corte", 8 to "falla", 16 to "corrige a medias")) { it[0].toDouble() },
        Sensor(0x08, "Corrección banco 2 (ahora)", "%", 1, 1, "Igual que la otra, para el segundo banco.", valor = ::ajuste),
        Sensor(0x09, "Corrección banco 2 (aprendida)", "%", 1, 1, "Igual que la otra, para el segundo banco.", valor = ::ajuste),
        Sensor(0x0A, "Presión de gasolina", "kPa", 1, 0, "Con que empuja la bomba.") { it[0] * 3.0 },
        Sensor(0x10, "Flujo de aire", "g/s", 2, 1, "Aire que entra al motor por segundo.") { ab(it) / 100 },
        Sensor(0x12, "Aire secundario", "", 1, 0, "Aire extra al escape en frío.", nombres = mapOf(1 to "antes del cat.", 2 to "después del cat.", 4 to "apagado", 8 to "prueba")) { it[0].toDouble() },
        Sensor(0x1C, "Norma OBD", "", 1, 0, "Con qué norma de emisiones lo hicieron.", nombres = mapOf(
            1 to "OBD II (CARB)", 2 to "OBD (EPA)", 3 to "OBD y OBD II", 4 to "OBD I", 5 to "ninguna", 6 to "EOBD", 7 to "EOBD + OBD II", 10 to "JOBD", 11 to "JOBD + OBD II", 12 to "JOBD + EOBD")) { it[0].toDouble() },
        Sensor(0x1F, "Desde que arrancó", "min", 2, 0, "Minutos con el motor encendido.") { ab(it) / 60 },
        Sensor(0x21, "Km con la luz encendida", "km", 2, 0, "Lo andado desde que se encendió la luz del motor.", valor = ::ab),
        Sensor(0x22, "Presión riel (relativa)", "kPa", 2, 0, "Presión de gasolina contra el múltiple.") { ab(it) * 0.079 },
        Sensor(0x23, "Presión riel", "kPa", 2, 0, "Presión de gasolina en el riel.") { ab(it) * 10 },
        Sensor(0x2C, "EGR pedido", "%", 1, 0, "Gas de escape que se regresa al motor.", valor = ::porcentaje),
        Sensor(0x2D, "Error del EGR", "%", 1, 1, "Diferencia entre lo pedido y lo real.", valor = ::ajuste),
        Sensor(0x2E, "Purga de vapores", "%", 1, 0, "Vapores del tanque que el motor se está quemando.", valor = ::porcentaje),
        Sensor(0x30, "Arranques desde el borrado", "", 1, 0, "Veces que calentó desde que se borraron los códigos.") { it[0].toDouble() },
        Sensor(0x31, "Km desde el borrado", "km", 2, 0, "Lo andado desde que se borraron los códigos.", valor = ::ab),
        Sensor(0x32, "Presión de vapores", "Pa", 2, 0, "Presión dentro del sistema de vapores del tanque.") { (it[0] * 256 + it[1]).toShort() / 4.0 },
        Sensor(0x33, "Presión atmosférica", "kPa", 1, 0, "La del aire de afuera; baja con la altura.") { it[0].toDouble() },
        Sensor(0x3D, "Catalizador (banco 2)", "°C", 2, 0, "Calor del segundo catalizador.", -39.0..1200.0) { ab(it) / 10 - 40 },
        Sensor(0x3E, "Catalizador (sensor 2)", "°C", 2, 0, "Calor a la salida del catalizador.", -39.0..1200.0) { ab(it) / 10 - 40 },
        Sensor(0x3F, "Catalizador b. 2 (sensor 2)", "°C", 2, 0, "Calor a la salida del segundo.", -39.0..1200.0) { ab(it) / 10 - 40 },
        Sensor(0x45, "Mariposa relativa", "%", 1, 0, "Apertura contando desde su punto de reposo.", valor = ::porcentaje),
        Sensor(0x46, "Temp. de afuera", "°C", 1, 0, "La del aire de la calle.", -39.0..80.0) { it[0] - 40.0 },
        Sensor(0x47, "Mariposa, sensor B", "%", 1, 0, "El segundo sensor, para comparar.", valor = ::porcentaje),
        Sensor(0x48, "Mariposa, sensor C", "%", 1, 0, "El tercer sensor, para comparar.", valor = ::porcentaje),
        Sensor(0x4A, "Pedal, sensor E", "%", 1, 0, "El segundo sensor del pedal, para comparar.", valor = ::porcentaje),
        Sensor(0x4B, "Pedal, sensor F", "%", 1, 0, "El tercer sensor del pedal.", valor = ::porcentaje),
        Sensor(0x4C, "Mariposa pedida", "%", 1, 0, "La apertura que la computadora quiere.", valor = ::porcentaje),
        Sensor(0x4D, "Minutos con la luz", "min", 2, 0, "Motor encendido con la luz de falla puesta.", valor = ::ab),
        Sensor(0x4E, "Minutos desde el borrado", "min", 2, 0, "Motor encendido desde que se borraron los códigos.", valor = ::ab),
        Sensor(0x51, "Combustible", "", 1, 0, "Con qué combustible dice trabajar.", nombres = mapOf(1 to "gasolina", 2 to "metanol", 3 to "etanol", 4 to "diésel", 5 to "gas LP", 6 to "gas natural")) { it[0].toDouble() },
        Sensor(0x52, "Etanol", "%", 1, 0, "Alcohol en la gasolina.", valor = ::porcentaje),
        Sensor(0x53, "Vapores (absoluta)", "kPa", 2, 1, "Presión del sistema de vapores.") { ab(it) / 200 },
        Sensor(0x54, "Vapores", "Pa", 2, 0, "Presión del sistema de vapores.") { ab(it) - 32767 },
        Sensor(0x55, "Corrección 2.º sensor (ahora)", "%", 1, 1, "Ajuste fino por el sensor de atrás.", valor = ::ajuste),
        Sensor(0x56, "Corrección 2.º sensor (aprendida)", "%", 1, 1, "Ajuste fino por el sensor de atrás.", valor = ::ajuste),
        Sensor(0x59, "Presión riel (absoluta)", "kPa", 2, 0, "Presión de gasolina en el riel.") { ab(it) * 10 },
        Sensor(0x5A, "Pedal relativo", "%", 1, 0, "Pedal contando desde su punto de reposo.", valor = ::porcentaje),
        Sensor(0x5B, "Batería híbrida", "%", 1, 0, "Solo en híbridos.", valor = ::porcentaje),
        Sensor(0x5C, "Aceite del motor", "°C", 1, 0, "Calor del aceite.", -39.0..200.0) { it[0] - 40.0 },
        Sensor(0x5D, "Momento de inyección", "°", 2, 1, "Cuándo se inyecta la gasolina.") { (ab(it) - 26880) / 128 },
        Sensor(0x5E, "Gasto de combustible", "L/h", 2, 1, "El que calcula la computadora.") { ab(it) / 20 },
        Sensor(0x61, "Fuerza pedida", "%", 1, 0, "La que pide el pedal.") { it[0] - 125.0 },
        Sensor(0x62, "Fuerza real", "%", 1, 0, "La que está dando el motor.") { it[0] - 125.0 },
        Sensor(0x63, "Fuerza de referencia", "Nm", 2, 0, "La máxima del motor.", valor = ::ab),
    ) + (0x14..0x1B).flatMap { o2(it, DONDE[it - 0x14]) } + (0x35..0x3B).flatMap { ancha(it, DONDE[it - 0x34]) }

    fun de(pid: Int) = SENSORES.filter { it.pid == pid }

    /**
     * Las tramas de respuesta a [pid], una por linea. Aguanta lo que mandan los
     * clones: `SEARCHING...` o `BUS INIT` delante, eco, espacios y basura.
     */
    fun tramas(crudo: String?, pid: Int, bytes: Int): List<IntArray> = tramas(crudo, "41%02X".format(pid), bytes)

    /** Lo mismo para cualquier modo. Si el dato viene cortado, no hay trama. */
    fun tramas(crudo: String?, prefijo: String, bytes: Int): List<IntArray> {
        return crudo.orEmpty().uppercase().lines().mapNotNull { linea ->
            val hex = linea.filter { it in '0'..'9' || it in 'A'..'F' }
            val en = hex.indexOf(prefijo)
            val datos = if (en < 0) "" else hex.substring(en + prefijo.length)
            if (datos.length < bytes * 2) null
            else IntArray(bytes) { datos.substring(it * 2, it * 2 + 2).toInt(16) }
        }
    }

    fun leer(crudo: String?, s: Sensor): Double? = tramas(crudo, s.pid, s.bytes).firstOrNull()?.let(s::creible)

    /** Que PIDs dice tener el carro en el bloque [base]. Null = no contesto. */
    fun soportados(crudo: String?, base: Int = 0, prefijo: String = "41%02X".format(base)): Set<Int>? {
        val mascaras = tramas(crudo, prefijo, 4)
        if (mascaras.isEmpty()) return null
        // Si contesta mas de un modulo, vale lo que tenga cualquiera.
        return (0 until 32).filter { i -> mascaras.any { (it[i / 8] shr (7 - i % 8)) and 1 == 1 } }
            .map { base + it + 1 }.toSet()
    }

    /** `ATRV`: `12.4V`. Lo mide el adaptador, no el carro. */
    fun voltajeAdaptador(crudo: String?): Double? =
        Regex("(\\d{1,2}\\.\\d{1,2})\\s*V?").find(crudo.orEmpty())?.groupValues?.get(1)?.toDoubleOrNull()
            ?.takeIf { it in 5.0..20.0 }
}
