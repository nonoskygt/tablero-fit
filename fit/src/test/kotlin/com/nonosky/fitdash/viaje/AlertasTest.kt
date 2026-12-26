package com.nonosky.fitdash.viaje

import com.nonosky.fitdash.obd.LecturaDtc
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertasTest {
    @Test
    fun `motor caliente con dos lecturas seguidas, y repite cada minuto`() {
        val a = AlertaCalor()
        assertNull(a.lectura(100.0, 0)); assertNull("una sola", a.lectura(130.0, 1_000)); assertNull(a.lectura(95.0, 2_000))
        assertNull(a.lectura(111.0, 3_000)); assertTrue("111 °C" in a.lectura(111.0, 4_000)!!)
        assertNull(a.lectura(112.0, 20_000)); assertNotNull(a.lectura(112.0, 65_000))
        assertNull(a.lectura(100.0, 200_000)); assertNull(a.lectura(111.0, 201_000))
    }

    private fun l(vararg c: String) = LecturaDtc(c.toList(), emptyList(), true, c.size)

    @Test
    fun `solo avisa de codigos que no estaban`() {
        val a = AlertaCodigos(null, null)
        assertTrue("la primera vez se lee", a.cuenta(1)); assertNull("pero no es nuevo", a.lectura(l("P0497")))
        assertFalse(a.cuenta(1))
        assertTrue(a.cuenta(2)); assertEquals(listOf("P0301"), a.lectura(l("P0497", "P0301")))
        assertFalse(a.cuenta(2))
        assertTrue(a.cuenta(3)); assertEquals("no se supo cual", emptyList<String>(), a.lectura(LecturaDtc(null, null, null, null)))
        assertFalse("no insiste", a.cuenta(3))
        // Borrados: si vuelve, avisa.
        assertFalse(a.cuenta(0)); assertTrue(a.cuenta(1)); assertEquals(listOf("P0497"), a.lectura(l("P0497")))
        assertNull(AlertaCodigos(1, setOf("P0497")).lectura(l("P0497")))
    }

    @Test
    fun `lo gastado detenido va aparte`() {
        val a = Consumo.Acumulador()
        repeat(4) { a.sumar(Consumo.Gasto(0.36, null), 0.0, 10_000) }
        assertTrue(a.sacar().isEmpty())
        repeat(3) { a.sumar(Consumo.Gasto(1.8, 30.0), 72.0, 10_000) }
        val (anda, quieto) = a.sacar()
        assertEquals(0.015, anda.first, 1e-9); assertEquals(600.0, anda.second, 1e-6)
        assertEquals(0.004, quieto.first, 1e-9); assertEquals(0.0, quieto.second, 0.0)
        a.sumar(Consumo.Gasto(0.36, null), 0.0, 10_000)
        assertEquals("al apagar sale lo que haya", 1, a.sacar(true).size); assertTrue(a.sacar(true).isEmpty())
    }
}
