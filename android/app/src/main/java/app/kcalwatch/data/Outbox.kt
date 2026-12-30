package app.kcalwatch.data

import app.kcalwatch.core.Activity
import app.kcalwatch.core.Effort
import app.kcalwatch.core.LocalDateSerializer
import app.kcalwatch.core.Measure
import java.io.IOException
import java.time.LocalDate
import kotlin.math.roundToLong
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** One change for Intervals.icu. It holds either values, or a note, or an effort. */
@Serializable
data class Outgoing(
    @Serializable(with = LocalDateSerializer::class) val day: LocalDate,
    val values: Map<Measure, Double> = emptyMap(),
    val note: String = "",
    val effort: Effort? = null,
)

/**
 * Sends dictated values to Intervals.icu. What cannot go now stays in the store and goes with a
 * later refresh, so nothing that was said is lost for want of a network.
 */
class Outbox(
    private val store: Store,
    private val today: LocalDate = LocalDate.now(),
    private val api: (String) -> IntervalsApi = { IntervalsApi(Http(), it) },
) {
    fun add(items: List<Outgoing>) {
        if (items.isNotEmpty()) synchronized(lock) { store.outbox += items }
    }

    /** Returns true if nothing is left to send. */
    suspend fun send(activities: List<Activity>): Boolean = sending.withLock {
        val icu = store.intervalsKey?.let(api) ?: return store.outbox.isEmpty()
        for (item in store.outbox) {
            val done = try {
                deliver(item, activities, icu)
            } catch (e: HttpException) {
                // The site will not take this one, however often it is sent. Anything else may pass.
                e.status in setOf(400, 404, 405, 422)
            } catch (_: IOException) {
                break
            }
            if (done) synchronized(lock) { store.outbox -= item }
        }
        store.outbox.isEmpty()
    }

    private suspend fun deliver(item: Outgoing, activities: List<Activity>, icu: IntervalsApi): Boolean {
        val effort = item.effort
        when {
            effort != null -> return deliver(item.day, effort, activities, icu)
            item.note.isNotEmpty() -> addNote(item.day, item.note, icu)
            else -> icu.putWellness(item.day, fields(item.values))
        }
        return true
    }

    private suspend fun deliver(day: LocalDate, effort: Effort, activities: List<Activity>, icu: IntervalsApi): Boolean {
        val activity = activities.filter { it.start.toLocalDate() == day && effort.matches(it.sport) }.maxByOrNull { it.start }
        if (activity == null && day >= today) {
            // It was dictated before the activity has arrived.
            return false
        }
        if (activity != null && activity.id.startsWith("i")) {
            try {
                icu.putActivity(activity.id, buildJsonObject {
                    effort.rpe?.let { put("icu_rpe", it) }
                    effort.feel?.let { put("feel", it) }
                })
                return true
            } catch (e: HttpException) {
                if (e.status !in setOf(400, 403, 404, 405, 422)) throw e
            }
        }
        // Activities from Strava cannot be changed there, so the day's note keeps the effort.
        addNote(day, listOfNotNull(effort.show(), activity?.name.takeIf { activity?.sport?.isNotEmpty() == true }).joinToString(" · "), icu)
        return true
    }

    /** The day's note is the person's own: what is there stays. */
    private suspend fun addNote(day: LocalDate, note: String, icu: IntervalsApi) {
        val old = icu.comments(day).trim()
        if (note in old.lines()) return
        val next = if (old.isEmpty()) note else "$old\n$note"
        icu.putWellness(day, buildJsonObject { put("comments", next) })
    }

    companion object {
        private val lock = Any()
        private val sending = Mutex()

        internal fun fields(values: Map<Measure, Double>): JsonObject = buildJsonObject {
            for ((measure, value) in values) {
                val field = measure.field ?: continue
                when {
                    measure == Measure.SLEEP -> put(field, (value * 3600).roundToLong())
                    measure.whole -> put(field, value.roundToLong())
                    else -> put(field, value)
                }
            }
        }
    }
}
