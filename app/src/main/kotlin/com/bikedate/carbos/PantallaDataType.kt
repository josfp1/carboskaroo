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
import io.hammerhead.karooext.models.DataType
import io.hammerhead.karooext.models.StreamState
import io.hammerhead.karooext.models.UpdateGraphicConfig
import io.hammerhead.karooext.models.UserProfile
import io.hammerhead.karooext.models.ViewConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min

/**
 * "Pantalla Bike Date": un solo campo a pantalla completa (igual que en el Edge 1050,
 * sin la franja de hora/bateria porque el Karoo ya la lleva).
 *  FC | Potencia 3 s + W/kg | Cadencia | Pendiente + Velocidad | Marcha + Relacion | franja de Carbos (comparte el deposito con el campo Carbos).
 * Tocar la franja de carbos = +20 g.
 */
class PantallaDataType(
    private val karooSystem: KarooSystemService,
    extension: String,
) : DataTypeImpl(extension, "pantalla") {

    override fun startStream(emitter: Emitter<StreamState>) {
        emitter.onNext(StreamState.NotAvailable)
    }

    /** Ultimos valores recibidos de cada dato */
    private class Datos {
        val v = ConcurrentHashMap<String, Double>()
        @Volatile var marchas = Marchas.Lectura()
        fun get(k: String): Double? = v[k]
    }

    private val tipos = listOf(
        DataType.Type.HEART_RATE,
        DataType.Type.SMOOTHED_3S_AVERAGE_POWER,
        DataType.Type.CADENCE,
        DataType.Type.AVERAGE_CADENCE,
        DataType.Type.MAX_CADENCE,
        DataType.Type.SPEED,
        DataType.Type.AVERAGE_SPEED,
        DataType.Type.ELEVATION_GRADE,
    )

    override fun startView(context: Context, config: ViewConfig, emitter: ViewEmitter) {
        emitter.onNext(UpdateGraphicConfig(showHeader = false))
        val w = config.viewSize.first.coerceAtLeast(100)
        val h = config.viewSize.second.coerceAtLeast(100)
        val franja = (h * 0.058f).toInt().coerceAtLeast(28)
        val d = if (config.preview) ejemplo() else Datos()

        Temas.cargar(context)
        Cfg.init(context)
        val scope = CoroutineScope(Dispatchers.IO)
        if (!config.preview) {
            for (t in tipos) {
                scope.launch {
                    karooSystem.streamDataFlow(t).collect { st ->
                        val x = (st as? StreamState.Streaming)?.dataPoint?.singleValue
                        if (x != null) d.v[t] = x else d.v.remove(t)
                    }
                }
            }
            scope.launch { Marchas.flujo(karooSystem).collect { d.marchas = it } }
            scope.launch {
                karooSystem.consumerFlow<UserProfile>().collect { p -> Cfg.perfil(p) }
            }
        }
        scope.launch {
            val toque = PendingIntent.getBroadcast(
                context, 0, Intent(context, TapReceiver::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            while (isActive) {
                val e = if (config.preview) ejemploCarbos() else CarbosState.estado.value
                val rv = RemoteViews(context.packageName, R.layout.pantalla_view)
                // modo dia / noche del Karoo
                synchronized(this@PantallaDataType) {
                    T = Temas.de(context)
                    rv.setImageViewBitmap(R.id.datos, dibujarDatos(w, h - franja, d))
                    rv.setImageViewBitmap(R.id.franja, dibujarFranja(w, franja, e))
                }
                // solo la franja de abajo suma carbos
                rv.setOnClickPendingIntent(R.id.franja, toque)
                emitter.updateView(rv)
                delay(1000)
            }
        }
        emitter.setCancellable { scope.cancel() }
    }

    private fun ejemplo() = Datos().apply {
        v[DataType.Type.HEART_RATE] = 122.0
        v[DataType.Type.SMOOTHED_3S_AVERAGE_POWER] = 138.0
        v[DataType.Type.CADENCE] = 92.0
        v[DataType.Type.AVERAGE_CADENCE] = 75.0
        v[DataType.Type.MAX_CADENCE] = 99.0
        v[DataType.Type.SPEED] = 18.1 / 3.6
        v[DataType.Type.AVERAGE_SPEED] = 22.4 / 3.6
        v[DataType.Type.ELEVATION_GRADE] = 4.3
        marchas = Marchas.Lectura(Marchas.Lado(1, 38, 1), Marchas.Lado(6, 21, 12))
    }

    private fun ejemploCarbos() = CarbosState.Estado(reserva = 324.0, ritmoQuema = 0.064)

    // ================= Dibujo =================

    private val PAL = intArrayOf(0xFFBFE3F5.toInt(), 0xFFB6EBC0.toInt(), 0xFFFFE866.toInt(), 0xFFFF9F40.toInt(),
        0xFFE0453A.toInt(), 0xFF6B4226.toInt(), 0xFF8E3FA8.toInt())
    @Volatile private var T = Temas.DIA
    private val VERDE = 0xFF1E8E3E.toInt()
    private val C_AZUL = 0xFF5BB8E8.toInt()
    private val C_VERDE = 0xFF3DBE5A.toInt()
    private val C_NARANJA = 0xFFFF9F40.toInt()

    private var tamEtq = 18f
    private val RADIO = 14f
    private val HUECO = 6f

    /** Tarjeta con esquinas redondeadas: rellena el fondo y dibuja el contenido recortado */
    private inline fun tarjeta(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, bg: Int,
                               cuerpo: (Float, Float, Float, Float) -> Unit) {
        val r = RectF(x0, y0, x1, y1)
        c.save()
        c.clipPath(Path().apply { addRoundRect(r, RADIO, RADIO, Path.Direction.CW) })
        c.drawColor(bg)
        cuerpo(r.left, r.top, r.width(), r.height())
        c.restore()
        Temas.borde(c, r, RADIO, T)
    }

    private fun pintura(tam: Float, color: Int = T.texto, negrita: Boolean = true) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        textSize = tam
        typeface = if (negrita) Temas.negrita() else Temas.media()
    }

    /** Mezcla el color c con el fondo de la tarjeta (segmentos apagados de la barra) */
    private fun apagar(c: Int, f: Float): Int {
        val b = T.fondo
        fun m(x: Int, y: Int) = (x + (y - x) * f).toInt()
        return Color.rgb(m(Color.red(c), Color.red(b)), m(Color.green(c), Color.green(b)), m(Color.blue(c), Color.blue(b)))
    }

    private fun relleno(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }

    private fun zona(v: Double, lim: IntArray): Int = lim.count { v >= it }

    private fun lin(v: Double) = if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)

    private fun contraste(c: Int): Int {
        val l = 0.2126 * lin(Color.red(c) / 255.0) + 0.7152 * lin(Color.green(c) / 255.0) + 0.0722 * lin(Color.blue(c) / 255.0)
        return if ((l + 0.05) / 0.05 > 1.5 * 1.05 / (l + 0.05)) Color.BLACK else Color.WHITE
    }

    private fun aclarar(c: Int, f: Float): Int {
        fun m(x: Int) = (x + (255 - x) * f).toInt()
        return Color.rgb(m(Color.red(c)), m(Color.green(c)), m(Color.blue(c)))
    }

    private fun colorRampa(g: Double) = when {
        g <= -2 -> 0xFF2F80D1.toInt()
        g < 2 -> 0xFF9E9E9E.toInt()
        g < 5 -> 0xFF2EA043.toInt()
        g < 8 -> 0xFFF2C200.toInt()
        g < 11 -> 0xFFF57C00.toInt()
        g < 15 -> 0xFFD32F2F.toInt()
        else -> 0xFF7B1FA2.toInt()
    }

    private fun f1(v: Double?) = v?.let { String.format(Locale.US, "%.1f", it) } ?: "--"
    private fun n0(v: Double?) = v?.let { Math.round(it).toString() } ?: "--"

    private fun tiempo(ms: Double?): String {
        if (ms == null) return "--"
        val s = (ms / 1000).toLong()
        val hh = s / 3600
        val mm = (s % 3600) / 60
        return if (hh > 0) "$hh:${"%02d".format(mm)}" else "$mm:${"%02d".format(s % 60)}"
    }

    private fun dibujarDatos(w: Int, h: Int, d: Datos): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val wf = w.toFloat()
        tamEtq = (h * 0.026f).coerceIn(14f, 26f)

        // tarjetas redondeadas como los campos nativos; el hueco queda transparente
        val pesos = floatArrayOf(128f, 136f, 160f, 140f, 124f)
        val total = pesos.sum()
        // fondo entre tarjetas (gris como la pagina del Karoo); esquinas de arriba redondeadas
        c.save()
        c.clipPath(Path().apply {
            addRoundRect(RectF(0f, 0f, wf, h.toFloat()), floatArrayOf(RADIO, RADIO, RADIO, RADIO, 0f, 0f, 0f, 0f), Path.Direction.CW)
        })
        c.drawColor(T.hueco)
        c.restore()
        val ys = FloatArray(6)
        var acum = 0f
        for (i in 0 until 5) { ys[i] = acum * h / total; acum += pesos[i] }
        ys[5] = h.toFloat()
        val mitad = wf / 2
        val g2 = HUECO / 2
        fun fin(i: Int) = ys[i + 1] - HUECO

        val fc = d.get(DataType.Type.HEART_RATE)
        val bgF = if (fc != null) PAL[min(zona(fc, Cfg.ZONAS_FC), 4)] else T.fondo
        val fgF = if (fc != null) contraste(bgF) else T.texto
        val etF = if (fc != null) etiquetaSobre(fgF) else T.etiqueta
        tarjeta(c, 0f, ys[0], wf, fin(0), bgF) { x, y, cw, ch ->
            val lh = etiqueta(c, x, y, cw, "FC", 1, etF)
            valor(c, x, y + lh, cw, ch - lh, n0(fc), "", "188", fgF)
        }

        val pot = d.get(DataType.Type.SMOOTHED_3S_AVERAGE_POWER)
        val bgP = if (pot != null) PAL[zona(pot, Cfg.ZONAS_W)] else T.fondo
        val fgP = if (pot != null) contraste(bgP) else T.texto
        val etP = if (pot != null) etiquetaSobre(fgP) else T.etiqueta
        val corte = wf * 0.6f
        tarjeta(c, 0f, ys[1], corte - g2, fin(1), bgP) { x, y, cw, ch ->
            val lh = etiqueta(c, x, y, cw, "3S POTENCIA", 2, etP)
            valor(c, x, y + lh, cw, ch - lh, n0(pot), "w", "888", fgP)
        }
        tarjeta(c, corte + g2, ys[1], wf, fin(1), bgP) { x, y, cw, ch ->
            val lh = etiqueta(c, x, y, cw, "W/KG", 2, etP)
            val wkg = pot?.let { String.format(Locale.US, "%.1f", it / Cfg.PESO_KG) } ?: "--"
            valor(c, x, y + lh, cw, ch - lh, wkg, "", "8.8", fgP)
        }

        tarjeta(c, 0f, ys[2], wf, fin(2), T.fondo) { _, y, cw, ch -> filaCadencia(c, y, cw, ch, d) }

        tarjeta(c, 0f, ys[3], mitad - g2, fin(3), T.fondo) { x, y, cw, ch ->
            celdaPendiente(c, x, y, cw, ch, d.get(DataType.Type.ELEVATION_GRADE))
        }
        tarjeta(c, mitad + g2, ys[3], wf, fin(3), T.fondo) { x, y, cw, ch ->
            celdaVelocidad(c, x, y, cw, ch,
                d.get(DataType.Type.SPEED)?.times(3.6), d.get(DataType.Type.AVERAGE_SPEED)?.times(3.6))
        }

        tarjeta(c, 0f, ys[4], mitad - g2, fin(4), T.fondo) { x, y, cw, ch -> celdaMarcha(c, x, y, cw, ch, d.marchas) }
        val r = d.marchas.relacion
        tarjeta(c, mitad + g2, ys[4], wf, fin(4), T.fondo) { x, y, cw, ch ->
            celdaSimple(c, x, y, cw, ch, "RELACION", r?.let { String.format(Locale.US, "%.2f", it) } ?: "--", "", "8.88", 3)
        }
        return bmp
    }

    /** Etiqueta pequena gris (o del color de contraste). icono: 0 nada, 1 corazon, 2 rayo, 3 rueda, 4 rampa */
    private fun etiquetaSobre(fg: Int) = if (fg == Color.BLACK) 0xFF333333.toInt() else Color.WHITE

    private fun etiqueta(c: Canvas, x: Float, y: Float, cw: Float, txt: String, icono: Int, color: Int = T.etiqueta): Float {
        val col = color
        val p = pintura(tamEtq, col)
        val tw = p.measureText(txt)
        val ih = tamEtq * 0.75f
        val gap = if (icono > 0) tamEtq * 0.3f else 0f
        val iw = if (icono > 0) ih else 0f
        val x0 = x + (cw - (iw + gap + tw)) / 2
        val base = y + tamEtq * 1.15f
        val cy = base - tamEtq * 0.36f
        val f = relleno(col)
        when (icono) {
            1 -> {
                val r = ih * 0.27f
                val hx = x0 + ih / 2
                c.drawCircle(hx - r, cy - r * 0.6f, r, f)
                c.drawCircle(hx + r, cy - r * 0.6f, r, f)
                c.drawPath(Path().apply { moveTo(hx - 1.7f * r, cy - r * 0.2f); lineTo(hx + 1.7f * r, cy - r * 0.2f); lineTo(hx, cy + ih * 0.42f); close() }, f)
            }
            2 -> {
                val u = ih / 10f
                val bx = x0 + ih / 2
                c.drawPath(Path().apply {
                    moveTo(bx + 1.5f * u, cy - 5 * u); lineTo(bx - 3 * u, cy + 0.5f * u); lineTo(bx - 0.3f * u, cy + 0.5f * u)
                    lineTo(bx - 1.5f * u, cy + 5 * u); lineTo(bx + 3 * u, cy - 0.5f * u); lineTo(bx + 0.3f * u, cy - 0.5f * u); close()
                }, f)
            }
            3 -> {
                val s = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = col; style = Paint.Style.STROKE; strokeWidth = 2f }
                c.drawCircle(x0 + ih / 2, cy, ih * 0.38f, s)
                c.drawCircle(x0 + ih / 2, cy, ih * 0.14f, f)
            }
            4 -> c.drawPath(Path().apply { moveTo(x0, cy + ih / 2); lineTo(x0 + ih, cy + ih / 2); lineTo(x0 + ih, cy - ih / 2); close() }, f)
        }
        c.drawText(txt, x0 + iw + gap, base, p)
        return tamEtq * 1.5f
    }

    /** Dos barras gruesas en lugar de "--" */
    private fun guiones(c: Canvas, x0: Float, cy: Float, alto: Float, color: Int) {
        val bw = alto * 0.42f
        val bh = max(3f, alto * 0.14f)
        val gap = alto * 0.11f
        val f = relleno(color)
        c.drawRect(x0, cy - bh / 2, x0 + bw, cy + bh / 2, f)
        c.drawRect(x0 + bw + gap, cy - bh / 2, x0 + 2 * bw + gap, cy + bh / 2, f)
    }

    /** Numero grande + unidad, centrado (las cifras centradas en vertical) */
    private fun valor(c: Canvas, x: Float, y: Float, cw: Float, ch: Float, txt: String, unidad: String,
                      muestra: String, color: Int, barras: Boolean = true) {
        val up = pintura(tamEtq * 1.15f, color)
        val uw = if (unidad.isEmpty()) 0f else up.measureText(unidad) + 4f
        val np = pintura(ch * 1.05f, color)
        while ((np.measureText(muestra) > cw * 0.92f - uw || np.textSize * 0.72f > ch * 0.82f) && np.textSize > 10f) np.textSize -= 2f
        val cifra = np.textSize * 0.72f
        val base = y + ch / 2 + cifra / 2
        val sinDato = barras && txt == "--"
        val nw = if (sinDato) cifra * 0.95f else np.measureText(txt)
        val x0 = x + (cw - (nw + uw)) / 2
        if (sinDato) guiones(c, x0, base - cifra / 2, cifra, color) else c.drawText(txt, x0, base, np)
        if (uw > 0) c.drawText(unidad, x0 + nw + 4f, base, up)
    }

    private fun celdaSimple(c: Canvas, x: Float, y: Float, cw: Float, ch: Float, etq: String, txt: String,
                            unidad: String, muestra: String, icono: Int) {
        val lh = etiqueta(c, x, y, cw, etq, icono)
        valor(c, x, y + lh, cw, ch - lh, txt, unidad, muestra, T.texto)
    }

    /** Valor mediano (AVG / MAX) con la parte de arriba de las cifras en "arriba" */
    private fun mini(c: Canvas, xa: Float, arriba: Float, tam: Float, v: Double?, derecha: Boolean) {
        val p = pintura(tam)
        val cifra = tam * 0.72f
        if (v == null) {
            val wv = cifra * 0.95f
            guiones(c, if (derecha) xa - wv else xa, arriba + cifra / 2, cifra, T.texto)
            return
        }
        val t = Math.round(v).toString()
        val x = if (derecha) xa - p.measureText(t) else xa
        c.drawText(t, x, arriba + cifra, p)
    }

    private fun filaCadencia(c: Canvas, y: Float, cw: Float, ch: Float, d: Datos) {
        val cad = d.get(DataType.Type.CADENCE)
        val m = 10f
        val barH = max(14f, ch * 0.16f)
        val barY = y + ch - 6 - barH
        val enRango = cad != null && cad >= Cfg.CAD_LO && cad <= Cfg.CAD_HI
        val (estado, colEstado) = when {
            cad == null -> Pair("", 0xFF999999.toInt())
            cad < Cfg.CAD_LO -> Pair("BAJA", C_AZUL)
            cad <= Cfg.CAD_HI -> Pair("OPTIMA", C_VERDE)
            else -> Pair("ALTA", C_NARANJA)
        }
        // AVG / MAX
        val pe = pintura(tamEtq, T.etiqueta)
        c.drawText("AVG", m, y + tamEtq * 1.1f, pe)
        c.drawText("MAX", cw - m - pe.measureText("MAX"), y + tamEtq * 1.1f, pe)
        val tm = ch * 0.30f
        mini(c, m, y + tamEtq * 1.5f, tm, d.get(DataType.Type.AVERAGE_CADENCE), false)
        mini(c, cw - m, y + tamEtq * 1.5f, tm, d.get(DataType.Type.MAX_CADENCE), true)
        val lado = pintura(tm).measureText("188") + m
        // CAD / estado
        val ps = pintura(tamEtq, colEstado)
        val rowBase = barY - 6
        c.drawText("CAD", m, rowBase, ps)
        c.drawText(estado, cw - m - ps.measureText(estado), rowBase, ps)
        // numero grande
        valor(c, lado, y, cw - 2 * lado, rowBase - tamEtq - y + tamEtq * 0.6f, n0(cad), "rpm", "188",
            if (enRango) (if (T.noche) C_VERDE else VERDE) else T.texto)
        // barra
        val nSeg = 60
        val gap = 2f
        val sw = (cw - 2 * m - gap * (nSeg - 1)) / nSeg
        var xLo = -1f
        var xHi = -1f
        for (i in 0 until nSeg) {
            val v = (i + 0.5) * Cfg.CAD_MAX_BARRA / nSeg
            val col = if (v < Cfg.CAD_LO) C_AZUL else if (v <= Cfg.CAD_HI) C_VERDE else C_NARANJA
            val banda = v >= Cfg.CAD_LO && v <= Cfg.CAD_HI
            val on = cad != null && v <= cad
            val bx = m + i * (sw + gap)
            if (banda) { if (xLo < 0) xLo = bx; xHi = bx + sw }
            val alto = if (banda) (if (on) barH else barH * 0.75f) else (if (on) barH * 0.67f else barH * 0.38f)
            c.drawRect(bx, barY + barH - alto, bx + sw, barY + barH, relleno(if (on) col else apagar(col, if (banda) 0.45f else 0.7f)))
        }
        if (xLo >= 0) {
            val s = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = T.texto; style = Paint.Style.STROKE; strokeWidth = 2.5f }
            c.drawRoundRect(RectF(xLo - 3, barY - 3, xHi + 3, barY + barH + 2), 3f, 3f, s)
        }
    }

    private fun celdaPendiente(c: Canvas, x: Float, y: Float, cw: Float, ch: Float, grade: Double?) {
        val g = grade ?: 0.0
        val col = if (grade == null) T.suave else colorRampa(g)
        val lh = tamEtq * 1.5f
        val techo = y + lh + 4
        val base = y + ch * 0.66f
        val dy = (g / 100.0 * Cfg.EXAGERAR * cw).toFloat()
        var yL = base + dy / 2
        var yR = base - dy / 2
        if (yR < techo) { yL += techo - yR; yR = techo }
        if (yL < techo) { yR += techo - yL; yL = techo }
        val yb = y + ch
        c.save()
        c.clipRect(x, y, x + cw, yb)
        c.drawPath(Path().apply { moveTo(x, yL); lineTo(x + cw, yR); lineTo(x + cw, yb); lineTo(x, yb); close() }, relleno(col))
        c.restore()
        etiqueta(c, x, y, cw, "PENDIENTE", 4)
        valor(c, x, y + lh, cw, ch - lh, grade?.let { String.format(Locale.US, "%.1f", it) } ?: "--", "%", "-88.8",
            T.texto, barras = false)
    }

    private fun celdaVelocidad(c: Canvas, x: Float, y: Float, cw: Float, ch: Float, vel: Double?, avg: Double?) {
        val lh = etiqueta(c, x, y, cw, "VELOCIDAD", 0)
        val af = tamEtq * 2.1f
        valor(c, x, y + lh, cw, ch - lh - af * 0.8f - 8, f1(vel), "km/h", "88.8", T.texto)
        val p1 = pintura(tamEtq * 1.1f, T.etiqueta)
        val p2 = pintura(af)
        val p3 = pintura(tamEtq * 1.1f)
        val t1 = "AVG "
        val t2 = f1(avg)
        val t3 = " km/h"
        val tw = p1.measureText(t1) + p2.measureText(t2) + p3.measureText(t3)
        var xx = x + (cw - tw) / 2
        val base = y + ch - 8
        c.drawText(t1, xx, base, p1); xx += p1.measureText(t1)
        c.drawText(t2, xx, base, p2); xx += p2.measureText(t2)
        c.drawText(t3, xx, base, p3)
    }

    private fun celdaMarcha(c: Canvas, x: Float, y: Float, cw: Float, ch: Float, l: Marchas.Lectura) {
        val lh = etiqueta(c, x, y, cw, "MARCHA", 3)
        val m = l.pinon.marcha
        if (m == null) {
            valor(c, x, y + lh, cw, ch - lh, "--", "", "88", T.texto)
            return
        }
        // plato grande / pequeno (solo bicis de doble plato)
        val b = l.bici
        val grande: Boolean? = if (b != null && b.platos.size >= 2) {
            val dp = l.platoDientes
            if (dp != null) dp >= b.platos.max() else (l.plato.marcha ?: 1) >= 2
        } else {
            null
        }
        val ia = if (grande != null) (ch - lh) * 0.62f else 0f
        val iw = if (grande == null) 0f else if (Cfg.ICONO_PLATO == 2) ia * 1.3f else ia
        val gap = if (grande != null) 14f else 0f
        val np = pintura((ch - lh) * 1.05f)
        while ((np.measureText("88") > cw * 0.92f - iw - gap || np.textSize * 0.72f > (ch - lh) * 0.82f) && np.textSize > 10f) {
            np.textSize -= 2f
        }
        val txt = m.toString()
        val cifra = np.textSize * 0.72f
        val cy = y + lh + (ch - lh) / 2
        val nw = np.measureText(txt)
        val x0 = x + (cw - (nw + gap + iw)) / 2
        c.drawText(txt, x0, cy + cifra / 2, np)
        if (grande == null) return
        val icx = x0 + nw + gap + iw / 2
        if (Cfg.ICONO_PLATO == 2) {
            if (grande) liebre(c, icx, cy, ia * 1.3f) else tortuga(c, icx, cy, ia * 1.3f)
        } else {
            plato(c, icx, cy, if (grande) ia * 0.42f else ia * 0.28f, if (grande) 16 else 11)
        }
    }

    private fun plato(c: Canvas, cx: Float, cy: Float, r: Float, dientes: Int) {
        val p = relleno(T.texto)
        val dw = r * 0.24f
        val path = Path()
        for (i in 0 until dientes) {
            val a = i * 2 * Math.PI / dientes
            val ca = Math.cos(a).toFloat()
            val sa = Math.sin(a).toFloat()
            val r1 = r * 0.9f
            val r2 = r * 1.2f
            val px = -sa * dw / 2
            val py = ca * dw / 2
            path.moveTo(cx + ca * r1 + px, cy + sa * r1 + py)
            path.lineTo(cx + ca * r2 + px, cy + sa * r2 + py)
            path.lineTo(cx + ca * r2 - px, cy + sa * r2 - py)
            path.lineTo(cx + ca * r1 - px, cy + sa * r1 - py)
            path.close()
        }
        c.drawPath(path, p)
        c.drawCircle(cx, cy, r, p)
        c.drawCircle(cx, cy, r * 0.7f, relleno(T.fondo))
        c.drawCircle(cx, cy, r * 0.32f, p)
        c.drawCircle(cx, cy, r * 0.13f, relleno(T.fondo))
    }

    private fun liebre(c: Canvas, cx: Float, cy: Float, s: Float) {
        val u = s / 60f
        val x = cx - 39 * u
        val y = cy - 30 * u
        val p = relleno(T.texto)
        c.drawOval(RectF(x + 14 * u, y + 25 * u, x + 54 * u, y + 47 * u), p)
        c.drawCircle(x + 56 * u, y + 25 * u, 8 * u, p)
        c.drawOval(RectF(x + 50.8f * u, y - 2 * u, x + 57.2f * u, y + 20 * u), p)
        c.drawOval(RectF(x + 58 * u, y, x + 64 * u, y + 20 * u), p)
        c.drawPath(poli(x, y, u, floatArrayOf(40f, 42f, 52f, 52f, 58f, 51f, 46f, 40f)), p)
        c.drawPath(poli(x, y, u, floatArrayOf(22f, 40f, 6f, 50f, 3f, 47f, 16f, 37f)), p)
        c.drawCircle(x + 14 * u, y + 31 * u, 4 * u, p)
        val l = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = T.texto; strokeWidth = 2.5f * u + 1; strokeCap = Paint.Cap.ROUND }
        c.drawLine(x + 2 * u, y + 22 * u, x + 14 * u, y + 22 * u, l)
        c.drawLine(x, y + 30 * u, x + 8 * u, y + 30 * u, l)
        c.drawCircle(x + 59 * u, y + 24 * u, 1.6f * u, relleno(T.fondo))
    }

    private fun tortuga(c: Canvas, cx: Float, cy: Float, s: Float) {
        val u = s / 60f
        val x = cx - 39 * u
        val y = cy - 30 * u
        val bx = x + 35 * u
        val by = y + 44 * u
        val p = relleno(T.texto)
        val conc = Path()
        for (i in 0..12) {
            val a = Math.PI * i / 12
            val px = (bx - 25 * u * Math.cos(a)).toFloat()
            val py = (by - 22 * u * Math.sin(a)).toFloat()
            if (i == 0) conc.moveTo(px, py) else conc.lineTo(px, py)
        }
        conc.close()
        c.drawPath(conc, p)
        c.drawOval(RectF(x + 58 * u, y + 32 * u, x + 74 * u, y + 44 * u), p)
        c.drawRoundRect(RectF(x + 14 * u, y + 43 * u, x + 22 * u, y + 52 * u), 3f, 3f, p)
        c.drawRoundRect(RectF(x + 47 * u, y + 43 * u, x + 55 * u, y + 52 * u), 3f, 3f, p)
        c.drawPath(poli(x, y, u, floatArrayOf(10f, 42f, 3f, 45f, 10f, 46f)), p)
        val l = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = T.fondo; strokeWidth = 2f * u + 1; style = Paint.Style.STROKE }
        val arco = Path()
        for (k in 0..10) {
            val a = Math.PI * k / 10
            val px = (bx - 18 * u * Math.cos(a)).toFloat()
            val py = (by - 15 * u * Math.sin(a)).toFloat()
            if (k == 0) arco.moveTo(px, py) else arco.lineTo(px, py)
        }
        c.drawPath(arco, l)
        c.drawLine(bx, by - 15 * u, bx, by, l)
        c.drawLine(bx - 11 * u, by - 11 * u, bx - 5 * u, by, l)
        c.drawLine(bx + 11 * u, by - 11 * u, bx + 5 * u, by, l)
        c.drawCircle(x + 69 * u, y + 36 * u, 1.5f * u, relleno(T.fondo))
    }

    private fun poli(x: Float, y: Float, u: Float, pts: FloatArray): Path {
        val p = Path()
        var i = 0
        while (i < pts.size) {
            val px = x + pts[i] * u
            val py = y + pts[i + 1] * u
            if (i == 0) p.moveTo(px, py) else p.lineTo(px, py)
            i += 2
        }
        p.close()
        return p
    }

    /** Franja de carbos: barra que se vacia (verde > 60 %, naranja >= 30 %, rojo) */
    fun dibujarFranja(w: Int, h: Int, e: CarbosState.Estado): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val wf = w.toFloat()
        val hf = h.toFloat()
        // fondo gris con las esquinas de abajo redondeadas, y dentro la barra redondeada
        c.clipPath(Path().apply {
            addRoundRect(RectF(0f, 0f, wf, hf), floatArrayOf(0f, 0f, 0f, 0f, RADIO, RADIO, RADIO, RADIO), Path.Direction.CW)
        })
        c.drawColor(T.hueco)
        c.clipPath(Path().apply { addRoundRect(RectF(0f, 0f, wf, hf), RADIO, RADIO, Path.Direction.CW) })
        c.drawColor(0xFF222222.toInt())
        val pct = e.pct
        val col = when {
            pct > 60 -> 0xFF1E8E3E.toInt()
            pct >= 30 -> 0xFFF08A00.toInt()
            else -> 0xFFD93025.toInt()
        }
        c.drawRect(0f, 0f, w * pct / 100f, h.toFloat(), relleno(col))
        val p = pintura(h * 0.58f, Color.WHITE)
        val base = h / 2f + p.textSize * 0.36f
        if (SystemClock.elapsedRealtime() < e.avisoHasta) {
            val t = "+${e.ultimaCantidad} g"
            c.drawText(t, (w - p.measureText(t)) / 2, base, p)
            return bmp
        }
        c.drawText("CARBOS ${e.reserva.toInt()} g", 12f, base, p)
        val r = restante(e)
        c.drawText(r, w - 12f - p.measureText(r), base, p)
        return bmp
    }

    private fun restante(e: CarbosState.Estado): String {
        if (e.ritmoQuema < 0.003) return "--"
        val min = (e.reserva / e.ritmoQuema / 60.0).toInt()
        if (min >= 600) return "+10 h"
        return if (min >= 60) "${min / 60} h ${"%02d".format(min % 60)} min" else "$min min"
    }
}
