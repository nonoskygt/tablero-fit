package com.nonosky.fitdash.viaje

import com.nonosky.fitdash.viaje.FiltroGps.Muestra
import com.nonosky.fitdash.viaje.MotorEncendido.Estado.ESTIMADO
import com.nonosky.fitdash.viaje.MotorEncendido.Estado.MEDIDO
import com.nonosky.fitdash.viaje.MotorEncendido.Estado.NO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class CalculosTest {
    private val lat = 14.6349
    private val lon = -90.5069
    private fun grados(m: Double) = m / 111_195.0

    @Test
    fun `distancia conocida`() {
        assertEquals(111_195.0, metros(14.0, -90.0, 15.0, -90.0), 1.0)
        // Parque Central de Guatemala a Parque Central de Antigua: unos 25 km en linea recta.
        assertEquals(24_900.0, metros(14.6418, -90.5133, 14.5567, -90.7337), 800.0)
    }

    @Test
    fun `una hora parado con el GPS bailando no suma`() {
        val azar = Random(7)
        val f = FiltroGps()
        var suma = 0.0
        repeat(1800) { i ->
            f.pasar(Muestra(i * 2000L, lat + grados(azar.nextGaussian() * 8), lon + grados(azar.nextGaussian() * 8), 12.0, azar.nextDouble() * 0.8), null)
                ?.let { suma += it.metros }
        }
        assertEquals(0.0, suma, 0.0)
    }

    @Test
    fun `diez kilometros con ruido dan diez kilometros`() {
        val azar = Random(3)
        val f = FiltroGps()
        var suma = 0.0
        val paso = 25.0   // 45 km/h, un dato cada 2 s
        for (i in 0..400) f.pasar(Muestra(i * 2000L, lat + grados(i * paso + azar.nextGaussian() * 3), lon + grados(azar.nextGaussian() * 3), 8.0, 12.5), null)
            ?.let { suma += it.metros }
        assertEquals(10_000.0, suma, 300.0)
    }

    @Test
    fun `a vuelta de rueda y sin velocidad tambien termina contando`() {
        val f = FiltroGps()
        var suma = 0.0
        for (i in 0..600) f.pasar(Muestra(i * 2000L, lat + grados(i * 1.0), lon, 10.0, null), null)?.let { suma += it.metros }
        assertEquals(600.0, suma, 70.0)
    }

    @Test
    fun `saltos imposibles, mala precision y rueda quieta`() {
        val f = FiltroGps()
        assertEquals(0.0, f.pasar(Muestra(0, lat, lon, 10.0, 10.0), null)!!.metros, 0.0)
        assertNull("5 km en 2 s", f.pasar(Muestra(2000, lat + grados(5000.0), lon, 10.0, 10.0), null))
        assertNull("±80 m", f.pasar(Muestra(4000, lat + grados(60.0), lon, 80.0, 10.0), null))
        assertNull("el OBD dice 0 km/h", f.pasar(Muestra(6000, lat + grados(60.0), lon, 10.0, 10.0), 0))
        assertEquals(60.0, f.pasar(Muestra(8000, lat + grados(60.0), lon, 10.0, 10.0), 30)!!.metros, 0.5)
    }

    @Test
    fun `una primera posicion falsa no deja el viaje trabado`() {
        val f = FiltroGps()
        f.pasar(Muestra(0, 37.42, -122.08, 5.0, 0.0), null)
        var suma = 0.0
        for (i in 1..20) f.pasar(Muestra(i * 2000L, lat + grados(i * 25.0), lon, 8.0, 12.5), null)?.let { suma += it.metros }
        assertEquals(15 * 25.0, suma, 1.0)
    }

    @Test
    fun `un GPS que confunde el reloj no da edades absurdas`() {
        assertEquals(49_000, cronoDelFix(49_000, 50_000))
        assertEquals(50_000, cronoDelFix(1_797_728_102_342, 50_000))
        assertEquals(50_000, cronoDelFix(0, 50_000))
    }

    @Test
    fun `motor medido, estimado o apagado`() {
        assertEquals(MEDIDO, MotorEncendido.estado(800, 1000, null))
        assertEquals("llave en contacto, motor apagado", NO, MotorEncendido.estado(0, 1000, 1000))
        assertEquals("sin OBD y moviéndose", ESTIMADO, MotorEncendido.estado(null, null, 1000))
        assertEquals("OBD callado y moviéndose", ESTIMADO, MotorEncendido.estado(800, 60_000, 1000))
        assertEquals(NO, MotorEncendido.estado(800, 60_000, 10 * 60_000))
        assertEquals("radio dormido", 0, MotorEncendido.intervalo(3_600_000))
        assertEquals(5000, MotorEncendido.intervalo(5000))
    }

    @Test
    fun `el reloj del radio no manda`() {
        var crono = 0L
        var sistema = 1_577_836_800_000L   // 2020: recien conectada la bateria
        val r = Reloj({ crono }, { sistema })
        assertFalse(r.confiable(0))
        assertEquals("semana GPS dada vuelta", 0, r.porGps(1_200_000_000_000L))
        val real = 1_797_000_000_000L
        assertEquals(real - sistema, r.porGps(real))
        assertTrue(r.confiable(0))
        crono += 5000; sistema += 5000
        assertEquals(real + 5000, r.ahora())
        assertEquals("la red no le gana al GPS", 0, r.porSistema())
    }
}
