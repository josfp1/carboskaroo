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
import io.hammerhead.karooext.KarooSystemService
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
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min

/**
 * Campo grafico "Carbos": anillo de reserva (verde > 60 %, naranja 30-60 %, rojo < 30 %),
 * tiempo restante y 4 datos (comido, ritmo g/h, quemado, ultima toma).
 */
class CarbosDataType(extension: String, private val karooSystem: KarooSystemService? = null) : DataTypeImpl(extension, "carbos") {

    @Volatile private var velMedia: Double? = null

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
        val scope = CoroutineScope(Dispatchers.IO)
        scope.launch {
            karooSystem?.streamDataFlow(DataType.Type.AVERAGE_SPEED)?.collect { st ->
                velMedia = (st as? StreamState.Streaming)?.dataPoint?.singleValue?.times(3.6)
            }
        }
        val job = scope.launch {
            combine(CarbosState.estado, reloj) { e, _ -> e }.collect { e ->
                val estado = if (config.preview) ejemplo() else e
                val rv = RemoteViews(context.packageName, R.layout.carbos_view)
                // modo dia / noche del Karoo
                synchronized(this@CarbosDataType) {
                    tema = Temas.de(context)
                    rv.setImageViewBitmap(R.id.imagen, dibujar(w, h, estado))
                }
                // Toque sobre el campo = +20 g (si el Karoo pasa el toque a la extension)
                val toque = PendingIntent.getBroadcast(
                    context, 0, Intent(context, TapReceiver::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                rv.setOnClickPendingIntent(R.id.imagen, toque)
                emitter.updateView(rv)
            }
        }
        emitter.setCancellable { job.cancel(); scope.cancel() }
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
        val alto = h >= w * 0.9f
        if (alto) dibujarAlto(c, w.toFloat(), h.toFloat(), e) else dibujarAncho(c, w.toFloat(), h.toFloat(), e)
        if (SystemClock.elapsedRealtime() < e.avisoHasta) dibujarAviso(c, w.toFloat(), h.toFloat(), e.ultimaCantidad)
        if (!alto) Temas.borde(c, RectF(0f, 0f, w.toFloat(), h.toFloat()), 14f, tema)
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

    private fun minutosRestantes(e: CarbosState.Estado): Double? =
        if (e.ritmoQuema < 0.003) null else e.reserva / e.ritmoQuema / 60.0

    private fun textoTiempoCorto(e: CarbosState.Estado): String {
        val m = minutosRestantes(e)?.toInt()?.coerceAtMost(599) ?: return "--"
        return "${m / 60}:${"%02d".format(m % 60)}"
    }

    private fun textoKm(e: CarbosState.Estado): String {
        val m = minutosRestantes(e) ?: return "--"
        val v = velMedia ?: return "--"
        if (v < 3) return "--"
        return (m / 60.0 * v).coerceAtMost(999.0).toInt().toString()
    }

    /** Tarjeta redondeada (fondo del tema y borde fino) */
    private fun tarjeta(c: Canvas, r: RectF) {
        c.drawRoundRect(r, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tema.fondo })
        Temas.borde(c, r, 14f, tema)
    }

    /** Numero (con unidad pequena) centrado en la caja, lo mas grande que quepa */
    private fun numero(c: Canvas, cx: Float, cy: Float, ancho: Float, alto: Float, txt: String, unidad: String, muestra: String, color: Int) {
        val up = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = negro; textSize = max(14f, alto * 0.28f); typeface = Temas.negrita() }
        val uw = if (unidad.isEmpty()) 0f else up.measureText(unidad) + 4f
        val np = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; typeface = Temas.negrita(); textSize = alto * 1.3f }
        while ((np.measureText(muestra) > ancho - uw || np.textSize * 0.72f > alto) && np.textSize > 10f) np.textSize -= 2f
        val nw = np.measureText(txt)
        val x0 = cx - (nw + uw) / 2
        val base = cy + np.textSize * 0.36f
        c.drawText(txt, x0, base, np)
        if (uw > 0) c.drawText(unidad, x0 + nw + 4f, base, up)
    }

    private fun leyenda(c: Canvas, txt: String, cx: Float, y: Float, tam: Float) {
        c.drawText(txt, cx, y, texto(tam, color = tema.etiqueta))
    }

    // Campo alto (estilo Hammerhead): 3 casillas arriba, anillo en el centro, 4 datos abajo
    private fun dibujarAlto(c: Canvas, w: Float, h: Float, e: CarbosState.Estado) {
        val g = 6f
        c.drawColor(tema.hueco)
        val col = colorAnillo(e.pct)
        val tl = max(13f, min(h * 0.022f, 20f))          // tamano de las leyendas
        val altoArriba = h * 0.13f
        val fila = h * 0.195f
        val yAn = altoArriba + g
        val yRej = h - 2 * fila - g
        val altoAn = yRej - g - yAn

        // 3 casillas
        val cw3 = (w - 2 * g) / 3
        val casillas = listOf(
            Triple("TIEMPO RESTANTE", textoTiempoCorto(e), ""),
            Triple("KM RESTANTES", textoKm(e), "km"),
            Triple("GRAMOS", e.reserva.toInt().toString(), "g"),
        )
        val muestras = listOf("8:88", "88", "888")
        for (k in 0 until 3) {
            val x = k * (cw3 + g)
            val r = RectF(x, 0f, x + cw3, altoArriba)
            tarjeta(c, r)
            val cortas = listOf("TIEMPO", "KM", "GRAMOS")
            val lp = texto(tl, color = tema.etiqueta)
            val et = if (lp.measureText(casillas[k].first) <= cw3 - 8) casillas[k].first else cortas[k]
            leyenda(c, et, r.centerX(), tl * 1.25f, tl)
            val color = if (k < 2) col else negro
            numero(c, r.centerX(), tl * 1.5f + (altoArriba - tl * 1.5f) / 2, cw3 * 0.9f, (altoArriba - tl * 1.5f) * 0.8f,
                casillas[k].second, casillas[k].third, muestras[k], color)
        }

        // anillo
        val ra = RectF(0f, yAn, w, yAn + altoAn)
        tarjeta(c, ra)
        val r = min(w * 0.32f, altoAn * 0.40f)
        val cx = w / 2
        val cy = ra.centerY()
        val grosor = r * 0.19f
        val oval = RectF(cx - r, cy - r, cx + r, cy + r)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = grosor; color = gris }
        c.drawArc(oval, 0f, 360f, false, p)
        if (e.pct > 0) {
            p.color = col
            c.drawArc(oval, -90f, 360f * e.pct / 100f, false, p)
        }
        numero(c, cx, cy - r * 0.08f, (r - grosor) * 1.5f, r * 0.62f, e.pct.toString(), "%", "100", negro)
        leyenda(c, "RESERVA", cx, cy + r * 0.55f, max(tl, r * 0.13f))

        // 4 datos
        val cw2 = (w - g) / 2
        val rit = textoRitmo(e)
        val colRit = if ((rit.toIntOrNull() ?: 0) >= Cfg.OBJETIVO_GH) 0xFF1E8E3E.toInt() else negro
        val datos = listOf(
            listOf("COMIDO", "${e.comido}", "g"),
            listOf("RITMO", rit, "g/h"),
            listOf("QUEMADO", "${e.quemado.toInt()}", "g"),
            listOf("ULTIMA TOMA", textoUltima(e), "min"),
        )
        for (k in 0 until 4) {
            val x = (k % 2) * (cw2 + g)
            val y = yRej + (k / 2) * (fila + g)
            val rr = RectF(x, y, x + cw2, y + fila)
            tarjeta(c, rr)
            leyenda(c, datos[k][0], rr.centerX(), y + tl * 1.4f, tl)
            val top = y + tl * 1.8f
            numero(c, rr.centerX(), top + (fila - tl * 1.8f) / 2, cw2 * 0.9f, (fila - tl * 1.8f) * 0.8f,
                datos[k][1], datos[k][2], "888", if (k == 1) colRit else negro)
        }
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
