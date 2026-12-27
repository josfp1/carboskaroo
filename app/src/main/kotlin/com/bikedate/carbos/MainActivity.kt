package com.bikedate.carbos

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Ajustes de Bike Date en el Karoo (abre la app "Bike Date Carbos") */
class MainActivity : Activity() {

    // [clave, titulo, tipo, ...]  tipo "num": min, max, defecto  |  "lista": valores, textos
    private sealed class E(val clave: String, val titulo: String)
    private class Num(clave: String, titulo: String, val min: Int, val max: Int, val def: Int, val cero: String? = null) : E(clave, titulo)
    private class Lista(clave: String, titulo: String, val valores: IntArray, val textos: Array<String>) : E(clave, titulo)

    private val secciones: List<Pair<String, List<E>>> = listOf(
        "PANTALLA" to listOf(
            Lista("iconoPlato", "Icono del plato", intArrayOf(1, 2), arrayOf("Plato grande / pequeño", "Liebre / tortuga")),
        ),
        "POTENCIA" to listOf(
            Lista("zonasWModo", "Zonas de potencia", intArrayOf(0, 1, 2), arrayOf("Perfil del Karoo", "Automáticas (según FTP)", "Manual")),
            Num("ftp", "FTP (W)", 50, 700, 250),
            Num("zw2", "Inicio Z2 (W)", 30, 1500, 140),
            Num("zw3", "Inicio Z3 (W)", 30, 1500, 190),
            Num("zw4", "Inicio Z4 (W)", 30, 1500, 228),
            Num("zw5", "Inicio Z5 (W)", 30, 1500, 265),
            Num("zw6", "Inicio Z6 (W)", 30, 1500, 303),
            Num("zw7", "Inicio Z7 (W)", 30, 1500, 375),
        ),
        "PULSO" to listOf(
            Lista("zonasFcModo", "Zonas de pulso", intArrayOf(0, 1, 3, 4, 2),
                arrayOf("Perfil del Karoo", "% de FC máxima", "% de FC de reserva", "% de umbral (LTHR)", "Manual")),
            Num("fcMax", "FC máxima (ppm)", 0, 230, 0, "Perfil del Karoo"),
            Num("fcReposo", "FC en reposo (ppm)", 0, 120, 0, "Perfil del Karoo"),
            Num("lthr", "Umbral de lactato (ppm)", 0, 230, 0, "Sin definir"),
            Num("zf2", "Inicio Z2 (ppm)", 40, 230, 110),
            Num("zf3", "Inicio Z3 (ppm)", 40, 230, 130),
            Num("zf4", "Inicio Z4 (ppm)", 40, 230, 145),
            Num("zf5", "Inicio Z5 (ppm)", 40, 230, 160),
        ),
        "CICLISTA" to listOf(
            Num("peso", "Peso (kg)", 0, 200, 0, "Perfil del Karoo"),
            Num("cadLo", "Cadencia ideal desde (rpm)", 40, 150, 85),
            Num("cadHi", "Cadencia ideal hasta (rpm)", 41, 160, 100),
        ),
        "CARBOS" to listOf(
            Num("carbosReserva", "Reserva inicial (g)", 100, 1000, 450),
            Num("carbosToma", "Gramos por toque (g)", 5, 100, 20),
            Num("carbosObjetivo", "Objetivo (g/h)", 20, 150, 60),
        ),
    )

    private val subtextos = HashMap<String, TextView>()
    private val azul = 0xFF8AB4FF.toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Cfg.init(this)
        val lista = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            setPadding(0, 0, 0, dp(24))
        }
        lista.addView(TextView(this).apply {
            text = "Bike Date · Ajustes"
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(dp(16), dp(16), dp(16), dp(12))
        })
        lista.addView(TextView(this).apply {
            text = "Cómo funciona: toca la franja de carbos de abajo de la Pantalla para sumar los gramos por toque. " +
                "En el campo Carbos, cada toque también suma. Los ajustes se aplican al momento."
            textSize = 14f
            setTextColor(0xFFAAAAAA.toInt())
            setPadding(dp(16), 0, dp(16), dp(8))
        })
        for ((titulo, entradas) in secciones) {
            lista.addView(TextView(this).apply {
                text = titulo
                textSize = 13f
                letterSpacing = 0.08f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(azul)
                setPadding(dp(16), dp(18), dp(16), dp(4))
            })
            for (e in entradas) lista.addView(fila(e))
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(lista)
        })
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun fila(e: E): View {
        val caja = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(10))
            isClickable = true
            setOnClickListener { editar(e) }
        }
        caja.addView(TextView(this).apply {
            text = e.titulo
            textSize = 18f
            setTextColor(Color.WHITE)
        })
        val sub = TextView(this).apply {
            text = valorTexto(e)
            textSize = 15f
            setTextColor(0xFFAAAAAA.toInt())
        }
        subtextos[e.clave] = sub
        caja.addView(sub)
        val linea = View(this).apply { setBackgroundColor(0xFF222222.toInt()) }
        val cont = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        cont.addView(caja)
        cont.addView(linea, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1))
        return cont
    }

    private fun valorTexto(e: E): String = when (e) {
        is Num -> {
            val v = Cfg.num(e.clave, e.def)
            if (v == 0 && e.cero != null) {
                e.cero
            } else if (e.clave == "ftp" && Cfg.num("zonasWModo", 0) == 0 && (Cfg.perfilActual()?.ftp ?: 0) > 0) {
                "$v (en uso el del Karoo: ${Cfg.perfilActual()?.ftp})"
            } else {
                v.toString()
            }
        }
        is Lista -> {
            val v = Cfg.num(e.clave, e.valores[0])
            val i = e.valores.indexOf(v).coerceAtLeast(0)
            e.textos[i]
        }
    }

    private fun refrescar() {
        for ((_, entradas) in secciones) for (e in entradas) subtextos[e.clave]?.text = valorTexto(e)
    }

    private fun editar(e: E) {
        when (e) {
            is Lista -> {
                val actual = e.valores.indexOf(Cfg.num(e.clave, e.valores[0])).coerceAtLeast(0)
                AlertDialog.Builder(this)
                    .setTitle(e.titulo)
                    .setSingleChoiceItems(e.textos, actual) { d, i ->
                        Cfg.guardar(e.clave, e.valores[i])
                        refrescar()
                        d.dismiss()
                    }
                    .setNegativeButton("Cancelar", null)
                    .show()
            }
            is Num -> {
                val campo = EditText(this).apply {
                    inputType = InputType.TYPE_CLASS_NUMBER
                    setText(Cfg.num(e.clave, e.def).toString())
                    textSize = 28f
                    gravity = Gravity.START
                    setSelectAllOnFocus(true)
                }
                val ayuda = if (e.cero != null) "\n0 = ${e.cero.lowercase()}" else ""
                AlertDialog.Builder(this)
                    .setTitle(e.titulo)
                    .setMessage("Entre ${e.min} y ${e.max}$ayuda")
                    .setView(campo)
                    .setPositiveButton("Guardar") { _, _ ->
                        val v = campo.text.toString().toIntOrNull()
                        if (v != null) {
                            Cfg.guardar(e.clave, v.coerceIn(e.min, e.max))
                            refrescar()
                        }
                    }
                    .setNegativeButton("Cancelar", null)
                    .show()
                campo.requestFocus()
            }
        }
    }
}
