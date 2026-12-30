package app.kcalwatch.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import app.kcalwatch.R
import app.kcalwatch.core.Activity
import app.kcalwatch.core.DayView
import app.kcalwatch.core.PlannedWorkout
import app.kcalwatch.core.SeriesKind
import app.kcalwatch.core.sportName
import app.kcalwatch.voice.Report
import app.kcalwatch.voice.VoiceState
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Colors of a digital watch of the nineties: grey-green display, black resin, thin blue and red. */
object Lcd {
    const val CASE = 0xFF1A1C20.toInt()
    const val CASE_EDGE = 0xFF34383F.toInt()
    const val CASE_TEXT = 0xFFF2F4F1.toInt()
    const val GLASS = 0xFFC4CDB4.toInt()
    const val INK = 0xFF12160F.toInt()
    const val INK_SOFT = 0xFF3C4436.toInt()
    const val GHOST = 0x12000000
    const val RULE = 0xFF6F7A64.toInt()
    const val BLUE = 0xFF3F8FE0.toInt()
    const val RED = 0xFFE2453A.toInt()
    const val KEY = 0xFF2A2E35.toInt()
}

/** Everything beside the day itself that the display has to say. */
data class DisplayStatus(
    val configured: Boolean = true,
    val refreshing: Boolean = false,
    val voice: VoiceState = VoiceState.Idle,
)

/**
 * Draws the whole widget as one picture, since a home screen cannot load fonts of its own. The
 * layout is in units of 1/360 of the width; the height of the widget decides how much of it fits.
 */
class LcdRenderer(context: Context) {
    private val digits: Typeface = ResourcesCompat.getFont(context, R.font.dseg7_bold)!!
    private val letters: Typeface = ResourcesCompat.getFont(context, R.font.atkinson_bold)!!

    fun render(view: DayView, status: DisplayStatus, widthPx: Int, heightPx: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val scale = widthPx / WIDTH
        canvas.scale(scale, scale)
        Pass(canvas, heightPx / scale, view, status).draw()
        return bitmap
    }

