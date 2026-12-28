package app.kcalwatch.ui

import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.text.InputType
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import app.kcalwatch.data.Store
import app.kcalwatch.food.FoodEstimate
import app.kcalwatch.food.FoodEstimator
import app.kcalwatch.food.FoodException
import app.kcalwatch.widget.KcalWidget
import app.kcalwatch.widget.Lcd
import java.time.LocalDate
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Listens, lets Claude work out the calories, saves them, and offers to take them back. */
class DictationActivity : ComponentActivity() {
    private lateinit var store: Store
    private lateinit var kit: Kit
    private lateinit var status: TextView
    private lateinit var result: LinearLayout
    private var running: Job? = null

    private val text by lazy {
        kit.field(
            "Es. durante l'uscita due gel e una borraccia, a pranzo 100 grammi di pasta",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
        )
    }

    private val listen = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val heard = it.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (heard.isNullOrBlank()) {
            status.text = "Non ho sentito nulla. Riprova o scrivi qui sotto."
        } else {
            text.setText(heard)
            estimate()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        kit = Kit(this)
        status = kit.label("Cosa hai mangiato o bevuto?", 18f)
        result = kit.column()
        val body = kit.column()
        body.addView(kit.label("DETTA PASTO", 22f, Lcd.CASE_TEXT))
        body.addView(kit.glass().apply {
            addView(status)
            addView(text)
            addView(result)
        })
        body.addView(kit.button("Detta", Lcd.RED) { dictate() })
        body.addView(kit.button("Calcola il testo scritto") { estimate() })
        body.addView(kit.button("Chiudi") { finish() })
        kit.screen(this, body)

        if (store.claudeKey == null) {
            status.text = "Manca la chiave Claude. Aggiungila nelle impostazioni."
        } else if (savedInstanceState == null) {
            dictate()
        }
    }

    private fun dictate() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "it-IT")
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Cosa hai mangiato, in attività e nella giornata?")
            // Time to think between one food and the next.
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 3000L)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 3000L)
        // Asked first: a launch that fails still sends an empty result, which would hide the reason.
        if (intent.resolveActivity(packageManager) == null) {
            status.text = "Su questo telefono manca la dettatura Google. Scrivi qui sotto."
        } else {
            listen.launch(intent)
        }
    }

    private fun estimate() {
        val words = text.text.toString().trim()
        val key = store.claudeKey
        when {
            running?.isActive == true -> return
            key == null -> status.text = "Manca la chiave Claude. Aggiungila nelle impostazioni."
            words.isEmpty() -> status.text = "Detta o scrivi prima cosa hai mangiato."
            else -> running = lifecycleScope.launch {
                result.removeAllViews()
                status.text = "Claude sta calcolando…"
                try {
                    show(FoodEstimator(key).estimate(words))
                } catch (e: FoodException) {
                    status.text = e.message
                }
            }
        }
    }

    private fun show(estimate: FoodEstimate) {
        val entries = estimate.entries
        if (entries.isEmpty()) {
            status.text = estimate.note.ifBlank { "Non ho trovato alimenti nel testo." }
            return
        }
        val day = LocalDate.now()
        store.addFood(day, entries)
        KcalWidget.redraw(this)
        // The text has been used: a second tap must not save the same meal twice.
        text.setText("")
        status.text = "Salvate ${entries.sumOf { it.kcal }} kcal"
        for (entry in entries) {
            result.addView(kit.row().apply {
                addView(kit.label("${entry.name}, ${entry.quantity}").weighted(1f))
                addView(kit.label("${entry.kcal} kcal"))
            })
            result.addView(kit.hint(entry.moment.label))
        }
        if (estimate.note.isNotBlank()) result.addView(kit.hint(estimate.note))
        val undo = kit.button("Annulla") {}
        undo.setOnClickListener {
            store.removeFood(day) { it.batch == entries.first().batch }
            KcalWidget.redraw(this)
            result.removeAllViews()
            undo.visibility = View.GONE
            status.text = "Annullato: non ho salvato nulla."
        }
        result.addView(undo)
    }
}
