package app.kcalwatch.voice

import android.Manifest.permission.RECORD_AUDIO
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.content.pm.ServiceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.kcalwatch.R
import app.kcalwatch.data.Store
import app.kcalwatch.ui.DictationActivity
import app.kcalwatch.widget.KcalWidget
import app.kcalwatch.widget.RefreshWorker
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * One tap starts it and it listens, the next tap ends that and it saves what it heard. It runs
 * without any screen, straight from the key of the widget.
 */
class VoiceService : Service() {
    private var loop: SpeechLoop? = null
    private var startedAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!enterForeground()) {
            Store(this).talkInApp = true
            finish(Report("MICROFONO NON CONCESSO", note = "Tocca di nuovo DETTA: si apre Kcal Watch e ascolta da lì."))
            return START_NOT_STICKY
        }
        val listening = loop
        when {
            // The first tap can arrive twice.
            listening != null -> if (SystemClock.elapsedRealtime() - startedAt > DOUBLE_TAP_MS) listening.stop()
            Voice.state.value is VoiceState.Thinking -> Unit
            else -> listen()
        }
        return START_NOT_STICKY
    }

    private fun listen() {
        startedAt = SystemClock.elapsedRealtime()
        takeAudio()
        buzz(START_BUZZ)
        show(VoiceState.Listening(""))
        afterwards.launch(Dispatchers.Default) { PhoneReader.prepare() }
        loop = SpeechLoop(this, onText = { show(VoiceState.Listening(it)) }, onEnd = ::heard).also { it.start() }
    }

    private fun heard(text: String, problem: SpeechLoop.Problem?) {
        loop = null
        buzz(STOP_BUZZ)
        giveAudioBack()
        if (text.isBlank() && problem != null) {
            if (problem == SpeechLoop.Problem.MICROPHONE) Store(this).talkInApp = true
            return finish(Report("DETTATURA NON RIUSCITA", note = problem.message))
        }
        // What was said gets saved even if the system ends the service now.
        afterwards.launch {
            process(applicationContext, text)
            leave()
        }
    }

    private fun finish(report: Report) {
        conclude(applicationContext, report)
        leave()
    }

    private fun leave() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun show(state: VoiceState) = show(applicationContext, state)

    override fun onDestroy() {
        loop?.cancel()
        giveAudioBack()
        if (Voice.state.value is VoiceState.Listening) show(VoiceState.Idle)
        super.onDestroy()
    }

    // --- the microphone in the foreground ---

    private fun enterForeground(): Boolean {
        val allowed = ContextCompat.checkSelfPermission(this, RECORD_AUDIO) == PERMISSION_GRANTED
        if (allowed) {
            try {
                ServiceCompat.startForeground(this, NOTICE, notice(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
                return true
            } catch (_: SecurityException) {
            } catch (_: IllegalStateException) {
            }
        }
        // The system insists that a service it has started shows itself, even one that gives up.
        val brief = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE else 0
        try {
            ServiceCompat.startForeground(this, NOTICE, notice(), brief)
        } catch (_: IllegalStateException) {
        }
        return false
    }

    private fun notice(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.voice_channel), NotificationManager.IMPORTANCE_LOW),
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(getString(R.string.voice_listening))
            .setContentText(getString(R.string.voice_stop_hint))
            .setContentIntent(toggle(this))
            .addAction(0, getString(R.string.voice_stop), toggle(this))
            .setOngoing(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun buzz(pattern: LongArray) =
        getSystemService(Vibrator::class.java).vibrate(VibrationEffect.createWaveform(pattern, -1))

    /** Music pauses while the person speaks, and goes on afterwards. */
    private val focus by lazy { AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE).build() }
    private var hasAudio = false

    private fun takeAudio() {
        hasAudio = true
        getSystemService(AudioManager::class.java).requestAudioFocus(focus)
    }

    private fun giveAudioBack() {
        if (!hasAudio) return
        hasAudio = false
        getSystemService(AudioManager::class.java).abandonAudioFocusRequest(focus)
    }

    companion object {
        private const val CHANNEL = "voice"
        private const val NOTICE = 1
        private const val DOUBLE_TAP_MS = 700L
        private const val SHOW_REPORT_MS = 25_000L
        private val START_BUZZ = longArrayOf(0, 60)
        private val STOP_BUZZ = longArrayOf(0, 40, 90, 40)

        /** Outlives the service, to put the day back on the display after the report. */
        private val afterwards = CoroutineScope(SupervisorJob() + Dispatchers.Main)

        private fun show(app: Context, state: VoiceState) {
            Voice.set(state)
            KcalWidget.redrawSoon(app)
        }

        private suspend fun process(app: Context, text: String) {
            show(app, VoiceState.Thinking(text))
            val report = try {
                withContext(Dispatchers.Default) { Recorder(Store(app)).record(text) }
            } catch (e: Exception) {
                // Whatever went wrong, the person gets the words back instead of a crash.
                Log.e("KcalWatch", "Dictation not saved", e)
                Report("NON SALVATO", note = "Errore imprevisto. Avevi detto: $text")
            }
            conclude(app, report)
            RefreshWorker.now(app)
        }

        private fun conclude(app: Context, report: Report) {
            val done = VoiceState.Done(report)
            show(app, done)
            afterwards.launch {
                delay(SHOW_REPORT_MS)
                if (Voice.state.value === done) show(app, VoiceState.Idle)
            }
        }

        /** The same for a text that was typed. */
        fun write(context: Context, text: String) {
            if (Voice.state.value.busy) return
            afterwards.launch { process(context.applicationContext, text) }
        }

        /** Takes back the last meal. */
        fun undo(context: Context) {
            val gone = Store(context).undoFood(LocalDate.now())
            if (gone.isNotEmpty()) conclude(context.applicationContext, Report.undone(gone))
        }

        fun allowed(context: Context) = ContextCompat.checkSelfPermission(context, RECORD_AUDIO) == PERMISSION_GRANTED

        /** Starts or ends a dictation from a screen of the app. */
        fun tap(context: Context) = ContextCompat.startForegroundService(context, Intent(context, VoiceService::class.java))

        /** The same from the widget or the notification. */
        fun toggle(context: Context): PendingIntent = PendingIntent.getForegroundService(
            context,
            0,
            Intent(context, VoiceService::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        /** What the widget's key does: listen at once, or first open the app if the microphone needs that. */
        fun key(context: Context): PendingIntent {
            if (Voice.state.value.busy || allowed(context) && !Store(context).talkInApp) return toggle(context)
            return PendingIntent.getActivity(
                context,
                1,
                Intent(context, DictationActivity::class.java)
                    .putExtra(DictationActivity.LISTEN, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}
