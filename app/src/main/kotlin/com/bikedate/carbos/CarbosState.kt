package com.bikedate.carbos

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * Estado de la reserva de carbohidratos (compartido por la vista y las acciones).
 *  - baja segun la potencia: kJ ~ kcal; % de carbos segun intensidad respecto al FTP; 4 kcal/g
 *  - sube con las acciones "Carbos +20/+40/+60 g" (asignables a los botones AXS)
 */
object CarbosState {

    data class Estado(
        val reserva: Double = Cfg.RESERVA_G,
        val comido: Int = 0,
        val quemado: Double = 0.0,
        val ritmoQuema: Double = 0.0,     // g/s suavizado (para el tiempo restante)
        val tiempoMs: Long = 0,           // tiempo grabando
        val ultimaTomaMs: Long? = null,   // tiempoMs de la ultima toma
        val ultimaCantidad: Int = 0,
        val avisoHasta: Long = 0,         // SystemClock.elapsedRealtime() hasta el que se ve "+xx g"
    ) {
        val pct: Int get() = (reserva * 100.0 / Cfg.RESERVA_G).toInt().coerceIn(0, 100)
    }

    val estado = MutableStateFlow(Estado())

    fun reset() {
        estado.value = Estado()
    }

    fun sumar(gramos: Int) {
        estado.update {
            it.copy(
                comido = it.comido + gramos,
                reserva = (it.reserva + gramos).coerceAtMost(Cfg.RESERVA_G),
                ultimaTomaMs = it.tiempoMs,
                ultimaCantidad = gramos,
                avisoHasta = SystemClock.elapsedRealtime() + 3000,
            )
        }
    }

    /** Llamado cada segundo mientras se graba la actividad */
    fun tick(potencia: Double?, dtMs: Long) {
        val gps = if (potencia != null && potencia > 0) {
            (potencia / 1000.0) * fraccionCarbos(potencia / Cfg.FTP) / 4.0
        } else {
            0.0
        }
        val g = gps * dtMs / 1000.0
        estado.update {
            it.copy(
                quemado = it.quemado + g,
                reserva = (it.reserva - g).coerceAtLeast(0.0),
                ritmoQuema = it.ritmoQuema * 0.97 + gps * 0.03,
                tiempoMs = it.tiempoMs + dtMs,
            )
        }
    }

    /** Fraccion de la energia que sale de carbohidratos segun % de FTP */
    private fun fraccionCarbos(x: Double): Double = when {
        x <= 0.4 -> 0.30
        x <= 1.0 -> 0.30 + (x - 0.4) / 0.6 * 0.60
        x <= 1.2 -> 0.90 + (x - 1.0) / 0.2 * 0.10
        else -> 1.0
    }
}
