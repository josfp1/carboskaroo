package com.bikedate.carbos

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.widget.RemoteViews
import io.hammerhead.karooext.extension.DataTypeImpl
import io.hammerhead.karooext.internal.Emitter
import io.hammerhead.karooext.internal.ViewEmitter
import io.hammerhead.karooext.models.DataPoint
import io.hammerhead.karooext.models.DataType
import io.hammerhead.karooext.models.StreamState
import io.hammerhead.karooext.models.UpdateGraphicConfig
import io.hammerhead.karooext.models.ViewConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlin.math.min

/**
 * Campo grafico "Carbos": anillo de reserva (verde > 60 %, naranja 30-60 %, rojo < 30 %),
 * tiempo restante y 4 datos (comido, ritmo g/h, quemado, ultima toma).
 */
class CarbosDataType(extension: String) : DataTypeImpl(extension, "carbos") {

    // Valor numerico (% de reserva), por si se quiere usar en otro sitio
    override fun startStream(emitter: Emitter<StreamState>) {
        val job = CoroutineScope(Dispatchers.IO).launch {
            CarbosState.estado.collect { e ->
                emitter.onNext(
                    StreamState.Streaming(
                        DataPoint(dataTypeId, values = mapOf(DataType.Field.SINGLE to e.pct.toDouble())),
                    ),
                )
            }
        }
        emitter.setCancellable { job.cancel() }
    }

