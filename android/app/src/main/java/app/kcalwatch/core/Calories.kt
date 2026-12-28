package app.kcalwatch.core

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt
import kotlin.math.sqrt

object Calories {
    const val DEFAULT_GYM_MET = 5.0

    /** Energy cost by kind of sport, for what neither site has a calorie figure for. */
    fun met(sport: String, gymMet: Double = DEFAULT_GYM_MET): Double = when (sport) {
        "WeightTraining", "Workout", "Crossfit" -> gymMet
        "Ride", "VirtualRide", "GravelRide", "MountainBikeRide" -> 8.0
        "EBikeRide", "EMountainBikeRide" -> 5.0
        "Run", "VirtualRun", "TrailRun" -> 9.8
        "Swim", "OpenWaterSwim" -> 7.0
        "Walk" -> 3.5
        "Hike", "Snowshoe" -> 6.0
        "NordicSki", "BackcountrySki", "RollerSki" -> 9.0
        "AlpineSki", "Snowboard" -> 5.0
        "Rowing", "VirtualRow" -> 7.0
        "Yoga", "Pilates" -> 2.8
        else -> 5.0
    }

    fun fromMet(sport: String, seconds: Int, weightKg: Double, gymMet: Double = DEFAULT_GYM_MET): Int =
        (met(sport, gymMet) * weightKg * seconds / 3600.0).roundToInt()

    /**
     * Calories of a workout that has not been ridden yet. Work in kJ is worth about as many kcal,
     * since the body turns roughly a quarter of what it burns into work. That is also how Zwift and
     * Strava count. With no planned work, it follows from the load and FTP; else from the sport.
     */
    fun planned(
        sport: String,
        seconds: Int,
        joules: Double?,
        load: Int?,
        ftp: Int?,
        weightKg: Double,
        gymMet: Double = DEFAULT_GYM_MET,
    ): Int {
        if (seconds <= 0) return 0
        val hours = seconds / 3600.0
        fun plausible(kcal: Double) = kcal / hours in 80.0..1600.0
        val work = joules?.div(1000.0)
        if (work != null && plausible(work)) return work.roundToInt()
        if (isRide(sport) && load != null && load > 0 && ftp != null && ftp > 0) {
            val intensity = sqrt(load / (100.0 * hours))
            val fromLoad = ftp * intensity * hours * 3.6
            if (plausible(fromLoad)) return fromLoad.roundToInt()
        }
        return fromMet(sport, seconds, weightKg, gymMet)
    }

    fun isRide(sport: String) = sport.endsWith("Ride")

    /** Resting energy of a whole day (Mifflin-St Jeor), or null while a value is missing. */
    fun resting(body: Body, today: LocalDate): Int? {
        val weight = body.weightKg ?: return null
        val height = body.heightCm ?: return null
        val birth = body.birthDate ?: return null
        val sex = body.sex ?: return null
        val age = ChronoUnit.YEARS.between(birth, today)
        val offset = if (sex == Sex.MALE) 5 else -161
        return (10 * weight + 6.25 * height - 5 * age + offset).roundToInt()
    }
}
