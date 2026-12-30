package app.kcalwatch.ui

import android.Manifest.permission.POST_NOTIFICATIONS
import android.Manifest.permission.RECORD_AUDIO
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.kcalwatch.data.Store
import app.kcalwatch.voice.Report
import app.kcalwatch.voice.Voice
import app.kcalwatch.voice.VoiceService
import app.kcalwatch.voice.VoiceState
import app.kcalwatch.widget.KcalWidget
import app.kcalwatch.widget.Lcd
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * The dictation of the widget with a screen: asks once for the microphone, shows all that is heard,
 * and takes a typed sentence just as well.
 */
class DictationActivity : ComponentActivity() {
    private lateinit var kit: Kit
    private lateinit var status: TextView
    private lateinit var heard: TextView
    private lateinit var result: LinearLayout
    private lateinit var talk: Button

    /** The person has just asked to dictate, so listen as soon as the screen is there. */
    private var wantsToListen = false

    private val text by lazy {
        kit.field(
            "Es. peso 70 e mezzo, a pranzo 100 grammi di pasta",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
        )
    }

    private val permission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (VoiceService.allowed(this)) {
            // From now on the key of the widget listens by itself.
            Store(this).talkInApp = false
            KcalWidget.redraw(this)
            VoiceService.tap(this)
        } else {
            status.text = "Serve il permesso del microfono."
            result.removeAllViews()
            result.addView(kit.button("Apri i permessi") {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            })
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        kit = Kit(this)
        status = kit.label("", 20f)
        heard = kit.label("", 18f)
        result = kit.column()
        talk = kit.button("Detta", Lcd.RED) { talk() }.apply {
            textSize = 22f
            minHeight = kit.dp(84)
        }
        val body = kit.column()
        body.addView(kit.label("DETTA", 22f, Lcd.CASE_TEXT))
        body.addView(kit.glass().apply {
            addView(status)
            addView(heard)
            addView(result)
        })
        body.addView(talk)
        body.addView(kit.glass().apply {
            addView(kit.hint("Oppure scrivi:"))
            addView(text)
            addView(kit.button("Salva il testo scritto") { save() })
        })
        body.addView(kit.button("Chiudi") { finish() })
        kit.screen(this, body)
        wantsToListen = savedInstanceState == null && intent.getBooleanExtra(LISTEN, false)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { Voice.state.collect(::show) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        wantsToListen = intent.getBooleanExtra(LISTEN, false)
    }

    override fun onResume() {
        super.onResume()
        if (!wantsToListen) return
        wantsToListen = false
        if (!Voice.state.value.busy) talk()
    }

    private fun talk() {
        when {
            VoiceService.allowed(this) -> VoiceService.tap(this)
            // The notice carries a stop button, for when the widget is out of sight.
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> permission.launch(arrayOf(RECORD_AUDIO, POST_NOTIFICATIONS))
            else -> permission.launch(arrayOf(RECORD_AUDIO))
        }
    }

    private fun save() {
        val words = text.text.toString().trim()
        if (words.isEmpty()) {
            text.error = "Scrivi prima qualcosa"
            return
        }
        text.setText("")
        VoiceService.write(this, words)
    }

    private fun show(state: VoiceState) {
        talk.text = if (state is VoiceState.Listening) "■  Stop" else "Detta"
        talk.isEnabled = state !is VoiceState.Thinking
        when (state) {
            VoiceState.Idle -> if (result.childCount == 0) {
                status.text = "Tocca Detta e parla quanto vuoi. Tocca Stop per finire."
                heard.text = "Pasti, peso, sonno, RPE, come ti senti: finisce tutto al suo posto."
            }
            is VoiceState.Listening -> {
                result.removeAllViews()
                status.text = "Ti ascolto…"
                heard.text = state.text
            }
            is VoiceState.Thinking -> {
                result.removeAllViews()
                status.text = "Calcolo e salvo…"
                heard.text = state.text
            }
            is VoiceState.Done -> show(state.report)
        }
    }

    private fun show(report: Report) {
        status.text = report.title
        heard.text = ""
        result.removeAllViews()
        for ((name, value) in report.lines) {
            result.addView(kit.row().apply {
                addView(kit.label(name).weighted(1f))
                addView(kit.label(value))
            })
        }
        report.macros?.let {
            result.addView(kit.label("Carbo ${it.carbs.roundToInt()} · Proteine ${it.protein.roundToInt()} · Grassi ${it.fat.roundToInt()} g"))
        }
        if (report.note.isNotEmpty()) result.addView(kit.hint(report.note))
        if (report.canUndo) result.addView(kit.button("Annulla il pasto") { VoiceService.undo(this) })
        if (result.childCount == 0) result.addView(kit.hint(" "))
    }

    companion object {
        const val LISTEN = "listen"
    }
}
