package com.bikedate.carbos

import io.hammerhead.karooext.KarooSystemService
import io.hammerhead.karooext.models.ActiveRideProfile
import io.hammerhead.karooext.models.DataType
import io.hammerhead.karooext.models.StreamState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

/**
 * Marcha y relacion (misma logica que la extension Relacion de marcha):
 * dientes que da el Karoo y, si no los da (Factor), tabla de cada bici segun el perfil.
 */
object Marchas {

    data class Bici(
        val nombre: String,
        val platos: IntArray,            // del pequeno al grande
        val cassette: IntArray,          // del pinon pequeno al grande
        val claves: List<String>,        // nombre del perfil del Karoo
        val tipo: String,                // tipo de actividad del perfil
    )

    val BICIS = listOf(
        Bici("Pulse", intArrayOf(35, 48), intArrayOf(10, 11, 12, 13, 14, 15, 17, 19, 21, 24, 28, 33), listOf("road", "pulse"), "RIDE"),
        Bici("Factor", intArrayOf(38), intArrayOf(10, 11, 12, 13, 15, 17, 19, 21, 24, 28, 32, 36), listOf("gravel", "factor"), "GRAVEL"),
        Bici("Alma", intArrayOf(36), intArrayOf(10, 12, 14, 16, 18, 21, 24, 28, 32, 36, 42, 50), listOf("mtgrv", "alma"), "MOUNTAIN_BIKE"),
    )

    const val MARCHA1_ES_GRANDE = true
    const val PLATO1_ES_PEQUENO = true

    data class Lado(val marcha: Int? = null, val dientes: Int? = null, val max: Int? = null) {
        fun con(o: Lado) = Lado(marcha ?: o.marcha, dientes ?: o.dientes, max ?: o.max)
    }

    data class Lectura(val plato: Lado = Lado(), val pinon: Lado = Lado(), val perfil: String = "", val tipo: String = "") {
        val bici: Bici?
            get() {
                // 1) el nombre del perfil del Karoo manda (road/gravel/mtgrv...)
                val nombre = perfil.trim().lowercase()
                if (nombre.isNotEmpty()) {
                    BICIS.firstOrNull { b -> b.claves.any { nombre == it } }?.let { return it }
                    BICIS.firstOrNull { b -> b.claves.any { nombre.contains(it) } }?.let { return it }
                }
                // 2) si no, por lo que llega: doble plato solo si el Karoo dice 2 platos o marcha 2
                val doble = (plato.max ?: 0) >= 2 || (plato.marcha ?: 0) >= 2
                var c = BICIS.filter { if (doble) it.platos.size >= 2 else it.platos.size == 1 }
                pinon.max?.let { n -> c.filter { it.cassette.size == n }.takeIf { it.isNotEmpty() }?.let { c = it } }
                if (c.isEmpty()) c = BICIS
                c.firstOrNull { it.tipo.equals(tipo, ignoreCase = true) }?.let { return it }
                return c.first()
            }

        val platoDientes: Int?
            get() {
                plato.dientes?.let { return it }
                val b = bici ?: return null
                if (b.platos.size == 1) return b.platos[0]
                val m = plato.marcha ?: return null
                val n = b.platos.size
                if (m < 1 || m > n) return null
                return if (PLATO1_ES_PEQUENO) b.platos[m - 1] else b.platos[n - m]
            }

        val pinonDientes: Int?
            get() {
                pinon.dientes?.let { return it }
                val b = bici ?: return null
                val m = pinon.marcha ?: return null
                val n = b.cassette.size
                if (m < 1 || m > n) return null
                return if (MARCHA1_ES_GRANDE) b.cassette[n - m] else b.cassette[m - 1]
            }

        val relacion: Double?
            get() {
                val p = platoDientes
                val q = pinonDientes
                return if (p != null && q != null && p > 0 && q > 0) p.toDouble() / q else null
            }
    }

    private fun lado(st: StreamState, cm: String, cd: String, cx: String): Lado {
        if (st !is StreamState.Streaming) return Lado()
        val v = st.dataPoint.values
        return Lado(v[cm]?.toInt(), v[cd]?.toInt()?.takeIf { it > 0 }, v[cx]?.toInt()?.takeIf { it > 0 })
    }

    private fun platoDe(st: StreamState) = lado(
        st, DataType.Field.SHIFTING_FRONT_GEAR, DataType.Field.SHIFTING_FRONT_GEAR_TEETH, DataType.Field.SHIFTING_FRONT_GEAR_MAX,
    )

    private fun pinonDe(st: StreamState) = lado(
        st, DataType.Field.SHIFTING_REAR_GEAR, DataType.Field.SHIFTING_REAR_GEAR_TEETH, DataType.Field.SHIFTING_REAR_GEAR_MAX,
    )

    fun flujo(k: KarooSystemService): Flow<Lectura> {
        val todo = k.streamDataFlow(DataType.Type.SHIFTING_GEARS).onStart { emit(StreamState.Idle) }
        val delante = k.streamDataFlow(DataType.Type.SHIFTING_FRONT_GEAR).onStart { emit(StreamState.Idle) }
        val detras = k.streamDataFlow(DataType.Type.SHIFTING_REAR_GEAR).onStart { emit(StreamState.Idle) }
        val perfil = k.consumerFlow<ActiveRideProfile>()
            .map { Pair(it.profile.name, it.profile.defaultActivityType.toString()) }
            .onStart { emit(Pair("", "")) }
        return combine(todo, delante, detras, perfil) { g, d, t, pf ->
            Lectura(platoDe(d).con(platoDe(g)), pinonDe(t).con(pinonDe(g)), pf.first, pf.second)
        }.distinctUntilChanged()
    }
}
