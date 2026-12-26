package com.nonosky.fitdash.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.nonosky.fitdash.Vivo
import com.nonosky.fitdash.config.Ajustes
import com.nonosky.fitdash.viaje.Gasolina
import com.nonosky.fitdash.datos.Punto
import com.nonosky.fitdash.datos.Viaje
import com.nonosky.fitdash.mapa.Mapa
import org.mapsforge.core.graphics.Style
import org.mapsforge.core.model.BoundingBox
import org.mapsforge.core.model.Dimension
import org.mapsforge.core.model.LatLong
import org.mapsforge.core.model.MapPosition
import org.mapsforge.core.util.LatLongUtils
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.android.util.AndroidUtil
import org.mapsforge.map.android.view.MapView
import org.mapsforge.map.layer.overlay.Marker
import org.mapsforge.map.layer.overlay.Polyline
import org.mapsforge.map.layer.renderer.TileRendererLayer
import org.mapsforge.map.reader.MapFile
import org.mapsforge.map.rendertheme.internal.MapsforgeThemes

/** Un recorrido, o un punto suelto (una carga de gasolina), sobre el mapa sin internet. */
class MapaActivity : Pantalla() {
    override val titulo get() = intent.getStringExtra(TITULO) ?: "RECORRIDO"
    private lateinit var marco: FrameLayout
    private lateinit var datos: LinearLayout
    private var mapa: MapView? = null
    private var puntos: List<LatLong>? = null

    override fun construir() {
        marco = FrameLayout(this).apply { background = caja(TARJETA) }
        marco.addView(texto("Preparando el mapa…", 22, APAGADO).apply { gravity = Gravity.CENTER })
        cuerpo.addView(marco, lp(0, MATCH_PARENT, 2.6f, der = 12))
        datos = tarjeta()
        cuerpo.addView(datos, lp(0, MATCH_PARENT, 1f))

        if (!intent.hasExtra(VIAJE)) {
            datos.addView(texto(intent.getStringExtra(DETALLE).orEmpty(), 21, TINTA).apply { setLineSpacing(0f, 1.3f) })
            puntos = listOf(LatLong(intent.getDoubleExtra(LAT, 0.0), intent.getDoubleExtra(LON, 0.0)))
            return
        }
        val id = intent.getLongExtra(VIAJE, 0)
        consultar({ r ->
            val v = r.viaje(id)
            Triple(v, r.puntos(id), v?.let { Gasolina.gasto(r, it, Gasolina.resumen(r, Ajustes.tanque(this)), Ajustes.precio(this)) })
        }) { (v, p, g) ->
            v?.let { pintar(it, p, g) }
            puntos = p.map { LatLong(it.lat, it.lon) }
        }
    }

    /** Espera al mapa y a los puntos, lo que tarde mas. */
    override fun refrescar() {
        val p = puntos ?: return
        if (mapa != null) return
        val archivo = Mapa.listo
        if (archivo != null) mostrar(MapFile(archivo), p)
        else Mapa.fallo?.let { marco.removeAllViews(); marco.addView(texto(it, 21, ROJO)) }
    }

    private fun pintar(v: Viaje, p: List<Punto>, g: Gasolina.Gasto?) {
        val dur = (v.finMs ?: Vivo.reloj.ahora()) - v.inicioMs
        datos.addView(rotulo("Gasto del recorrido"))
        datos.addView(texto(g?.cent?.let { "≈ ${quetzales(it)}" } ?: g?.texto ?: "--", 40, ACENTO, true))
        datos.addView(renglon("Gasolina", g?.texto ?: "sin datos"))
        datos.addView(renglon("Rindió", g?.kmPorGalon?.let { "≈ %.0f km/gal".format(java.util.Locale.US, it) } ?: "--"))
        g?.detenidoGal?.let { datos.addView(renglon("Detenido", "≈ %.2f gal".format(java.util.Locale.US, it) + g.detenidoCent?.let { c -> " · ${quetzales(c)}" }.orEmpty())) }
        datos.addView(texto(if (g == null) "Faltan datos del motor." else g.como.replaceFirstChar { it.uppercase() } + if (g.cent == null) ". Falta el precio: ponelo en GASOLINA." else ".", 16, APAGADO))
        datos.addView(rotulo(fecha(v.inicioMs)), lp(MATCH_PARENT, WRAP_CONTENT, arr = 4))
        datos.addView(renglon("Horario", "${hora(v.inicioMs)} a ${v.finMs?.let(::hora) ?: "ahora"}"))
        datos.addView(renglon("Distancia", km(v.distM)))
        datos.addView(renglon("Duración", duracion(dur)))
        datos.addView(renglon("km/h promedio", if (dur < 60_000) "--" else "%.0f".format(v.distM / dur * 3600)))
        datos.addView(renglon("km/h máxima", v.velMaxKmh?.let { "%.0f".format(it) } ?: "--"))
        datos.addView(renglon("Motor encendido", if (v.medidoMs == 0L) "--" else duracion(v.medidoMs)))
        if (v.estimadoMs > 0) datos.addView(renglon("Motor, estimado", "≈ ${duracion(v.estimadoMs)}", AMBAR))
        val notas = listOfNotNull(
            RecorridosActivity.notas(v).ifEmpty { null },
            "Este viaje no tiene posición del GPS.".takeIf { p.isEmpty() },
        ).joinToString("\n")
        if (notas.isNotEmpty()) datos.addView(texto(notas, 17, AMBAR), lp(MATCH_PARENT, WRAP_CONTENT, arr = 10))
    }

