package com.nonosky.fitdash.diag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GrupoDtcTest {

    @Test
    fun `lo desconocido dice su sistema y nada mas`() {
        assertEquals("Sistema: caja de cambios. El número es propio del fabricante: su significado está en el manual de servicio.", GrupoDtc.de("P1750"))
        assertTrue(GrupoDtc.de("c0035")!!.contains("chasis"))
        assertNull(GrupoDtc.de("P07"))
        assertNull(GrupoDtc.de("X0700"))
    }

    @Test
    fun `la tabla que viaja en la app esta entera`() {
        val lineas = File("src/main/res/raw/dtc.txt").readLines()
        val tabla = TablaDtc.interpretar(lineas.asSequence())
        assertEquals(lineas.count { !it.startsWith("#") }, tabla.size)
        assertTrue(tabla.size > 200)
        tabla.values.forEach { e ->
            assertTrue(e.codigo, Regex("P[012][0-9A-F]{3}").matches(e.codigo))
            assertTrue(e.codigo, listOf(e.titulo, e.explicacion, e.causas, e.revisar).all { it.length > 5 })
            // Del motor del Fit no se sabe nada: la tabla no puede nombrar el de otro carro.
            assertTrue(e.codigo, listOf("Element", "K24", "S2000").none { it in "${e.titulo} ${e.explicacion} ${e.causas} ${e.revisar}" })
        }
        assertEquals("Falla de encendido en el cilindro 1", tabla["P0301"]!!.titulo)
        assertNull(tabla["P1999"])
    }
}
