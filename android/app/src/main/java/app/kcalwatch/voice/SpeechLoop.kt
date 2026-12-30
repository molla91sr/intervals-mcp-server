package app.kcalwatch.voice

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * Listens until it is told to stop. The phone's speech recognition ends by itself at each longer
 * pause, so it is started again as often as needed and the parts are joined. Main thread only.
 */
class SpeechLoop(
    private val context: Context,
    private val onText: (String) -> Unit,
    /** All that was heard, and a reason if it ended other than by [stop]. */
    private val onEnd: (String, Problem?) -> Unit,
) {
    enum class Problem(val message: String) {
        MISSING("Su questo telefono manca il riconoscimento vocale. Installa o attiva Servizi vocali di Google."),
        MICROPHONE("Il telefono non concede il microfono."),
        LANGUAGE("Manca l'italiano nel riconoscimento vocale del telefono."),
        FAILED("Il riconoscimento vocale non risponde."),
    }

    private val main = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(AudioManager::class.java)
    private var recognizer: SpeechRecognizer? = null
    internal var ear: RecognitionListener? = null
        private set
    private val parts = mutableListOf<String>()
    private var partial = ""

    /** Counts the sessions, so that a late word from an old one is not taken for a new one. */
    private var session = 0
    private var listening = false
    private var stopping = false
    private var ended = false
    private var failures = 0
    private var startedAt = 0L

    /** One long session where the phone offers it: fewer gaps, fewer beeps. */
    private var segmented = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    private val text get() = (parts + partial).filter { it.isNotBlank() }.joinToString(" ")

    fun start() {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) return end(Problem.MISSING)
        listen()
    }

    fun stop() {
        if (stopping || ended) return
        stopping = true
        if (!listening) return end(null)
        recognizer?.stopListening()
        // The last words come within moments. If not, those already seen have to do.
        main.postDelayed({ end(null) }, LAST_WORDS_MS)
    }

    /** Gives up without a word to anyone. */
    fun cancel() {
        ended = true
        release()
    }

    private fun listen() {
        if (ended) return
        if (stopping) return end(null)
        session++
        listening = true
        startedAt = SystemClock.elapsedRealtime()
        val active = recognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also { recognizer = it }
        ear = Ear(session)
        active.setRecognitionListener(ear)
        active.startListening(request())
        watchSilence()
    }

    private fun request() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "it-IT")
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        // Whole numbers: given a Long, Google's service falls back to a short single phrase.
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, PAUSE_MS)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, PAUSE_MS)
        if (segmented && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, SESSION_MS)
            putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS)
        }
    }

    /** A microphone that somebody forgot has to close by itself. */
    private fun watchSilence() {
        main.removeCallbacks(silence)
        main.postDelayed(silence, SILENCE_MS)
    }

    private val silence = Runnable { stop() }

    private fun again(delay: Long = 0) {
        listening = false
        if (stopping) return end(null)
        quietly()
        main.postDelayed({ listen() }, delay)
    }

    /** The service beeps at each start. Once is useful, again in mid-sentence is not. */
    private fun quietly() {
        if (muted || audio.isStreamMute(AudioManager.STREAM_MUSIC)) return
        if (!adjust(AudioManager.ADJUST_MUTE)) return
        muted = true
        main.postDelayed(loud, BEEP_MS)
    }

    private var muted = false
    private val loud = Runnable { unmute() }

    private fun unmute() {
        if (!muted) return
        muted = false
        main.removeCallbacks(loud)
        adjust(AudioManager.ADJUST_UNMUTE)
    }

    private fun adjust(how: Int): Boolean = try {
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, how, 0)
        true
    } catch (_: SecurityException) {
        // Do not disturb is on, and then nothing beeps.
        false
    }

    private fun renew() {
        recognizer?.destroy()
        recognizer = null
    }

    private fun release() {
        session++
        main.removeCallbacksAndMessages(null)
        unmute()
        renew()
    }

    private fun keep(results: Bundle?) {
        val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
        val words = heard?.takeIf { it.isNotBlank() } ?: partial
        partial = ""
        if (words.isNotBlank()) {
            parts += words.trim()
            failures = 0
            watchSilence()
        }
        onText(text)
    }

    private fun end(problem: Problem?) {
        if (ended) return
        ended = true
        release()
        onEnd(text, problem)
    }

    private inner class Ear(private val own: Int) : RecognitionListener {
        private val current get() = own == session && !ended

        override fun onPartialResults(partialResults: Bundle?) {
            if (!current) return
            val heard = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            if (heard.isBlank() || heard == partial) return
            partial = heard
            failures = 0
            watchSilence()
            onText(text)
        }

        override fun onSegmentResults(segmentResults: Bundle) {
            if (current) keep(segmentResults)
        }

        override fun onEndOfSegmentedSession() {
            if (!current) return
            keep(null)
            again()
        }

        override fun onResults(results: Bundle?) {
            if (!current) return
            keep(results)
            again()
        }

        override fun onError(error: Int) {
            if (!current) return
            keep(null)
            val pause = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
            val short = SystemClock.elapsedRealtime() - startedAt < SHORT_MS
            if (pause && !short) return again()
            if (stopping) return end(null)
            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) return end(Problem.MICROPHONE)
            failures++
            // It may be the long session that this phone does not like.
            segmented = false
            renew()
            if (failures <= MAX_FAILURES) return again(RETRY_MS * failures)
            end(if (error in LANGUAGE_ERRORS) Problem.LANGUAGE else Problem.FAILED)
        }

        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private companion object {
        const val PAUSE_MS = 10_000
        const val SESSION_MS = 300_000
        const val SILENCE_MS = 120_000L
        const val LAST_WORDS_MS = 3_000L
        const val BEEP_MS = 900L
        const val SHORT_MS = 600L
        const val RETRY_MS = 300L
        const val MAX_FAILURES = 4
        val LANGUAGE_ERRORS = setOf(SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)
    }
}