    private fun mostrar(archivo: MapFile, p: List<LatLong>) {
        AndroidGraphicFactory.createInstance(application)
        val mv = MapView(this)
        mapa = mv
        mv.setBuiltInZoomControls(false)
        mv.mapScaleBar.isVisible = true
        mv.setZoomLevelMin(7); mv.setZoomLevelMax(19)
        val cache = AndroidUtil.createTileCache(this, "mosaicos", mv.model.displayModel.tileSize, 1f, mv.model.frameBufferModel.overdrawFactor)
        mv.layerManager.layers.add(
            TileRendererLayer(cache, archivo, mv.model.mapViewPosition, AndroidGraphicFactory.INSTANCE)
                .apply { setXmlRenderTheme(MapsforgeThemes.DEFAULT) },
        )
        if (p.size > 1) {
            val pintura = AndroidGraphicFactory.INSTANCE.createPaint().apply {
                setColor(0xFFD0342C.toInt()); setStrokeWidth(px(5).toFloat()); setStyle(Style.STROKE)
            }
            mv.layerManager.layers.add(Polyline(pintura, AndroidGraphicFactory.INSTANCE).apply { addPoints(p) })
        }
        p.firstOrNull()?.let { marca(mv, it, ACENTO) }
        if (p.size > 1) marca(mv, p.last(), 0xFFB71C1C.toInt())

        marco.removeAllViews()
        marco.addView(mv, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        marco.addView(texto(Mapa.ATRIBUCION, 13, 0xFF202020.toInt()).apply {
            setBackgroundColor(0xCCFFFFFF.toInt()); setPadding(px(6), px(3), px(6), px(3))
        }, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.END))
        val zoom = columna()
        zoom.addView(boton("+", TINTA, 34) { mv.model.mapViewPosition.zoomIn() }, lp(64, 64, abajo = 8))
        zoom.addView(boton("−", TINTA, 34) { mv.model.mapViewPosition.zoomOut() }, lp(64, 64))
        marco.addView(zoom, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.END).apply { setMargins(0, px(10), px(10), 0) })

        mv.post {
            val pos = mv.model.mapViewPosition
            pos.mapPosition = when (p.size) {
                0 -> MapPosition(LatLong(14.6349, -90.5069), 12)
                1 -> MapPosition(p[0], 16)
                else -> {
                    val caja = BoundingBox(p).extendMargin(1.2f)
                    val z = LatLongUtils.zoomForBounds(Dimension(mv.width, mv.height), caja, mv.model.displayModel.tileSize)
                    MapPosition(caja.centerPoint, minOf(z.toInt(), 17).toByte())
                }
            }
        }
    }

    private fun marca(mv: MapView, donde: LatLong, color: Int) {
        val lado = px(26)
        val b = Bitmap.createBitmap(lado, lado, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val t = Paint(Paint.ANTI_ALIAS_FLAG)
        t.color = 0xFFFFFFFF.toInt(); c.drawCircle(lado / 2f, lado / 2f, lado / 2f, t)
        t.color = color; c.drawCircle(lado / 2f, lado / 2f, lado * 0.36f, t)
        mv.layerManager.layers.add(Marker(donde, AndroidGraphicFactory.convertToBitmap(BitmapDrawable(resources, b)), 0, 0))
    }

    override fun onDestroy() {
        mapa?.destroyAll()
        super.onDestroy()
    }

    companion object {
        const val VIAJE = "viaje"
        const val LAT = "lat"
        const val LON = "lon"
        const val TITULO = "titulo"
        const val DETALLE = "detalle"
    }
}
