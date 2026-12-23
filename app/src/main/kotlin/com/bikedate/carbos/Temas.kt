package com.bikedate.carbos

import android.content.Context
import android.graphics.Typeface

/** Colores de dia y de noche (como los campos nativos del Karoo) y la letra Barlow Semi Condensed. */
data class Tema(
    val fondo: Int,
    val texto: Int,
    val etiqueta: Int,
    val suave: Int,
    val linea: Int,
    val noche: Boolean,
)

object Temas {
    val DIA = Tema(0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFF555555.toInt(), 0xFFDDDDDD.toInt(), 0xFFBBBBBB.toInt(), false)
    val NOCHE = Tema(0xFF1E1F2E.toInt(), 0xFFFFFFFF.toInt(), 0xFFB8B8C8.toInt(), 0xFF3A3B4C.toInt(), 0xFF4A4B5C.toInt(), true)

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

    fun negrita(): Typeface = bold ?: Typeface.DEFAULT_BOLD
    fun media(): Typeface = semi ?: Typeface.DEFAULT
}
