package com.bikedate.carbos

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Typeface

/** Colores de dia y de noche (como los campos nativos del Karoo) y la letra Barlow Semi Condensed. */
data class Tema(
    val fondo: Int,
    val texto: Int,
    val etiqueta: Int,
    val suave: Int,
    val linea: Int,
    val noche: Boolean,
    val borde: Int = 0,          // 0 = sin borde
    val hueco: Int = 0,          // fondo entre tarjetas (como el fondo de pagina del Karoo)
)

object Temas {
    val DIA = Tema(0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFF555555.toInt(), 0xFFDDDDDD.toInt(), 0xFFBBBBBB.toInt(), false, 0xFFB4B8C6.toInt(), 0xFFE2E3EA.toInt())
    val NOCHE = Tema(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFFB8B8C8.toInt(), 0xFF333338.toInt(), 0xFF444449.toInt(), true, 0xFF6E6E78.toInt(), 0xFF2E2E33.toInt())

    @Volatile private var bold: Typeface? = null
    @Volatile private var semi: Typeface? = null

    fun cargar(ctx: Context) {
        if (bold != null) return
        try {
            bold = Typeface.createFromAsset(ctx.assets, "fonts/BarlowSemiCondensed-Bold.ttf")
            semi = Typeface.createFromAsset(ctx.assets, "fonts/BarlowSemiCondensed-SemiBold.ttf")
        } catch (e: Exception) {
            bold = Typeface.DEFAULT_BOLD
            semi = Typeface.DEFAULT
        }
    }

    /** Modo noche del Karoo (configuracion de Android o ajuste de modo oscuro del sistema) */
    fun esNoche(ctx: Context): Boolean {
        try {
            val cfg = ctx.applicationContext.resources.configuration
            if ((cfg.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES) return true
            val um = ctx.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
            if (um?.nightMode == UiModeManager.MODE_NIGHT_YES) return true
        } catch (e: Exception) {
        }
        return false
    }

    fun de(ctx: Context): Tema = if (esNoche(ctx)) NOCHE else DIA

    /** Borde fino de la tarjeta (en modo dia, como los campos nativos) */
    fun borde(c: android.graphics.Canvas, r: android.graphics.RectF, radio: Float, t: Tema) {
        if (t.borde == 0) return
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = t.borde
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = 2f
        }
        c.drawRoundRect(android.graphics.RectF(r.left + 1f, r.top + 1f, r.right - 1f, r.bottom - 1f), radio, radio, p)
    }

    fun negrita(): Typeface = bold ?: Typeface.DEFAULT_BOLD
    fun media(): Typeface = semi ?: Typeface.DEFAULT
}
