package app.kcalwatch.core

import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.roundToInt

/** Choices of the person that change the numbers. */
data class EnergyRules(
    val body: Body,
    /** Daily life without training, as a multiple of the resting energy. */
    val lifestyle: Double = 1.2,
    /** kcal a day on top (gain) or below (loss). */
    val goal: Int = 0,
)

/** Everything that the widget and the app show, worked out. */
data class DayView(
    val date: LocalDate,
    val fetchedAt: LocalDateTime?,
    val phase: String?,
    val planned: List<PlannedWorkout>,
    val activities: List<Activity>,
    val next: NextWorkout?,
    val doneSec: Int,
    val plannedSec: Int,
    val doneKcal: Int,
    val doneKcalEstimated: Boolean,
    val plannedKcal: Int,
    /** Planned calories of the workouts still to do: they count as spent from the morning on. */
    val pendingKcal: Int,
    /** Resting energy and daily life, with the goal. Null while the profile lacks a value. */
    val baseKcal: Int?,
    val eatenActivityKcal: Int,
    val eatenDayKcal: Int,
    /** Null if nothing eaten so far came with its nutrients. */
    val eatenMacros: Macros?,
    /** Something was typed in with its calories alone, so the nutrients are not all there. */
    val macrosPartial: Boolean,
    val warnings: List<Warning>,
    /** Activities known only by their start, since Strava has not filled them in. */
    val withoutData: Int,
) {
    val pending get() = planned.filter { !it.done }
    val eatenKcal get() = eatenActivityKcal + eatenDayKcal
    val spentKcal get() = baseKcal?.let { it + doneKcal + pendingKcal }
    val remainingKcal get() = spentKcal?.let { it - eatenKcal }

    /** The table gives way to the diagram once all of it is done, or on a day with none. */
    val showsDiagram get() = pending.isEmpty() && activities.any { !it.shell }

    companion object {
        fun of(
            today: LocalDate,
            snapshot: DaySnapshot?,
            food: List<FoodEntry>,
            rules: EnergyRules,
        ): DayView {
            // Yesterday's data must never pass for today's.
            val fresh = snapshot?.takeIf { it.date == today }
            val activities = fresh?.activities.orEmpty()
            val planned = fresh?.planned.orEmpty()
            val resting = Calories.resting(rules.body, today)
            fun eaten(moment: Moment) = food.filter { it.moment == moment }.sumOf { it.kcal }
            return DayView(
                date = today,
                fetchedAt = fresh?.fetchedAt,
                phase = fresh?.phase,
                planned = planned,
                activities = activities,
                next = fresh?.next,
                doneSec = activities.sumOf { it.movingSec },
                plannedSec = planned.sumOf { it.durationSec },
                doneKcal = activities.sumOf { it.kcal ?: 0 },
                doneKcalEstimated = activities.any { it.kcalEstimated },
                plannedKcal = planned.sumOf { it.kcal },
                pendingKcal = planned.filter { !it.done }.sumOf { it.kcal },
                baseKcal = resting?.let { (it * rules.lifestyle).roundToInt() + rules.goal },
                eatenActivityKcal = eaten(Moment.ACTIVITY),
                eatenDayKcal = eaten(Moment.DAY),
                eatenMacros = if (food.isEmpty()) Macros(0.0, 0.0, 0.0) else food.mapNotNull { it.macros }.reduceOrNull(Macros::plus),
                macrosPartial = food.any { it.macros == null && it.kcal > 0 },
                warnings = fresh?.warnings.orEmpty(),
                withoutData = activities.count { it.shell },
            )
        }
    }
}

/** Averages a trace down to at most [count] blocks of equal length. */
fun toBlocks(values: List<Double?>, count: Int): List<Int> {
    if (values.isEmpty() || count <= 0) return emptyList()
    val blocks = minOf(count, values.size)
    return List(blocks) { i ->
        val from = (i.toLong() * values.size / blocks).toInt()
        val to = ((i + 1L) * values.size / blocks).toInt()
        val part = values.subList(from, to).filterNotNull()
        if (part.isEmpty()) 0 else part.average().roundToInt()
    }
}
