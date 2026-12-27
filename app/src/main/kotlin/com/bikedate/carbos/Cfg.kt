package com.bikedate.carbos

import android.content.Context
import android.content.SharedPreferences
import io.hammerhead.karooext.models.UserProfile

/**
 * Ajustes de Bike Date (se cambian desde la app "Bike Date Carbos" del Karoo).
 * Por defecto toma FTP, zonas y peso del perfil del Karoo.
 */
object Cfg {
    // ---- fijos ----
    const val CAD_MAX_BARRA = 130
    const val EXAGERAR = 3.0       // rampa de la pendiente

    private val PCT_W = doubleArrayOf(0.56, 0.76, 0.91, 1.06, 1.21, 1.50)   // Z2..Z7 (% FTP)
    private val PCT_FC = doubleArrayOf(0.61, 0.74, 0.84, 0.93)              // Z2..Z5 (% FC max)
    private val PCT_FCR = doubleArrayOf(0.60, 0.70, 0.80, 0.90)             // Z2..Z5 (% FC reserva)
    private val PCT_LT = doubleArrayOf(0.81, 0.90, 0.94, 1.00)              // Z2..Z5 (% umbral)

    // ---- valores en uso ----
    @Volatile var FTP = 250.0
    @Volatile var ZONAS_W = intArrayOf(140, 190, 228, 265, 303, 375)
    @Volatile var ZONAS_FC = intArrayOf(110, 130, 145, 160)
    @Volatile var PESO_KG = 70.0
    @Volatile var PESO_FIJO = false
    @Volatile var CAD_LO = 85
    @Volatile var CAD_HI = 100
    @Volatile var RESERVA_G = 450.0
    @Volatile var GRAMOS_TOMA = 20
    @Volatile var OBJETIVO_GH = 60
    @Volatile var ICONO_PLATO = 1     // 1 = plato grande/pequeno, 2 = liebre/tortuga

    // perfil del Karoo
    @Volatile private var perfil: UserProfile? = null

    private var prefs: SharedPreferences? = null
    private val oyente = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> recalcular() }

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("ajustes", Context.MODE_PRIVATE)
        prefs = p
        p.registerOnSharedPreferenceChangeListener(oyente)
        recalcular()
    }

    fun perfil(p: UserProfile) {
        perfil = p
        recalcular()
    }

    fun perfilActual(): UserProfile? = perfil

    fun num(k: String, def: Int): Int = prefs?.getInt(k, def) ?: def
    fun guardar(k: String, v: Int) { prefs?.edit()?.putInt(k, v)?.apply() }

    @Synchronized
    fun recalcular() {
        val pf = perfil

        // Potencia: 0 = perfil del Karoo, 1 = automaticas segun FTP, 2 = manual
        val modoW = num("zonasWModo", 0)
        val ftpPerfil = pf?.ftp ?: 0
        FTP = (if (modoW == 0 && ftpPerfil > 0) ftpPerfil else num("ftp", 250)).coerceIn(50, 700).toDouble()
        ZONAS_W = when {
            modoW == 2 -> IntArray(6) { num("zw${it + 2}", (FTP * PCT_W[it]).toInt()) }
            modoW == 0 && (pf?.powerZones?.size ?: 0) >= 2 ->
                pf!!.powerZones.drop(1).take(6).map { it.min }.toIntArray()
            else -> IntArray(6) { (FTP * PCT_W[it] + 0.5).toInt() }
        }

        // Pulso: 0 = perfil del Karoo, 1 = % FC max, 3 = % FC reserva, 4 = % umbral, 2 = manual
        var modoF = num("zonasFcModo", 0)
        var fcMax = num("fcMax", 0)
        if (fcMax < 100) fcMax = pf?.maxHr ?: 0
        if (fcMax < 100) fcMax = 180
        var zf: IntArray? = null
        if (modoF == 0) {
            val z = pf?.heartRateZones
            if (z != null && z.size >= 5) zf = z.drop(1).take(4).map { it.min }.toIntArray() else modoF = 1
        }
        if (modoF == 4) {
            val lt = num("lthr", 0)
            if (lt >= 80) zf = IntArray(4) { (lt * PCT_LT[it]).toInt() } else modoF = 1
        }
        if (modoF == 3) {
            var rep = num("fcReposo", 0)
            if (rep < 25) rep = pf?.restingHr ?: 0
            if (rep in 25 until fcMax) {
                val res = fcMax - rep
                zf = IntArray(4) { (rep + res * PCT_FCR[it]).toInt() }
            } else {
                modoF = 1
            }
        }
        if (modoF == 2) zf = intArrayOf(num("zf2", 110), num("zf3", 130), num("zf4", 145), num("zf5", 160))
        if (modoF == 1) zf = IntArray(4) { (fcMax * PCT_FC[it]).toInt() }
        ZONAS_FC = zf ?: ZONAS_FC

        // Peso: 0 = perfil del Karoo
        val kg = num("peso", 0)
        PESO_FIJO = kg >= 30
        PESO_KG = when {
            PESO_FIJO -> kg.toDouble()
            (pf?.weight ?: 0f) > 20f -> pf!!.weight.toDouble()
            else -> 70.0
        }

        CAD_LO = num("cadLo", 85).coerceIn(40, 150)
        CAD_HI = num("cadHi", 100).coerceIn(CAD_LO + 1, 160)
        RESERVA_G = num("carbosReserva", 450).coerceIn(100, 1000).toDouble()
        GRAMOS_TOMA = num("carbosToma", 20).coerceIn(5, 100)
        OBJETIVO_GH = num("carbosObjetivo", 60).coerceIn(20, 150)
        ICONO_PLATO = if (num("iconoPlato", 1) == 2) 2 else 1
    }
}
