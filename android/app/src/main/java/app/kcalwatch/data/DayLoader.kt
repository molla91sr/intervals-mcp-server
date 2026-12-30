package app.kcalwatch.data

import app.kcalwatch.core.Activity
import app.kcalwatch.core.ActivityMerger
import app.kcalwatch.core.Calories
import app.kcalwatch.core.DaySnapshot
import app.kcalwatch.core.NextWorkout
import app.kcalwatch.core.PlanMatcher
import app.kcalwatch.core.PlannedWorkout
import app.kcalwatch.core.Source
import app.kcalwatch.core.Warning
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.roundToInt
import okhttp3.HttpUrl.Companion.toHttpUrl

/** Fetches a day from both sites and puts it together. A site that fails costs only its own part. */
class DayLoader(
    private val store: Store,
    private val http: Http = Http(),
    private val intervals: (String) -> IntervalsApi = { IntervalsApi(http, it) },
    private val strava: (String) -> StravaApi = { StravaApi(http, it, baseOf(store)) },
    private val stravaAuth: StravaAuth = StravaAuth(http),
) {
    suspend fun load(day: LocalDate, zone: ZoneId = ZoneId.systemDefault()): DaySnapshot {
        val previous = store.snapshot?.takeIf { it.date == day }
        val warnings = mutableListOf<Warning>()
        val weight = store.body.weightKg ?: DEFAULT_WEIGHT

        val icu = store.intervalsKey?.let(intervals)
        var fromIntervals = emptyList<Activity>()
        var planned = previous?.planned.orEmpty()
        var next = previous?.next
        var phase = previous?.phase
        var intervalsWorks = false
        if (icu == null) {
            warnings += Warning.INTERVALS_KEY
        } else {
            try {
                fromIntervals = icu.activities(day)
                val events = icu.events(day, day.plusDays(LOOK_AHEAD_DAYS))
                planned = events.filter { it.isTraining && it.startDate == day }
                    .map { it.toPlanned(weight) }
                next = events.filter { it.isTraining && it.startDate > day }
                    .minByOrNull { it.startDate }
                    ?.let { NextWorkout(it.startDate, it.name ?: it.type.orEmpty(), it.seconds) }
                phase = events.filter { it.category in PHASES && it.covers(day) }
                    .maxByOrNull { it.startDate }?.name
                intervalsWorks = true
            } catch (e: HttpException) {
                warnings += if (e.status == 401 || e.status == 403) Warning.INTERVALS_KEY
                else Warning.INTERVALS_DOWN
            } catch (_: IOException) {
                warnings += Warning.INTERVALS_DOWN
            }
        }

        var api: StravaApi? = null
        var fromStrava = emptyList<Activity>()
        var stravaWorks = false
        try {
            api = stravaAccess()?.let(strava)
            if (api == null) {
                warnings += Warning.STRAVA_MISSING
            } else {
                fromStrava = api.activities(day, zone)
                stravaWorks = true
            }
        } catch (e: HttpException) {
            // Strava answers 400 to a refresh token that has been revoked.
            warnings += if (e.status == 400 || e.status == 401 || e.status == 403) Warning.STRAVA_AUTH
            else Warning.STRAVA_DOWN
        } catch (_: IOException) {
            warnings += Warning.STRAVA_DOWN
        }

        // A site that fails now does not wipe out what it said earlier today.
        val known = previous?.activities.orEmpty()
        val silent = setOfNotNull(
            Source.INTERVALS.takeUnless { intervalsWorks },
            Source.STRAVA.takeUnless { stravaWorks },
        )
        val merged = ActivityMerger.keepKnown(ActivityMerger.merge(fromIntervals, fromStrava), known, silent)

        val complete = merged.map { complete(it, known, icu, api, weight) }
        return DaySnapshot(
            date = day,
            fetchedAt = if (intervalsWorks || stravaWorks || previous == null) LocalDateTime.now(zone)
            else previous.fetchedAt,
            activities = complete,
            planned = PlanMatcher.match(planned, complete),
            next = next,
            phase = phase,
            warnings = warnings,
        )
    }

    /** Adds what takes a request of its own: the trace, and Strava's calories where none are known. */
    private suspend fun complete(
        activity: Activity,
        known: List<Activity>,
        icu: IntervalsApi?,
        api: StravaApi?,
        weight: Double,
    ): Activity {
        if (activity.shell) return activity
        val old = known.firstOrNull { it.id == activity.id && it.movingSec == activity.movingSec }
        val stravaId = activity.stravaId
        val onIntervals = activity.id.startsWith("i")

        val series = activity.series ?: old?.series ?: when {
            onIntervals && icu != null -> quietly { icu.series(activity.id, BLOCKS) }
            stravaId != null && api != null -> quietly { api.series(stravaId, BLOCKS) }
            else -> null
        }
        val measured = activity.kcal?.takeIf { !activity.kcalEstimated }
            ?: old?.kcal?.takeIf { !old.kcalEstimated }
            ?: if (stravaId != null && api != null) quietly { api.calories(stravaId) } else null
        return activity.copy(
            series = series,
            kcal = measured
                ?: Calories.fromMet(activity.sport, activity.movingSec, weight, store.gymMet),
            kcalEstimated = measured == null,
        )
    }

    /** These details are welcome but not needed: without them the day still adds up. */
    private suspend fun <T> quietly(block: suspend () -> T?): T? = try {
        block()
    } catch (_: IOException) {
        null
    }

    private suspend fun stravaAccess(): String? {
        val app = store.stravaApp ?: return null
        val tokens = store.stravaTokens ?: return null
        if (tokens.expiresAt > Instant.now().epochSecond + 120) return tokens.access
        val fresh = stravaAuth.refresh(app, tokens.refresh)
        store.stravaTokens = fresh
        return fresh.access
    }

    private val IntervalsEventDto.seconds get() = movingTime?.roundToInt() ?: 0

    private fun IntervalsEventDto.covers(day: LocalDate) =
        startDate <= day && (endDate?.let { day < it } ?: (startDate == day))

    private fun IntervalsEventDto.toPlanned(weight: Double) = PlannedWorkout(
        id = id,
        name = name ?: type ?: "Allenamento",
        sport = type.orEmpty(),
        durationSec = seconds,
        kcal = Calories.planned(
            sport = type.orEmpty(),
            seconds = seconds,
            joules = joules,
            load = load?.roundToInt(),
            ftp = ftp?.roundToInt(),
            weightKg = weight,
            gymMet = store.gymMet,
        ),
        load = load?.roundToInt()?.takeIf { it > 0 },
        steps = summarizeSteps(description),
    )

    companion object {
        const val BLOCKS = 60
        private const val LOOK_AHEAD_DAYS = 7L
        private const val DEFAULT_WEIGHT = 70.0
        private val PHASES = setOf("NOTE", "PLAN")

        private fun baseOf(store: Store) = store.stravaBase.toHttpUrl()

        /** The steps of a workout ("- 10m 60%", "3x") on one line, or its first words. */
        internal fun summarizeSteps(description: String?): String? {
            val lines = description.orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) return null
            val steps = lines.filter { it.startsWith("-") || REPEAT.matches(it) }
            if (steps.isEmpty()) return lines.first()
            return buildString {
                steps.forEach { line ->
                    val repeat = REPEAT.find(line)
                    if (isNotEmpty() && !endsWith("× ")) append(" · ")
                    if (repeat != null && !line.startsWith("-")) append(repeat.groupValues[1]).append("× ")
                    else append(line.removePrefix("-").trim())
                }
            }.trim()
        }

        private val REPEAT = Regex("""^(?:.*\s)?(\d+)x$""", RegexOption.IGNORE_CASE)
    }
}
