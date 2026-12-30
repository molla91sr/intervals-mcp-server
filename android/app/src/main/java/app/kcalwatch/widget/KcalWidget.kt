package app.kcalwatch.widget

import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.widget.RemoteViews
import app.kcalwatch.R
import app.kcalwatch.core.DayView
import app.kcalwatch.data.Store
import app.kcalwatch.ui.MainActivity
import app.kcalwatch.ui.SettingsActivity
import app.kcalwatch.voice.Voice
import app.kcalwatch.voice.VoiceService
import app.kcalwatch.voice.VoiceState
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class KcalWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        draw(context, manager, ids)
        RefreshWorker.schedule(context)
        RefreshWorker.now(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        id: Int,
        options: Bundle,
    ) = draw(context, manager, intArrayOf(id))

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH) {
            redraw(context, refreshing = true)
            RefreshWorker.now(context)
        }
    }

    override fun onDisabled(context: Context) = RefreshWorker.cancel(context)

    companion object {
        private const val ACTION_REFRESH = "app.kcalwatch.REFRESH"

        /** A picture beyond this gains nothing, and the system limits what a widget may hold. */
        private const val MAX_PIXELS = 1_900_000.0
        private const val REST_MS = 600L

        fun redraw(context: Context, refreshing: Boolean = false) {
            val manager = AppWidgetManager.getInstance(context)
            draw(context, manager, idsOf(context, manager), refreshing)
        }

        private val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        private val waiting = AtomicBoolean()
        private val turn = Mutex()

        /** For what changes with each spoken word: draws the latest state, a picture or two a second. */
        fun redrawSoon(context: Context) {
            if (!waiting.compareAndSet(false, true)) return
            val app = context.applicationContext
            background.launch {
                turn.withLock {
                    // From here on a new state asks for a picture of its own.
                    waiting.set(false)
                    redraw(app)
                    delay(REST_MS)
                }
            }
        }

        fun placed(context: Context) = idsOf(context, AppWidgetManager.getInstance(context)).isNotEmpty()

        private fun idsOf(context: Context, manager: AppWidgetManager) =
            manager.getAppWidgetIds(ComponentName(context, KcalWidget::class.java))

        /** One at a time, so that the latest state is also the last one drawn. */
        @Synchronized
        private fun draw(
            context: Context,
            manager: AppWidgetManager,
            ids: IntArray,
            refreshing: Boolean = false,
        ) {
            if (ids.isEmpty()) return
            val store = Store(context)
            val view = store.dayView()
            val status = DisplayStatus(store.configured, refreshing, Voice.state.value)
            val renderer = LcdRenderer(context)
            for (id in ids) {
                val (width, height) = sizePx(context, manager.getAppWidgetOptions(id))
                val views = RemoteViews(context.packageName, R.layout.widget)
                views.setImageViewBitmap(R.id.display, renderer.render(view, status, width, height))
                views.setContentDescription(R.id.open, describe(view, status))
                val home = if (status.configured) MainActivity::class.java else SettingsActivity::class.java
                views.setOnClickPendingIntent(R.id.open, open(context, home))
                views.setOnClickPendingIntent(R.id.diary, open(context, home))
                views.setOnClickPendingIntent(R.id.talk, VoiceService.key(context))
                views.setContentDescription(R.id.talk, context.getString(if (status.voice.busy) R.string.voice_stop else R.string.talk))
                views.setOnClickPendingIntent(R.id.refresh, refresh(context))
                manager.updateAppWidget(id, views)
            }
        }

        private fun open(context: Context, screen: Class<out Activity>): PendingIntent {
            val intent = Intent(context, screen).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return PendingIntent.getActivity(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private fun refresh(context: Context): PendingIntent = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, KcalWidget::class.java).setAction(ACTION_REFRESH),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        /** Launchers report the upright size as smallest width and largest height. */
        private fun sizePx(context: Context, options: Bundle): Pair<Int, Int> {
            val upright = context.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
            fun dp(key: String, fallback: Int) = options.getInt(key).takeIf { it > 0 } ?: fallback
            val width = dp(
                if (upright) AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH
                else AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH,
                350,
            )
            val height = dp(
                if (upright) AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT
                else AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,
                450,
            )
            val density = context.resources.displayMetrics.density.toDouble()
            val pixels = width * density * height * density
            val scale = density * min(1.0, sqrt(MAX_PIXELS / pixels))
            return max(1, (width * scale).toInt()) to max(1, (height * scale).toInt())
        }

        /** The same content for a screen reader. */
        internal fun describe(view: DayView, status: DisplayStatus): String {
            when (val voice = status.voice) {
                is VoiceState.Listening -> return "Ti ascolto. Tocca STOP per finire."
                is VoiceState.Thinking -> return "Calcolo."
                is VoiceState.Done -> return voice.report.run { (listOf(title) + lines.map { "${it.first} ${it.second}" } + note).joinToString(". ") }
                VoiceState.Idle -> Unit
            }
            if (!status.configured) return "Kcal Watch. Tocca per collegare Intervals e Strava."
            return buildString {
                append("Allenamento fatto oggi: ${LcdRenderer.duration(view.doneSec)}, ${view.doneKcal} calorie. ")
                append("Previsto: ${LcdRenderer.duration(view.plannedSec)}, ${view.plannedKcal} calorie. ")
                view.pending.forEach { append("Da fare: ${it.name}. ") }
                view.spentKcal?.let { append("Calorie spese nella giornata: $it. ") }
                append("Calorie mangiate: ${view.eatenKcal}. ")
                view.eatenMacros?.run { append("Carboidrati ${carbs.roundToInt()}, proteine ${protein.roundToInt()}, grassi ${fat.roundToInt()} grammi. ") }
                view.remainingKcal?.let {
                    append(if (it >= 0) "Ancora da mangiare: $it calorie." else "Mangiate in più: ${-it} calorie.")
                }
            }
        }
    }
}
