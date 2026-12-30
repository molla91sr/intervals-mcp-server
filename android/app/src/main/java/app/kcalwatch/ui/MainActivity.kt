package app.kcalwatch.ui

import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.text.InputType
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import app.kcalwatch.core.DayView
import app.kcalwatch.core.FoodEntry
import app.kcalwatch.core.Moment
import app.kcalwatch.core.Source
import app.kcalwatch.data.Store
import app.kcalwatch.widget.KcalWidget
import app.kcalwatch.widget.Lcd
import app.kcalwatch.widget.LcdRenderer
import app.kcalwatch.widget.RefreshWorker
import java.time.LocalDate
import java.util.UUID
import kotlin.math.roundToInt

/** Today's diary: what was eaten, what was done, and how the numbers come about. */
class MainActivity : ComponentActivity() {
    private lateinit var store: Store
    private lateinit var kit: Kit
    private lateinit var body: LinearLayout

    // Kept in a field, since the preferences hold their listeners only weakly.
    private val onChange = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        // A refresh in the background must not wipe out what is being typed.
        if (listOf(name, kcal).none { it.hasFocus() && it.text.isNotEmpty() }) show()
    }
    private val name by lazy {
        kit.field("Alimento", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
    }
    private val kcal by lazy { kit.field("Kcal", InputType.TYPE_CLASS_NUMBER) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        kit = Kit(this)
        body = kit.column()
        kit.screen(this, body)
        if (!store.configured) startActivity(Intent(this, SettingsActivity::class.java))
    }

    override fun onStart() {
        super.onStart()
        store.listen(onChange)
        show()
    }

    override fun onStop() {
        store.unlisten(onChange)
        super.onStop()
    }

    private fun show() {
        val today = LocalDate.now()
        val view = store.dayView(today)
        body.removeAllViews()
        body.addView(kit.label("KCAL WATCH", 22f, Lcd.CASE_TEXT))
        body.addView(balance(view))
        body.addView(diary(today, store.food(today)))
        body.addView(activities(view))
        body.addView(kit.button("Aggiorna i dati") {
            RefreshWorker.now(this)
            Toast.makeText(this, "Aggiornamento avviato", Toast.LENGTH_SHORT).show()
        })
        body.addView(kit.button("Impostazioni") { startActivity(Intent(this, SettingsActivity::class.java)) })
    }

    private fun balance(view: DayView) = kit.glass().apply {
        val remaining = view.remainingKcal
        if (remaining == null) {
            addView(kit.title("Completa il profilo"))
            addView(kit.hint("Servono peso, altezza, data di nascita e sesso per calcolare il consumo di base."))
        } else {
            addView(kit.label(if (remaining >= 0) "Ancora da mangiare" else "Mangiate in più"))
            addView(kit.number("${kotlin.math.abs(remaining)}", 42f))
            addView(line("Consumo di base", "${view.baseKcal} kcal"))
        }
        val estimated = if (view.doneKcalEstimated) " (in parte stimate)" else ""
        addView(line("Allenamento fatto$estimated", "${view.doneKcal} kcal"))
        addView(line("Allenamento ancora previsto", "${view.pendingKcal} kcal"))
        addView(line("Mangiate in attività", "${view.eatenActivityKcal} kcal"))
        addView(line("Mangiate nella giornata", "${view.eatenDayKcal} kcal"))
        view.eatenMacros?.run {
            addView(line("Carboidrati", "${carbs.roundToInt()} g"))
            addView(line("Proteine", "${protein.roundToInt()} g"))
            addView(line("Grassi", "${fat.roundToInt()} g"))
        }
        if (view.macrosPartial) addView(kit.hint("Le voci scritte a mano, o salvate da una versione precedente, contano solo nelle calorie."))
        val waiting = store.outbox.size
        if (waiting > 0) addView(kit.hint("Da inviare a Intervals: $waiting. Parte con il prossimo aggiornamento."))
        view.warnings.forEach { addView(kit.hint("Attenzione: ${it.label.lowercase()}")) }
        if (view.withoutData > 0) {
            addView(kit.hint("${view.withoutData} attività senza dati: Intervals le riceve vuote da Strava. Collega Strava per contarle."))
        }
    }

    private fun diary(today: LocalDate, food: List<FoodEntry>) = kit.glass().apply {
        addView(kit.title("Mangiato oggi"))
        if (food.isEmpty()) addView(kit.hint("Ancora niente."))
        for (moment in Moment.entries) {
            val entries = food.filter { it.moment == moment }
            if (entries.isEmpty()) continue
            addView(kit.hint("${moment.label} · ${entries.sumOf { it.kcal }} KCAL"))
            for (entry in entries) addView(entry(today, entry))
        }
        addView(kit.button("Detta", Lcd.RED) {
            startActivity(Intent(this@MainActivity, DictationActivity::class.java).putExtra(DictationActivity.LISTEN, true))
        })
        addView(kit.button("Scrivi una frase") { startActivity(Intent(this@MainActivity, DictationActivity::class.java)) })
        addView(kit.hint("Oppure aggiungi a mano:"))
        for (field in listOf(name, kcal)) {
            // The fields outlive each redraw of the screen.
            (field.parent as? ViewGroup)?.removeView(field)
            addView(field)
        }
        val add = { moment: Moment ->
            val value = kcal.text.toString().toIntOrNull()
            if (value == null || value !in 0..9999) {
                kcal.error = "Scrivi le calorie"
            } else {
                val id = UUID.randomUUID().toString()
                val what = name.text.toString().trim().ifEmpty { "Voce manuale" }
                name.setText("")
                kcal.setText("")
                store.addFood(today, listOf(FoodEntry(id, id, what, "", value, moment)))
                KcalWidget.redraw(this@MainActivity)
            }
        }
        addView(kit.row().apply {
            addView(kit.button("In attività") { add(Moment.ACTIVITY) }.weighted(1f))
            addView(kit.label(" "))
            addView(kit.button("Giornata") { add(Moment.DAY) }.weighted(1f))
        })
    }

    private fun entry(today: LocalDate, entry: FoodEntry) = kit.row().apply {
        val quantity = if (entry.quantity.isBlank()) "" else ", ${entry.quantity}"
        addView(kit.column().apply {
            addView(kit.label(entry.name + quantity))
            entry.macros?.let { addView(kit.hint("C ${it.carbs.roundToInt()} · P ${it.protein.roundToInt()} · G ${it.fat.roundToInt()} g")) }
        }.weighted(1f))
        addView(kit.label("${entry.kcal} kcal").apply { setPadding(kit.dp(8), 0, kit.dp(8), 0) })
        addView(kit.button("✕") {
            store.removeFood(today) { it.id == entry.id }
            KcalWidget.redraw(this@MainActivity)
        }.apply {
            contentDescription = "Elimina ${entry.name}"
            layoutParams = LinearLayout.LayoutParams(kit.dp(48), kit.dp(48))
            minWidth = 0
            minimumWidth = 0
            setPadding(0, 0, 0, 0)
        })
    }

    private fun activities(view: DayView) = kit.glass().apply {
        addView(kit.title("Attività di oggi"))
        if (view.activities.isEmpty()) addView(kit.hint("Nessuna attività registrata."))
        for (activity in view.activities) {
            val from = when {
                activity.sources.size > 1 -> "Intervals e Strava, contata una volta"
                Source.STRAVA in activity.sources -> "solo Strava"
                else -> "solo Intervals"
            }
            addView(kit.label(activity.name))
            val kcal = activity.kcal?.let { "$it kcal" + if (activity.kcalEstimated) " (stima)" else "" }
            val facts = if (activity.shell) listOf("dati non disponibili")
            else listOfNotNull(LcdRenderer.duration(activity.movingSec), kcal)
            addView(kit.hint((facts + from).joinToString(" · ")))
        }
    }

    private fun line(name: String, value: String) = kit.row().apply {
        addView(kit.label(name).weighted(1f))
        addView(kit.label(value))
    }
}