    override fun startView(context: Context, config: ViewConfig, emitter: ViewEmitter) {
        emitter.onNext(UpdateGraphicConfig(showHeader = false))
        val w = config.viewSize.first.coerceAtLeast(50)
        val h = config.viewSize.second.coerceAtLeast(50)

        // redibuja al cambiar el estado y cada segundo (para que desaparezca el aviso "+xx g")
        val reloj = flow {
            while (true) {
                emit(Unit)
                delay(1000)
            }
        }
        Temas.cargar(context)
        val job = CoroutineScope(Dispatchers.IO).launch {
            combine(CarbosState.estado, reloj) { e, _ -> e }.collect { e ->
                val estado = if (config.preview) ejemplo() else e
                val rv = RemoteViews(context.packageName, R.layout.carbos_view)
                // version de dia y de noche; el Karoo muestra la que toca segun su modo
                synchronized(this@CarbosDataType) {
                    tema = Temas.DIA
                    rv.setImageViewBitmap(R.id.imagen_dia, dibujar(w, h, estado))
                    tema = Temas.NOCHE
                    rv.setImageViewBitmap(R.id.imagen_noche, dibujar(w, h, estado))
                }
                // Toque sobre el campo = +20 g (si el Karoo pasa el toque a la extension)
                val toque = PendingIntent.getBroadcast(
                    context, 0, Intent(context, TapReceiver::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                rv.setOnClickPendingIntent(R.id.imagen_dia, toque)
                rv.setOnClickPendingIntent(R.id.imagen_noche, toque)
                emitter.updateView(rv)
            }
        }
        emitter.setCancellable { job.cancel() }
    }

    private fun ejemplo() = CarbosState.Estado(
        reserva = Cfg.RESERVA_G * 0.72,
        comido = 140,
        quemado = 266.0,
        ritmoQuema = 0.035,
        tiempoMs = 2 * 3600_000L,
        ultimaTomaMs = 2 * 3600_000L - 12 * 60_000L,
    )

    // ---------- Dibujo ----------

    @Volatile private var tema = Temas.DIA
    private val negro: Int get() = tema.texto
    private val gris: Int get() = tema.suave
    private val grisLinea: Int get() = tema.linea

    private fun colorAnillo(pct: Int) = when {
        pct > 60 -> 0xFF1E8E3E.toInt()
        pct >= 30 -> 0xFFF08A00.toInt()
        else -> 0xFFD93025.toInt()
    }

    private fun texto(tam: Float, negrita: Boolean = true, color: Int = negro) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        textSize = tam
        textAlign = Paint.Align.CENTER
        typeface = if (negrita) Temas.negrita() else Temas.media()
    }

    private fun textoRestante(e: CarbosState.Estado): String {
        if (e.ritmoQuema < 0.003) return "--"
        val min = (e.reserva / e.ritmoQuema / 60.0).toInt()
        if (min >= 600) return "+10 h"
        return if (min >= 60) "~ ${min / 60} h ${"%02d".format(min % 60)} min" else "~ $min min"
    }

    private fun textoRitmo(e: CarbosState.Estado): String =
        if (e.tiempoMs < 10 * 60_000L) "--" else (e.comido * 3_600_000.0 / e.tiempoMs).toInt().toString()

    private fun textoUltima(e: CarbosState.Estado): String =
        e.ultimaTomaMs?.let { ((e.tiempoMs - it) / 60_000L).toString() } ?: "--"

    fun dibujar(w: Int, h: Int, e: CarbosState.Estado): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        // esquinas redondeadas como los campos nativos del Karoo
        c.clipPath(Path().apply { addRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), 14f, 14f, Path.Direction.CW) })
        c.drawColor(tema.fondo)
        if (h >= w * 0.9f) dibujarAlto(c, w.toFloat(), h.toFloat(), e) else dibujarAncho(c, w.toFloat(), h.toFloat(), e)
        if (SystemClock.elapsedRealtime() < e.avisoHasta) dibujarAviso(c, w.toFloat(), h.toFloat(), e.ultimaCantidad)
        return bmp
    }

    private fun anillo(c: Canvas, cx: Float, cy: Float, r: Float, e: CarbosState.Estado) {
        val grosor = r * 0.22f
        val oval = RectF(cx - r, cy - r, cx + r, cy + r)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = grosor
        }
        p.color = gris
        c.drawArc(oval, 0f, 360f, false, p)
        if (e.pct > 0) {
            p.color = colorAnillo(e.pct)
            c.drawArc(oval, -90f, 360f * e.pct / 100f, false, p)
        }
        val num = texto(r * 0.62f)
        c.drawText("${e.pct}%", cx, cy + r * 0.12f, num)
        c.drawText("RESERVA", cx, cy + r * 0.45f, texto(r * 0.17f))
    }

    private fun celda(c: Canvas, cx: Float, top: Float, alto: Float, etiqueta: String, valor: String, sub: String) {
        val tl = alto * 0.18f
        val tv = alto * 0.34f
        val total = tl + tv + tl + alto * 0.08f
        var y = top + (alto - total) / 2f + tl
        c.drawText(etiqueta, cx, y, texto(tl))
        y += tv + alto * 0.04f
        c.drawText(valor, cx, y, texto(tv))
        y += tl + alto * 0.04f
        c.drawText(sub, cx, y, texto(tl, negrita = false))
    }

    // Campo alto (media pantalla o pantalla completa): anillo arriba y rejilla 2 x 2
    private fun dibujarAlto(c: Canvas, w: Float, h: Float, e: CarbosState.Estado) {
        val tt = h * 0.045f
        c.drawText("CARBOS", w / 2, tt + 6, texto(tt))
        val r = min(w * 0.30f, h * 0.18f)
        val cy = tt + 16 + r * 1.15f
        anillo(c, w / 2, cy, r, e)
        var y = cy + r * 1.15f + h * 0.05f
        c.drawText(textoRestante(e), w / 2, y, texto(h * 0.05f))
        y += h * 0.035f
        c.drawText("a la intensidad actual", w / 2, y, texto(h * 0.028f, negrita = false))
        y += h * 0.025f
        val fila = (h - y - 4) / 2f
        val linea = Paint().apply { color = grisLinea; strokeWidth = 2f }
        c.drawLine(10f, y, w - 10f, y, linea)
        c.drawLine(10f, y + fila, w - 10f, y + fila, linea)
        celda(c, w * 0.25f, y, fila, "COMIDO", "${e.comido} g", "total")
        celda(c, w * 0.75f, y, fila, "RITMO", textoRitmo(e), "g/h  obj ${Cfg.OBJETIVO_GH}")
        celda(c, w * 0.25f, y + fila, fila, "QUEMADO", "${e.quemado.toInt()} g", "estimado")
        celda(c, w * 0.75f, y + fila, fila, "ULTIMA TOMA", textoUltima(e), "min")
    }

    // Campo ancho y bajo: anillo a la izquierda y datos a la derecha
    private fun dibujarAncho(c: Canvas, w: Float, h: Float, e: CarbosState.Estado) {
        val r = min(h * 0.40f, w * 0.18f)
        anillo(c, r * 1.25f, h / 2, r, e)
        val x0 = r * 2.6f
        val cx = x0 + (w - x0) / 2
        val tf = h * 0.13f
        var y = h * 0.20f
        c.drawText(textoRestante(e), cx, y, texto(tf))
        y += h * 0.22f
        val izq = x0 + (w - x0) * 0.25f
        val der = x0 + (w - x0) * 0.75f
        c.drawText("COMIDO ${e.comido} g", izq, y, texto(h * 0.10f))
        c.drawText("RITMO ${textoRitmo(e)} g/h", der, y, texto(h * 0.10f))
        y += h * 0.25f
        c.drawText("QUEMADO ${e.quemado.toInt()} g", izq, y, texto(h * 0.10f))
        c.drawText("ULTIMA ${textoUltima(e)} min", der, y, texto(h * 0.10f))
    }

    // Etiqueta verde pequena arriba: "+20 g"
    private fun dibujarAviso(c: Canvas, w: Float, h: Float, gramos: Int) {
        val t = texto(min(h * 0.06f, 40f), color = Color.WHITE)
        val txt = "+$gramos g"
        val bw = t.measureText(txt) + 40f
        val bh = t.textSize * 1.6f
        val rect = RectF((w - bw) / 2, 4f, (w + bw) / 2, 4f + bh)
        c.drawRoundRect(rect, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1E8E3E.toInt() })
        c.drawText(txt, w / 2, rect.centerY() + t.textSize * 0.35f, t)
    }
}
