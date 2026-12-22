package com.bikedate.carbos

/** Ajustes fijos (se cambian aqui y se recompila) */
object Cfg {
    const val FTP = 270.0          // W (Hammerhead/Strava)
    const val RESERVA_G = 450.0    // reserva inicial (100 %) en g de carbohidratos
    const val OBJETIVO_GH = 60     // objetivo de g/h

    // ---- Pantalla Bike Date ----
    const val PESO_KG = 67.0       // si el Karoo no da el peso
    val ZONAS_W = intArrayOf(150, 204, 244, 285, 325, 406)   // inicio de Z2..Z7 (FTP 270)
    val ZONAS_FC = intArrayOf(98, 119, 135, 150)             // inicio de Z2..Z5 (FC max 161)
    const val CAD_LO = 85
    const val CAD_HI = 100
    const val CAD_MAX_BARRA = 130
    const val EXAGERAR = 3.0       // rampa de la pendiente
}
