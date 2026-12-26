package com.nonosky.fitdash.viaje

import com.nonosky.fitdash.datos.Carga
import com.nonosky.fitdash.datos.Estimada
import com.nonosky.fitdash.viaje.SeguidorNivel.Cargo
import com.nonosky.fitdash.viaje.SeguidorNivel.Suceso
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class GasolinaTest {
    private var crono = 0L
    private val azar = Random(7)

    /** [min] minutos preguntando cada 2 s, con 85 % de perdidas. [nivel] da el real segun el avance 0..1. */
    private fun SeguidorNivel.pasan(min: Int, quieto: Boolean, ruido: Double = 1.0, pierde: Int = 85, nivel: (Double) -> Double): List<Suceso> {
        val n = min * 30
        return (0 until n).mapNotNull { i ->
            crono += 2_000
            if (azar.nextInt(100) < pierde) null
            else lectura(Math.round((nivel(i / n.toDouble()) + azar.nextGaussian() * ruido) * 2.55) / 2.55, quieto, crono)
        }
    }
    private fun List<Suceso>.cargas() = filterIsInstance<Cargo>()

    @Test
    fun `carga con el radio apagado`() {
        val antes = SeguidorNivel(null)
        antes.pasan(6, true) { 16.0 }
        assertEquals(16.0, antes.base!!, 1.5)
        // Se apago todo: lo unico que queda es la base escrita.
        crono = 0
        val c = SeguidorNivel(antes.base).pasan(8, true) { 70.0 }.cargas().single()
        assertEquals(16.0, c.antes, 1.5); assertEquals(70.0, c.despues, 1.5)
    }

    @Test
    fun `arranca y se va, y lo ve en los semaforos`() {
        val s = SeguidorNivel(20.0)
        val sale = mutableListOf<Suceso>()
        repeat(12) { sale += s.pasan(1, false, ruido = 5.0) { 60.0 }; sale += s.pasan(1, true) { 60.0 } }
        assertEquals(60.0, sale.cargas().single().despues, 1.5)
    }

    @Test
    fun `cargando con la llave puesta sale una sola, cuando termina de subir`() {
        val s = SeguidorNivel(20.0)
        val sale = s.pasan(6, true) { 20 + 50 * it } + s.pasan(10, true) { 70.0 }
        assertEquals(70.0, sale.cargas().single().despues, 2.0)
        assertEquals(20.0, sale.cargas().single().antes, 2.0)
    }

    @Test
    fun `carga parcial de dos galones`() {
        val c = SeguidorNivel(30.0).pasan(8, true) { 30 + 18.5 }.cargas().single()
        assertEquals(18.5, c.despues - c.antes, 1.6)
    }

    @Test
    fun `oleaje, cuestas y lecturas locas no son una carga`() {
        for (semilla in 1L..50L) {
            azar.setSeed(semilla)
            val s = SeguidorNivel(50.0)
            val sale = mutableListOf<Suceso>()
            repeat(6) {
                sale += s.pasan(10, false, ruido = 6.0) { 50.0 }
                sale += s.pasan(6, true) { 47.0 }      // cuesta abajo
                sale += s.pasan(6, true) { 53.0 }      // cuesta arriba
                s.lectura(100.0, true, crono); s.lectura(0.0, true, crono)
            }
            assertTrue("semilla $semilla", sale.cargas().isEmpty())
            assertEquals(50.0, s.base!!, 5.0)
        }
    }

    @Test
    fun `el consumo de un tramo largo sin parar baja la base`() {
        val s = SeguidorNivel(60.0)
        s.pasan(60, false, ruido = 4.0) { 60 - 20 * it }
        assertEquals(41.0, s.base!!, 4.0)
        val c = s.pasan(8, true) { 75.0 }.cargas().single()
        assertEquals(41.0, c.antes, 4.0)
    }

    @Test
    fun `lleno o vacio es al menos`() {
        assertTrue(Gasolina.alMenos(40.0, 98.0)); assertTrue(Gasolina.alMenos(3.0, 50.0))
        assertTrue(!Gasolina.alMenos(16.0, 70.0))
        assertNull(Gasolina.kmPorGalon(emptyList(), emptyList(), 0.1) { _, _ -> 0.0 })
        assertEquals(0, Gasolina.calibrar(emptyList(), 10.8).cargas)
    }

    @Test
    fun `avisa cuanto se echo y cuanto dura, sin preguntar`() {
        fun e(alMenos: Boolean, precio: Long?) = Estimada("e", 0, true, 20.0, 70.0, 5_400, precio, alMenos, null)
        assertEquals("Se echaron ≈ 5.4 galones de gasolina.\nDebería durarte para ≈ 189 km.\n¡Manejá despacio!", Gasolina.aviso(e(false, null), 35.0))
        assertTrue(Gasolina.aviso(e(true, null), 35.0).startsWith("Se echaron al menos ≈ 5.4"))
        val sin = Gasolina.aviso(e(false, null), null)
        assertTrue(sin, "después de andar 5 km" in sin && "?" !in sin)
        val c = Carga(1, 0, true, 2_000, 3_000, 6_000, null)
        assertEquals("Q60.00 · 2.0 gal", Gasolina.suma(listOf(c), emptyList()))
        assertEquals("≈ Q222.00 · 12.8 gal (1 sin precio)", Gasolina.suma(listOf(c), listOf(e(false, 3_000), e(false, null))))
    }
}
