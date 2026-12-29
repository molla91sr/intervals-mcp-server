package app.kcalwatch.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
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
import app.kcalwatch.food.ClaudeApp
import app.kcalwatch.food.FoodEstimate
import app.kcalwatch.food.FoodEstimator
import app.kcalwatch.food.FoodException
import app.kcalwatch.food.OpenQuestion
import app.kcalwatch.widget.KcalWidget
import app.kcalwatch.widget.Lcd
import java.time.LocalDate
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Listens, lets Claude work out the calories, saves them, and offers to take them back. With an API
 * key Claude answers right here. Without one the Claude app does, and its copied answer is picked up
 * when the person comes back.
 */
class DictationActivity : ComponentActivity() {
    private lateinit var store: Store
    private lateinit var kit: Kit
    private lateinit var status: TextView
    private lateinit var result: LinearLayout
    private var running: Job? = null

    /** The person has just asked to dictate, so listen as soon as the screen is there. */
    private var justOpened = false

    /** The last copied text that was looked at: the phone reports each look to the person. */
    private var seenClip = 0L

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
        justOpened = savedInstanceState == null
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        justOpened = true
        if (hasWindowFocus()) arrive()
    }

    /** Only a screen in focus may look at what has been copied. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) arrive()
    }

    private fun arrive() {
        val opened = justOpened
        justOpened = false
        val question = store.question
        if (question != null) {
            if (collect(question)) return
            if (System.currentTimeMillis() - question.askedAt < WAIT_MS) return
        }
        if (opened) dictate()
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
            words.isEmpty() -> status.text = "Detta o scrivi prima cosa hai mangiato."
            key == null -> askApp(words)
            else -> running = lifecycleScope.launch {
                result.removeAllViews()
                status.text = "Claude sta calcolando…"
                try {
                    show(FoodEstimator(key).estimate(words), LocalDate.now())
                } catch (e: FoodException) {
                    status.text = e.message
                    result.addView(kit.button("Chiedi all'app Claude") { askApp(words) })
                }
            }
        }
    }

    // --- the way through the Claude app ---

    private fun askApp(words: String) {
        val question = ClaudeApp.question(words)
        store.question = question
        waitFor(question)
        openClaude(question)
    }

    private fun openClaude(question: OpenQuestion) {
        try {
            startActivity(ClaudeApp.intent(question, packageManager))
        } catch (_: ActivityNotFoundException) {
            status.text = "Non trovo l'app Claude. Copia la richiesta e incollala dove usi Claude."
        }
    }

    private fun waitFor(question: OpenQuestion) {
        status.text = "In Claude: invia il messaggio, copia la risposta e torna qui."
        result.removeAllViews()
        result.addView(kit.button("Incolla la risposta", Lcd.RED) { collect(question, asked = true) })
        result.addView(kit.button("Riapri Claude") {
            waitFor(question)
            openClaude(question)
        })
        result.addView(kit.button("Copia la richiesta") {
            clipboard.setPrimaryClip(ClipData.newPlainText("Kcal Watch", ClaudeApp.prompt(question)))
            status.text = "Richiesta copiata: incollala in Claude, poi copia la risposta e torna qui."
        })
    }

    private val clipboard get() = getSystemService(ClipboardManager::class.java)

    /** Saves the answer if it has been copied. Unasked it looks at each newly copied text once. */
    private fun collect(question: OpenQuestion, asked: Boolean = false): Boolean {
        if (result.childCount == 0) waitFor(question)
        val copied = clipboard.primaryClipDescription?.timestamp ?: 0L
        if (!asked && (copied <= question.askedAt || copied == seenClip)) return false
        seenClip = copied
        val clip = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)
        try {
            val estimate = ClaudeApp.read(clip?.toString().orEmpty(), question)
            if (estimate != null) {
                store.question = null
                show(estimate, question.day)
                return true
            }
            if (asked) status.text = "Nel testo copiato non c'è la risposta di Claude. Copiala tutta e riprova."
        } catch (e: FoodException) {
            status.text = e.message
        }
        return false
    }

    // --- the result ---

    private fun show(estimate: FoodEstimate, day: LocalDate) {
        result.removeAllViews()
        val entries = estimate.entries
        if (entries.isEmpty()) {
            status.text = estimate.note.ifBlank { "Non ho trovato alimenti nel testo." }
            return
        }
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

    private companion object {
        /** So long the key of the widget waits for an answer before it listens for a new meal. */
        const val WAIT_MS = 10 * 60 * 1000L
    }
}