    private inner class Pass(
        val canvas: Canvas,
        val height: Float,
        val view: DayView,
        val status: DisplayStatus,
    ) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val type = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG)
            .apply { hinting = Paint.HINTING_OFF }

        fun draw() {
            val keysTop = height * (1 - KEYS_SHARE)
            drawCase()
            val glass = RectF(10f, 10f, WIDTH - 10f, keysTop - 2f)
            drawGlass(glass)
            val inner = RectF(glass.left + 12f, glass.top + 9f, glass.right - 12f, glass.bottom - 9f)
            when {
                status.voice != VoiceState.Idle -> drawVoice(inner)
                status.configured -> drawDay(inner)
                else -> drawWelcome(inner)
            }
            drawKeys(keysTop)
        }

        // --- the watch ---

        private fun drawCase() {
            fill.color = Lcd.CASE
            val case = RectF(0f, 0f, WIDTH, height)
            canvas.drawRoundRect(case, 26f, 26f, fill)
            line.color = Lcd.CASE_EDGE
            line.strokeWidth = 1.5f
            case.inset(1f, 1f)
            canvas.drawRoundRect(case, 25f, 25f, line)
        }

        private fun drawGlass(glass: RectF) {
            fill.color = Lcd.GLASS
            canvas.drawRoundRect(glass, 16f, 16f, fill)
            line.color = Lcd.BLUE
            line.strokeWidth = 2f
            canvas.drawRoundRect(glass, 16f, 16f, line)
        }

        private fun drawKeys(top: Float) {
            val bottom = height - 9f
            val keyTop = top + 5f
            val width = WIDTH - 20f
            val talk = RectF(10f, keyTop, 10f + width * TALK_SHARE - 3f, bottom)
            val diary = RectF(talk.right + 6f, keyTop, 10f + width * (TALK_SHARE + SIDE_SHARE) - 3f, bottom)
            val refresh = RectF(diary.right + 6f, keyTop, WIDTH - 10f, bottom)

            val listening = status.voice is VoiceState.Listening
            val thinking = status.voice is VoiceState.Thinking
            // While it listens the key turns inside out: the next tap does something else.
            val ink = if (listening) Lcd.RED else Color.WHITE
            key(talk, if (listening) Color.WHITE else if (thinking) Lcd.KEY else Lcd.RED, ink)
            val label = if (listening) "STOP" else if (thinking) "CALCOLO..." else "DETTA"
            val size = min(23f, talk.height() * 0.48f)
            val textWidth = measure(label, size, letters)
            val iconWidth = if (thinking) 0f else size * 0.9f
            val start = talk.centerX() - (textWidth + iconWidth + 8f) / 2
            if (listening) {
                fill.color = ink
                val half = size * 0.38f
                canvas.drawRect(start, talk.centerY() - half, start + half * 2, talk.centerY() + half, fill)
            } else if (!thinking) {
                microphone(start + iconWidth / 2, talk.centerY(), size * 1.2f, ink)
            }
            text(label, start + iconWidth + 8f, talk.centerY() + size * 0.36f, size, letters, ink)

            for ((box, name) in listOf(diary to "DIARIO", refresh to "AGGIORNA")) {
                key(box, Lcd.KEY, Lcd.CASE_TEXT)
                val fit = fitSize(name, min(13.5f, box.height() * 0.34f), box.width() - 10f)
                text(name, box.centerX(), box.centerY() + fit * 0.36f, fit, letters, Lcd.CASE_TEXT, Paint.Align.CENTER)
            }
        }

        private fun key(box: RectF, color: Int, edge: Int) {
            val radius = min(13f, box.height() / 2)
            fill.color = color
            canvas.drawRoundRect(box, radius, radius, fill)
            line.color = (edge and 0xFFFFFF) or 0x40000000
            line.strokeWidth = 1.2f
            canvas.drawRoundRect(box, radius, radius, line)
        }

        // --- the display ---

        private fun drawWelcome(box: RectF) {
            val middle = box.centerY()
            text("KCAL WATCH", box.centerX(), middle - 22f, 26f, letters, Lcd.INK, Paint.Align.CENTER)
            text("TOCCA QUI PER COLLEGARE", box.centerX(), middle + 12f, 15f, letters, Lcd.INK, Paint.Align.CENTER)
            text("INTERVALS.ICU E STRAVA", box.centerX(), middle + 32f, 15f, letters, Lcd.INK, Paint.Align.CENTER)
        }

        /** What it hears, and then what it made of it. The number that matters stays below. */
        private fun drawVoice(box: RectF) {
            val left = remainingHeight(box.height())
            val area = RectF(box.left, box.top, box.right, box.bottom - left - 6f)
            drawRemaining(RectF(box.left, box.bottom - left, box.right, box.bottom))
            when (val voice = status.voice) {
                is VoiceState.Listening -> {
                    fill.color = Lcd.RED
                    canvas.drawCircle(area.left + 7f, area.top + 10f, 6.5f, fill)
                    voiceHead("TI ASCOLTO", "STOP PER FINIRE", area, 20f)
                    if (voice.text.isBlank()) {
                        val hint = "Parla pure, quanto vuoi: pasti, peso, sonno, RPE, come ti senti."
                        speech(hint, area, Lcd.INK_SOFT)
                    } else {
                        speech(voice.text, area, Lcd.INK)
                    }
                }
                is VoiceState.Thinking -> {
                    voiceHead("CALCOLO E SALVO...", "", area, 0f)
                    speech(voice.text, area, Lcd.INK_SOFT)
                }
                is VoiceState.Done -> drawReport(voice.report, area)
                VoiceState.Idle -> Unit
            }
        }

        private fun voiceHead(left: String, right: String, box: RectF, indent: Float) {
            val width = text(right, box.right, box.top + 15f, 13f, letters, Lcd.INK_SOFT, Paint.Align.RIGHT)
            val size = fitSize(left, 18f, box.width() - indent - width - 10f)
            text(left, box.left + indent, box.top + 16f, size, letters, Lcd.INK)
            rule(box.left, box.right, box.top + 24f)
        }

        /** The latest words count, so a long text loses its beginning. */
        private fun speech(value: String, box: RectF, color: Int) {
            val top = box.top + 32f
            val pitch = 22f
            val room = max(1, ((box.bottom - top) / pitch).toInt())
            val lines = wrap(value, 17f, Int.MAX_VALUE) { box.width() }
            lines.takeLast(room).forEachIndexed { i, part -> text(part, box.left, top + 16f + i * pitch, 17f, letters, color) }
        }

        private fun drawReport(report: Report, box: RectF) {
            voiceHead(report.title, "", box, 0f)
            var y = box.top + 28f
            val macros = report.macros?.let { "CARBO ${grams(it.carbs)} · PROTEINE ${grams(it.protein)} · GRASSI ${grams(it.fat)} G" }
            // Without anything else to show, the note is the message.
            val noteSize = if (report.lines.isEmpty()) 16f else 13f
            val notePitch = noteSize * 1.25f
            val notes = if (report.note.isEmpty()) emptyList() else wrap(report.note, noteSize, if (report.lines.isEmpty()) 6 else 3) { box.width() }
            val below = notes.size * notePitch + if (macros != null) 20f else 0f
            val pitch = 21f
            val room = max(1, ((box.bottom - y - below) / pitch).toInt())
            val shown = if (report.lines.size <= room) report.lines else report.lines.take(max(0, room - 1))
            for ((name, value) in shown) {
                val width = if (value.isEmpty()) 0f else text(value.uppercase(), box.right, y + 15f, 15f, letters, Lcd.INK, Paint.Align.RIGHT) + 10f
                text(ellipsize(name, 15f, box.width() - width), box.left, y + 15f, 15f, letters, Lcd.INK)
                y += pitch
            }
            if (shown.size < report.lines.size) {
                text("+${report.lines.size - shown.size} ALTRE VOCI", box.left, y + 14f, 13f, letters, Lcd.INK_SOFT)
                y += pitch
            }
            if (macros != null) {
                text(macros, box.left, y + 14f, fitSize(macros, 14f, box.width()), letters, Lcd.INK)
                y += 20f
            }
            notes.forEachIndexed { i, part ->
                val base = y + noteSize + i * notePitch
                if (base <= box.bottom) text(part, box.left, base, noteSize, letters, Lcd.INK_SOFT)
            }
        }

        private fun grams(value: Double) = value.roundToInt()

        private fun remainingHeight(room: Float) = if (room >= ROOMY) 62f else if (room < LOW) 44f else 50f

        /**
         * From the top: date, table or diagram, hours and calories, balance, what is left to eat.
         * Only the second part stretches. On a low widget the balance gives up its details first.
         */
        private fun drawDay(box: RectF) {
            val room = box.height()
            val roomy = room >= ROOMY
            val low = room < LOW
            val head = 22f
            val grid = if (roomy) 112f else if (low) 78f else 92f
            val balance = if (roomy) 90f else 42f
            val left = remainingHeight(room)
            val panel = (room - head - grid - balance - left).coerceAtLeast(0f)

            var y = box.top
            drawHead(RectF(box.left, y, box.right, y + head))
            y += head
            drawPanel(RectF(box.left, y + 4f, box.right, y + panel - 4f))
            y += panel
            drawGrid(RectF(box.left, y, box.right, y + grid))
            y += grid
            drawBalance(RectF(box.left, y, box.right, y + balance), roomy)
            y += balance
            drawRemaining(RectF(box.left, y, box.right, box.bottom))
        }

        private fun drawHead(box: RectF) {
            val base = box.top + 14f
            val day = view.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ITALIAN).uppercase()
            var x = box.left
            x += text(day, x, base, 15f, letters, Lcd.INK) + 6f
            x += number("%d".format(view.date.dayOfMonth), x, base + 0.5f, 13f) + 10f

            val state = when {
                status.refreshing -> "AGGIORNO..."
                view.fetchedAt == null -> "DA AGGIORNARE"
                else -> "AGG. " + view.fetchedAt.format(CLOCK)
            }
            val stateWidth = text(state, box.right, base, 13f, letters, Lcd.INK_SOFT, Paint.Align.RIGHT)
            val room = box.right - stateWidth - 10f - x
            // A problem matters more than the name of the training phase.
            val problem = view.warnings.firstOrNull()?.label
            (problem ?: view.phase)?.let {
                text(ellipsize(it.uppercase(), 13f, room), x, base, 13f, letters, if (problem != null) Lcd.INK else Lcd.INK_SOFT)
            }
            rule(box.left, box.right, box.bottom)
        }

        private fun drawPanel(box: RectF) {
            if (box.height() < 24f) return
            when {
                view.showsDiagram -> drawDiagram(box)
                view.planned.isNotEmpty() -> drawTable(box)
                else -> drawRest(box)
            }
        }

        private fun drawTable(box: RectF) {
            val head = if (box.height() >= 20f + ROW_SHORT) 20f else 0f
            if (head > 0f) {
                title("TABELLA DI OGGI", "${view.planned.size - view.pending.size} DI ${view.planned.size} FATTI", box)
            }
            // What is still to do comes first.
            val rows = view.planned.sortedBy { it.done }
            val room = box.height() - head
            val full = (room / ROW_FULL).toInt()
            val withSteps = full >= rows.size
            val pitch = if (withSteps) min(room / rows.size, ROW_FULL + 32f) else ROW_SHORT
            val shown = rows.take(max(1, (room / pitch).toInt()))
            var y = box.top + head
            for ((i, workout) in shown.withIndex()) {
                val more = rows.size - shown.size
                drawWorkout(workout, RectF(box.left, y, box.right, y + pitch), withSteps, if (i == shown.lastIndex) more else 0)
                y += pitch
            }
        }

        private fun drawWorkout(workout: PlannedWorkout, box: RectF, steps: Boolean, more: Int) {
            tick(box.left + 8f, box.top + 11f, workout.done)
            val x = box.left + 24f
            val name = workout.name.uppercase()
            val facts = duration(workout.durationSec) + "  " + workout.kcal + " KCAL"
            if (!steps) {
                // One line each: the name gives way, the figures do not.
                val figures = if (more > 0) "$facts  +$more" else facts
                val width = text(figures, box.right, box.top + 17f, 14f, letters, Lcd.INK, Paint.Align.RIGHT)
                text(ellipsize(name, 15f, box.right - width - 10f - x), x, box.top + 17f, 15f, letters, Lcd.INK)
                return
            }
            text(ellipsize(name, 16f, box.right - x), x, box.top + 17f, 16f, letters, Lcd.INK)
            val width = text(facts, x, box.top + 33f, 13.5f, letters, Lcd.INK) + 10f
            val detail = workout.steps ?: workout.load?.let { "CARICO $it" } ?: return
            val lines = min(4, 1 + ((box.height() - ROW_FULL) / 16f).toInt())
            wrap(detail, 12.5f, lines) { box.right - x - if (it == 0) width else 0f }.forEachIndexed { i, part ->
                text(part, if (i == 0) x + width else x, box.top + 33f + i * 16f, 12.5f, letters, Lcd.INK_SOFT)
            }
        }

        private fun drawRest(box: RectF) {
            val y = box.centerY()
            val headline = if (view.fetchedAt == null) "IN ATTESA DEI DATI" else "OGGI NESSUN ALLENAMENTO"
            text(headline, box.centerX(), y, 18f, letters, Lcd.INK, Paint.Align.CENTER)
            val next = view.next ?: return
            val line = "PROSSIMO: ${shortDate(next.date)} · ${next.name.uppercase()} · ${duration(next.durationSec)}"
            text(ellipsize(line, 13.5f, box.width()), box.centerX(), y + 20f, 13.5f, letters, Lcd.INK_SOFT, Paint.Align.CENTER)
        }

        /** The day's activities one after the other, each as wide as it was long. */
        private fun drawDiagram(box: RectF) {
            val done = view.activities.filter { !it.shell && it.movingSec > 0 }
            if (done.isEmpty()) return drawRest(box)
            val kinds = done.mapNotNull { it.series?.kind }.toSet()
            val name = when {
                kinds == setOf(SeriesKind.WATTS) -> "POTENZA"
                kinds == setOf(SeriesKind.HEART_RATE) -> "CUORE"
                else -> "INTENSITÀ"
            }
            // On a low widget the trace keeps the room, and its words go.
            val words = box.height() >= 64f
            if (words) title("FATTO · $name", averages(done), box)
            val chart = if (words) RectF(box.left, box.top + 24f, box.right, box.bottom - 15f)
            else RectF(box.left, box.top + 2f, box.right, box.bottom - 3f)
            val gap = 5f
            val seconds = done.sumOf { it.movingSec }.toFloat()
            val width = chart.width() - gap * (done.size - 1)
            // Very short activities keep a width that can still be seen.
            val raw = done.map { max(it.movingSec / seconds, 0.04f) }
            val shares = raw.map { it / raw.sum() }
            val peakWatts = done.peak(SeriesKind.WATTS)
            val peakHr = done.peak(SeriesKind.HEART_RATE)
            var x = chart.left
            done.forEachIndexed { i, activity ->
                val part = RectF(x, chart.top, x + width * shares[i], chart.bottom)
                bars(activity, part, peakWatts, peakHr)
                fill.color = Lcd.INK
                canvas.drawRect(part.left, chart.bottom + 1f, part.right, chart.bottom + 2.5f, fill)
                if (words && done.size > 1) {
                    val label = ellipsize(sportName(activity.sport), 11.5f, part.width() + gap - 2f)
                    if (label.length > 2) text(label, part.left, box.bottom, 11.5f, letters, Lcd.INK_SOFT)
                } else if (words) {
                    hours(part, activity.movingSec, box.bottom)
                }
                x = part.right + gap
            }
        }

        private fun List<Activity>.peak(kind: SeriesKind): Int =
            filter { it.series?.kind == kind }.flatMap { it.series!!.blocks }.maxOrNull() ?: 0

        private fun bars(activity: Activity, box: RectF, peakWatts: Int, peakHr: Int) {
            val series = activity.series
            val count = max(2, (box.width() / BAR_PITCH).roundToInt())
            val pitch = box.width() / count
            val cell = 5f
            val levels = max(3, (box.height() / cell).toInt())
            val step = box.height() / levels
            for (i in 0 until count) {
                val share = when (series?.kind) {
                    SeriesKind.WATTS -> sample(series.blocks, i, count) / max(1, peakWatts).toFloat()
                    // Below 60 beats nothing happens, so the scale starts there.
                    SeriesKind.HEART_RATE -> (sample(series.blocks, i, count) - 60f) / max(1, peakHr - 60)
                    null -> 0.35f
                }
                val lit = (share.coerceIn(0f, 1f) * levels).roundToInt().coerceAtLeast(1)
                val x = box.left + i * pitch
                for (level in 0 until levels) {
                    // With no trace only the outline of a middling effort shows.
                    val on = if (series == null) level < lit && (i + level) % 2 == 0 else level < lit
                    fill.color = if (on) Lcd.INK else Lcd.GHOST
                    val bottom = box.bottom - level * step
                    canvas.drawRect(x + 0.5f, bottom - step + 1f, x + pitch - 1f, bottom, fill)
                }
            }
        }

        private fun sample(blocks: List<Int>, i: Int, count: Int): Float {
            if (blocks.isEmpty()) return 0f
            val from = i * blocks.size / count
            val to = max(from + 1, (i + 1) * blocks.size / count).coerceAtMost(blocks.size)
            return blocks.subList(min(from, blocks.size - 1), to).average().toFloat()
        }

        private fun hours(box: RectF, seconds: Int, base: Float) {
            val unit = HOUR_STEPS.firstOrNull { box.width() * it / seconds >= 52f } ?: return
            var at = 0
            while (at <= seconds) {
                val x = box.left + box.width() * at / seconds
                val label = if (at == 0) "0" else duration(at)
                val align = if (at == 0) Paint.Align.LEFT else Paint.Align.CENTER
                if (at == 0 || x + 18f < box.right) text(label, x, base, 11.5f, letters, Lcd.INK_SOFT, align)
                at += unit
            }
        }

        private fun averages(done: List<Activity>): String {
            if (done.size > 1) return "${done.size} ATTIVITÀ"
            val only = done.single()
            return listOfNotNull(
                sportName(only.sport),
                only.avgWatts?.let { "$it W" },
                only.avgHr?.let { "$it BPM" },
            ).joinToString(" · ")
        }

        private fun drawGrid(box: RectF) {
            rule(box.left, box.right, box.top)
            val label = 96f
            val column = (box.width() - label) / 2
            val head = 20f
            val doneRight = box.left + label + column - 8f
            val plannedRight = box.right
            text("ALLENAMENTO", box.left, box.top + 15f, 12.5f, letters, Lcd.INK_SOFT)
            text("FATTO", doneRight, box.top + 15f, 13.5f, letters, Lcd.INK, Paint.Align.RIGHT)
            text("PREVISTO", plannedRight, box.top + 15f, 13.5f, letters, Lcd.INK, Paint.Align.RIGHT)

            val row = (box.height() - head) / 2
            val big = min(30f, row * 0.68f)
            var base = box.top + head + row * 0.78f
            text("ORE", box.left, base, 17f, letters, Lcd.INK)
            time(view.doneSec, doneRight, base, big)
            time(view.plannedSec, plannedRight, base, big * 0.8f)
            base += row
            text("KCAL", box.left, base, 17f, letters, Lcd.INK)
            val width = numberRight(view.doneKcal, 4, doneRight, base, big)
            if (view.doneKcalEstimated) {
                text("STIMA", doneRight - width - 6f, base, 10.5f, letters, Lcd.INK_SOFT, Paint.Align.RIGHT)
            }
            numberRight(view.plannedKcal, 4, plannedRight, base, big * 0.8f)
        }

        private fun drawBalance(box: RectF, roomy: Boolean) {
            rule(box.left, box.right, box.top)
            val middle = box.centerX()
            val base = box.top + if (roomy) 27f else 22f
            val size = if (roomy) 20f else 17f
            text("SPESE", box.left, base, 14f, letters, Lcd.INK)
            view.spentKcal?.let { numberRight(it, 4, middle - 10f, base, if (it > 9999) 17f else size) }
                ?: text("----", middle - 10f, base, 16f, letters, Lcd.INK, Paint.Align.RIGHT)
            text("MANGIATE", middle + 4f, base, 14f, letters, Lcd.INK)
            numberRight(view.eatenKcal, 4, box.right, base, if (view.eatenKcal > 9999) 15.5f else size)

            if (roomy) {
                val small = base + 17f
                val training = view.doneKcal + view.pendingKcal
                val base1 = view.baseKcal?.let { "BASE $it + ALLEN. $training" } ?: "ALLENAMENTO $training"
                text(ellipsize(base1, 11.5f, middle - box.left - 8f), box.left, small, 11.5f, letters, Lcd.INK_SOFT)
                val eaten = "IN ATTIVITÀ ${view.eatenActivityKcal} · GIORNO ${view.eatenDayKcal}"
                text(eaten, middle + 4f, small, fitSize(eaten, 11.5f, box.right - middle - 4f), letters, Lcd.INK_SOFT)
                val macros = view.eatenMacros?.run {
                    "CARBO ${grams(carbs)} · PROTEINE ${grams(protein)} · GRASSI ${grams(fat)} G" + if (view.macrosPartial) " (PARZ.)" else ""
                } ?: "MACRO SCONOSCIUTI"
                text(macros, box.left, small + 16f, fitSize(macros, 13f, box.width()), letters, Lcd.INK)
            }
            val barTop = box.bottom - if (roomy) 15f else 13f
            gauge(RectF(box.left, barTop, box.right, barTop + if (roomy) 9f else 7f))
        }

        /** How much of the day's energy has been eaten, in the segments of a battery gauge. */
        private fun gauge(box: RectF) {
            val count = 40
            val pitch = box.width() / count
            val spent = view.spentKcal ?: 0
            val lit = if (spent <= 0) 0 else (view.eatenKcal.toFloat() / spent * count).roundToInt().coerceIn(0, count)
            for (i in 0 until count) {
                fill.color = if (i < lit) Lcd.INK else 0x24000000
                val x = box.left + i * pitch
                canvas.drawRect(x, box.top, x + pitch - 1.6f, box.bottom, fill)
            }
        }

        private fun drawRemaining(box: RectF) {
            // Dark on light turns around here: this is the number that the widget is for.
            fill.color = Lcd.INK
            canvas.drawRoundRect(box, 9f, 9f, fill)
            val remaining = view.remainingKcal
            val over = remaining != null && remaining < 0
            val size = min(34f, box.height() * 0.6f)
            val base = box.centerY() + size / 2
            val x = box.left + 12f
            if (remaining == null) {
                text("COMPLETA IL PROFILO", box.centerX(), box.centerY() - 2f, 16f, letters, Lcd.GLASS, Paint.Align.CENTER)
                text("PER SAPERE QUANTO MANGIARE", box.centerX(), box.centerY() + 15f, 12f, letters, Lcd.GLASS, Paint.Align.CENTER)
                return
            }
            text(if (over) "MANGIATE" else "ANCORA DA", x, box.centerY() - 3f, 15f, letters, Lcd.GLASS)
            text(if (over) "IN PIÙ" else "MANGIARE", x, box.centerY() + 14f, 15f, letters, Lcd.GLASS)
            val unit = text("KCAL", box.right - 12f, base, 14f, letters, Lcd.GLASS, Paint.Align.RIGHT)
            numberRight(abs(remaining), 4, box.right - 12f - unit - 7f, base, size, Lcd.GLASS, 0x1CFFFFFF)
        }

        // --- pieces ---

        private fun title(left: String, right: String, box: RectF) {
            val width = text(right, box.right, box.top + 12f, 13f, letters, Lcd.INK_SOFT, Paint.Align.RIGHT)
            text(ellipsize(left, 13f, box.width() - width - 10f), box.left, box.top + 12f, 13f, letters, Lcd.INK)
        }

        private fun rule(from: Float, to: Float, y: Float) {
            fill.color = Lcd.RULE
            canvas.drawRect(from, y - 0.6f, to, y + 0.6f, fill)
        }

        private fun tick(x: Float, y: Float, done: Boolean) {
            val box = RectF(x - 7f, y - 7f, x + 7f, y + 7f)
            line.color = Lcd.INK
            line.strokeWidth = 2f
            canvas.drawRoundRect(box, 3f, 3f, line)
            if (!done) return
            line.strokeWidth = 2.6f
            val check = Path().apply { moveTo(x - 4f, y); lineTo(x - 1f, y + 3.5f); lineTo(x + 4.5f, y - 3.5f) }
            canvas.drawPath(check, line)
        }

        private fun microphone(x: Float, y: Float, size: Float, color: Int) {
            val w = size * 0.18f
            fill.color = color
            canvas.drawRoundRect(RectF(x - w, y - size / 2, x + w, y + size * 0.12f), w, w, fill)
            line.color = color
            line.strokeWidth = size * 0.09f
            canvas.drawArc(RectF(x - w * 1.9f, y - size * 0.28f, x + w * 1.9f, y + size * 0.28f), 0f, 180f, false, line)
            canvas.drawLine(x, y + size * 0.28f, x, y + size * 0.46f, line)
            canvas.drawLine(x - w * 1.2f, y + size * 0.46f, x + w * 1.2f, y + size * 0.46f, line)
        }

        /** Hours and minutes with their letters, so that a duration never reads as a time of day. */
        private fun time(seconds: Int, right: Float, base: Float, size: Float) {
            val minutes = (seconds / 60.0).roundToInt()
            val unit = size * 0.5f
            var x = right
            x -= text("M", x, base, unit, letters, Lcd.INK, Paint.Align.RIGHT) + 2f
            x -= number("%02d".format(minutes % 60), x, base, size, align = Paint.Align.RIGHT) + 4f
            x -= text("H", x, base, unit, letters, Lcd.INK, Paint.Align.RIGHT) + 2f
            number("${minutes / 60}", x, base, size, align = Paint.Align.RIGHT)
        }

        /** A number at the right of its field, over the faint segments that are switched off. */
        private fun numberRight(
            value: Int,
            places: Int,
            right: Float,
            base: Float,
            size: Float,
            color: Int = Lcd.INK,
            ghost: Int = Lcd.GHOST,
        ): Float {
            val shown = value.toString()
            number("8".repeat(max(places, shown.length)), right, base, size, ghost, Paint.Align.RIGHT)
            return number(shown, right, base, size, color, Paint.Align.RIGHT)
        }

        private fun number(
            value: String,
            x: Float,
            base: Float,
            size: Float,
            color: Int = Lcd.INK,
            align: Paint.Align = Paint.Align.LEFT,
        ) = text(value, x, base, size, digits, color, align)

        private fun text(
            value: String,
            x: Float,
            base: Float,
            size: Float,
            face: Typeface,
            color: Int,
            align: Paint.Align = Paint.Align.LEFT,
        ): Float {
            type.typeface = face
            type.textSize = size
            type.color = color
            type.textAlign = align
            canvas.drawText(value, x, base, type)
            return type.measureText(value)
        }

        private fun measure(value: String, size: Float, face: Typeface): Float {
            type.typeface = face
            type.textSize = size
            return type.measureText(value)
        }

        private fun fitSize(value: String, size: Float, room: Float): Float {
            val width = measure(value, size, letters)
            return if (width <= room) size else size * room / width
        }

        private fun ellipsize(value: String, size: Float, room: Float): String {
            if (measure(value, size, letters) <= room) return value
            val kept = type.breakText(value, true, max(0f, room - type.measureText("…")), null)
            return if (kept <= 0) "" else value.take(kept).trimEnd(' ', '·', '-') + "…"
        }

        private fun wrap(value: String, size: Float, lines: Int, roomOf: (Int) -> Float): List<String> {
            if (lines <= 0) return emptyList()
            measure(value, size, letters)
            val out = mutableListOf<String>()
            var rest = value.trim()
            while (rest.isNotEmpty() && out.size < lines) {
                val room = roomOf(out.size)
                if (out.size == lines - 1) {
                    out += ellipsize(rest, size, room)
                    break
                }
                val fits = type.breakText(rest, true, room, null)
                val cut = if (fits >= rest.length) fits else rest.lastIndexOf(' ', fits).takeIf { it > 0 } ?: fits
                out += rest.take(cut).trimEnd()
                rest = rest.drop(cut).trimStart(' ', '·')
            }
            return out
        }
    }

    companion object {
        private const val WIDTH = 360f

        /** Share of the height that belongs to the keys. res/layout/widget.xml has the same. */
        const val KEYS_SHARE = 0.14f
        const val TALK_SHARE = 0.5f
        const val SIDE_SHARE = 0.25f

        /** Heights of the display from which it shows all, and below which it shows the least. */
        private const val ROOMY = 370f
        private const val LOW = 270f

        private const val ROW_FULL = 37f
        private const val ROW_SHORT = 24f
        private const val BAR_PITCH = 5.6f
        private val HOUR_STEPS = listOf(300, 600, 900, 1800, 3600, 7200, 10800, 21600)
        private val CLOCK = DateTimeFormatter.ofPattern("HH:mm")

        fun duration(seconds: Int): String {
            val minutes = (seconds / 60.0).roundToInt()
            return if (minutes < 60) "${minutes}M" else "%dH%02d".format(minutes / 60, minutes % 60)
        }

        internal fun shortDate(date: LocalDate): String =
            date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ITALIAN).uppercase() + " " + date.dayOfMonth
    }
}
