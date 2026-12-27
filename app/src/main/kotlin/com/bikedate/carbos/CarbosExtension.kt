package com.bikedate.carbos

import io.hammerhead.karooext.KarooSystemService
import io.hammerhead.karooext.extension.DataTypeImpl
import io.hammerhead.karooext.extension.KarooExtension
import io.hammerhead.karooext.models.DataType
import io.hammerhead.karooext.models.InRideAlert
import io.hammerhead.karooext.models.RideState
import io.hammerhead.karooext.models.StreamState
import io.hammerhead.karooext.models.UserProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID

class CarbosExtension : KarooExtension("bikedatecarbos", "1.0") {

    private lateinit var karooSystem: KarooSystemService
    private var serviceJob: Job? = null

    @Volatile private var potencia: Double? = null
    @Volatile private var rideState: RideState = RideState.Idle

    override val types: List<DataTypeImpl> by lazy {
        listOf(CarbosDataType(extension, karooSystem), PantallaDataType(karooSystem, extension))
    }

    override fun onCreate() {
        super.onCreate()
        karooSystem = KarooSystemService(applicationContext)
        karooSystem.connect()
        Cfg.init(applicationContext)
        serviceJob = CoroutineScope(Dispatchers.IO).launch {
            // perfil del Karoo (FTP, zonas, peso)
            launch {
                karooSystem.consumerFlow<UserProfile>().collect { Cfg.perfil(it) }
            }
            // potencia instantanea
            launch {
                karooSystem.streamDataFlow(DataType.Type.POWER).collect {
                    potencia = (it as? StreamState.Streaming)?.dataPoint?.singleValue
                }
            }
            // estado de la actividad: al empezar una actividad nueva, reserva al 100 %
            launch {
                karooSystem.consumerFlow<RideState>().collect { nuevo ->
                    if (nuevo is RideState.Recording && rideState is RideState.Idle) {
                        CarbosState.reset()
                    }
                    rideState = nuevo
                }
            }
            // motor: cada segundo, gasto segun potencia (solo grabando)
            while (isActive) {
                delay(1000)
                if (rideState is RideState.Recording) {
                    CarbosState.tick(potencia, 1000)
                }
            }
        }
    }

    override fun onDestroy() {
        serviceJob?.cancel()
        karooSystem.disconnect()
        super.onDestroy()
    }

    // Acciones asignables a los botones de las manetas AXS
    override fun onBonusAction(actionId: String) {
        val gramos = when (actionId) {
            "carbos20" -> 20
            "carbos40" -> 40
            "carbos60" -> 60
            else -> return
        }
        CarbosState.sumar(gramos)
        // aviso pequeno, por si no estas en la pantalla de Carbos
        karooSystem.dispatch(
            InRideAlert(
                id = UUID.randomUUID().toString(),
                icon = R.drawable.ic_carbos,
                title = "+$gramos g",
                detail = "Carbos: ${CarbosState.estado.value.comido} g comidos",
                autoDismissMs = 2500,
                backgroundColor = R.color.verde,
                textColor = R.color.blanco,
            ),
        )
    }
}
