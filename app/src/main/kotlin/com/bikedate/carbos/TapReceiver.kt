package com.bikedate.carbos

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock

/** Toque sobre el campo Carbos: suma los gramos por toque (ignora otro toque en menos de 2 s) */
class TapReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val ahora = SystemClock.elapsedRealtime()
        if (ahora - ultimoToque < 2000) return
        ultimoToque = ahora
        CarbosState.sumar(Cfg.GRAMOS_TOMA)
    }

    companion object {
        const val GRAMOS_TOQUE = 20
        @Volatile private var ultimoToque = 0L
    }
}
