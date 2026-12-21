package com.bikedate.carbos

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.TextView

/** Pantalla minima de la app (como la extension de ejemplo de Hammerhead) */
class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val t = TextView(this)
        t.text = "Bike Date Carbos\n\nAnade el campo desde el perfil:\npagina -> anadir campo -> Bike Date"
        t.textSize = 18f
        t.gravity = Gravity.CENTER
        setContentView(t)
    }
}
