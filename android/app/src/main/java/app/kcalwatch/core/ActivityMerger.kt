package app.kcalwatch.core

import java.time.Duration
import java.time.LocalDateTime
import kotlin.math.abs

/**
 * Joins the day's activities of Intervals.icu and Strava. One that is on both counts once, one that
 * is on a single site still counts. Two activities of the same site are never joined.
 */
object ActivityMerger {
    private const val START_TOLERANCE_SEC = 5 * 60L

    /** Share of the shorter recording that must overlap when the starts differ (two devices). */
    private const val MIN_OVERLAP = 0.7

    fun merge(intervals: List<Activity>, strava: List<Activity>): List<Activity> {
        val left = strava.toMutableList()
        fun take(match: Activity?): Activity? = match?.also { left.remove(it) }

        // Sure matches first, so that a guess by time cannot use up the partner of a sure one.
        val byId = intervals.associateWith { mine ->
            take(left.firstOrNull { it.stravaId == mine.stravaId && mine.stravaId != null })
        }
        val merged = byId.map { (mine, sure) ->
            val other = sure ?: take(
                left.filter { sameByTime(mine, it) }.minByOrNull { startGap(mine, it) },
            )
            if (other == null) mine else join(mine, other)
        }
        return (merged + left).sortedBy { it.start }
    }

    /**
     * Adds to a fresh list what an earlier refresh knew from the sites that are [silent] now. An
     * activity that is gone from every site that still answers has been deleted, and stays gone.
     */
    fun keepKnown(fresh: List<Activity>, known: List<Activity>, silent: Set<Source>): List<Activity> {
        if (silent.isEmpty()) return fresh
        val left = known.filter { old -> old.sources.any { it in silent } }.toMutableList()
        val kept = fresh.map { now ->
            val old = left.firstOrNull { it.id == now.id || (it.stravaId != null && it.stravaId == now.stravaId) }
                ?: return@map now
            left.remove(old)
            when {
                now.shell || Source.INTERVALS !in now.sources -> old
                // An estimate is made anew: joined in here it would pass for a measured value.
                else -> join(now, if (old.kcalEstimated) old.copy(kcal = null) else old)
            }
        }
        return (kept + left).sortedBy { it.start }
    }

    private fun startGap(a: Activity, b: Activity) = abs(Duration.between(a.start, b.start).seconds)

    private fun sameByTime(a: Activity, b: Activity): Boolean {
        if (a.shell || b.shell) return startGap(a, b) <= 60
        val shorter = minOf(a.elapsedSec, b.elapsedSec)
        val longer = maxOf(a.elapsedSec, b.elapsedSec)
        if (shorter <= 0) return startGap(a, b) <= 60
        if (startGap(a, b) <= START_TOLERANCE_SEC && shorter >= longer * 0.5) return true
        return overlapSec(a, b) >= shorter * MIN_OVERLAP && shorter >= longer * 0.5
    }

    private fun overlapSec(a: Activity, b: Activity): Long {
        fun end(x: Activity): LocalDateTime = x.start.plusSeconds(x.elapsedSec.toLong())
        val from = maxOf(a.start, b.start)
        val to = minOf(end(a), end(b))
        return Duration.between(from, to).seconds.coerceAtLeast(0)
    }

    /** Intervals.icu leads, Strava fills the gaps. */
    private fun join(intervals: Activity, strava: Activity): Activity {
        val sources = intervals.sources + strava.sources
        if (intervals.shell) {
            return strava.copy(
                id = intervals.id,
                sources = sources,
                pairedEventId = intervals.pairedEventId,
            )
        }
        return intervals.copy(
            sources = sources,
            stravaId = intervals.stravaId ?: strava.stravaId,
            kcal = intervals.kcal ?: strava.kcal,
            avgWatts = intervals.avgWatts ?: strava.avgWatts,
            avgHr = intervals.avgHr ?: strava.avgHr,
        )
    }
}

/** Decides which planned workouts have been done. */
object PlanMatcher {
    fun match(planned: List<PlannedWorkout>, activities: List<Activity>): List<PlannedWorkout> {
        val free = activities.toMutableList()
        fun claim(activity: Activity?): Boolean = activity != null && free.remove(activity)

        // First the pairs that Intervals.icu has made, then one free activity of the same sport each.
        val paired = planned.associateWith { workout ->
            claim(free.firstOrNull { it.pairedEventId == workout.id })
        }
        return paired.map { (workout, isPaired) ->
            val done = isPaired || claim(
                free.filter { family(it.sport) == family(workout.sport) }
                    .maxByOrNull { it.movingSec },
            )
            workout.copy(done = done)
        }
    }

    internal fun family(sport: String): String = when {
        Calories.isRide(sport) -> "Ride"
        sport.endsWith("Run") -> "Run"
        sport.endsWith("Swim") -> "Swim"
        sport == "WeightTraining" || sport == "Workout" || sport == "Crossfit" -> "Gym"
        else -> sport
    }
}
