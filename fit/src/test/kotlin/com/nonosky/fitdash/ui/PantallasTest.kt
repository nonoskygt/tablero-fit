package com.nonosky.fitdash.ui

import com.nonosky.fitdash.viaje.MotorEncendido
import com.nonosky.fitdash.viaje.VoltajeMotor
import com.nonosky.fitdash.viaje.Vtec
import com.nonosky.fitdash.viaje.altitudGga
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Las reglas del dueño que el compilador no cuida. */
class PantallasTest {
    private val fuentes = File("src/main").walk().filter { it.extension in setOf("kt", "xml") }.toList()

    @Test
    fun `nada se desliza y nada tapa la barra del radio`() {
        assertTrue(fuentes.size > 20)
        val no = Regex("ScrollView|RecyclerView|ListView|GridView|ViewPager|ScrollingMovementMethod|IMMERSIVE|FLAG_FULLSCREEN|Fullscreen")
        assertEquals(emptyList<String>(), fuentes.filter { no.containsMatchIn(it.readText()) }.map { it.name })
    }

    @Test
    fun `cero verde`() {
        val verdes = fuentes.flatMap { f ->
            Regex("(?:#|0x)([0-9A-Fa-f]{8}|[0-9A-Fa-f]{6})\\b").findAll(f.readText()).map { it.groupValues[1].takeLast(6).toInt(16) }
                .filter { c -> val r = c shr 16 and 255; val g = c shr 8 and 255; val b = c and 255; g > r + 12 && g > b + 12 }
                .map { "${f.name}: %06X".format(it) }
        }
        assertEquals(emptyList<String>(), verdes)
    }

    @Test
    fun `el VTEC no parpadea ni se inventa`() {
        val v = Vtec()
        assertEquals(listOf(false, true, true, false, null, false), listOf(3300.0, 3400.0, 3300.0, 3200.0, null, 3300.0).map { v.activo(it, 3400) })
    }

    @Test
    fun `altitud del mar segun el GPS`() {
        assertEquals(1502.3, altitudGga("\$GNGGA,141233.00,1438.0940,N,09030.4140,W,1,08,1.0,1502.3,M,-4.1,M,,*5A\r\n")!!, 0.0)
        assertNull("sin posición", altitudGga("\$GPGGA,141233.00,,,,,0,00,99.9,,M,,M,,*5A"))
        assertNull(altitudGga("\$GPRMC,141233.00,A,1438.0940,N,09030.4140,W,0.0,0.0,191226,,*5A"))
    }

    @Test
    fun `el voltaje apoya pero las RPM mandan`() {
        val v = VoltajeMotor()
        assertNull(v.girando(0))
        for (t in 1L..3) v.anotar(12.6, t * 1000)
        assertEquals(false, v.girando(4000))
        assertNull("viejo", v.girando(400_000))
        v.anotar(14.4, 5000); assertNull("uno solo no alcanza", v.girando(5000))
        v.anotar(14.4, 6000); v.anotar(14.5, 7000); assertEquals(true, v.girando(7000))
        assertEquals(false, MotorEncendido.apagado(800, 1_000, false))
        assertEquals(true, MotorEncendido.apagado(0, 1_000, null))
        assertEquals("perder el OBD no es apagar", false, MotorEncendido.apagado(null, null, null))
    }
}
