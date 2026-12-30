package app.kcalwatch.core

import kotlinx.serialization.Serializable

/** Grams of the three nutrients that carry the energy. */
data class Macros(val carbs: Double, val protein: Double, val fat: Double) {
    operator fun plus(other: Macros) = Macros(carbs + other.carbs, protein + other.protein, fat + other.fat)
}

/**
 * A value about the body that can be dictated. [field] is its name in the day's wellness record of
 * Intervals.icu. The marks from 1 to 4 all run from best to worst there.
 */
@Serializable
enum class Measure(
    val key: String,
    val field: String?,
    val label: String,
    val unit: String,
    val range: ClosedFloatingPointRange<Double>,
    val whole: Boolean = false,
) {
    WEIGHT("peso_kg", "weight", "Peso", "kg", 30.0..250.0),
    BODY_FAT("massa_grassa_percento", "bodyFat", "Massa grassa", "%", 3.0..60.0),
    RESTING_HR("battiti_a_riposo", "restingHR", "Battiti a riposo", "bpm", 25.0..130.0, whole = true),
    HRV("hrv_ms", "hrv", "HRV", "ms", 5.0..300.0),
    SLEEP("sonno_ore", "sleepSecs", "Sonno", "ore", 0.5..24.0),
    SLEEP_SCORE("sonno_punteggio_su_100", "sleepScore", "Punteggio sonno", "/100", 1.0..100.0, whole = true),
    SLEEP_QUALITY("sonno_qualita", "sleepQuality", "Qualità sonno", "/4", 1.0..4.0, whole = true),
    FATIGUE("stanchezza", "fatigue", "Stanchezza", "/4", 1.0..4.0, whole = true),
    SORENESS("dolori_muscolari", "soreness", "Dolori muscolari", "/4", 1.0..4.0, whole = true),
    STRESS("stress", "stress", "Stress", "/4", 1.0..4.0, whole = true),
    MOOD("umore", "mood", "Umore", "/4", 1.0..4.0, whole = true),
    MOTIVATION("motivazione", "motivation", "Motivazione", "/4", 1.0..4.0, whole = true),
    INJURY("infortunio", "injury", "Infortunio", "/4", 1.0..4.0, whole = true),
    SPO2("saturazione_percento", "spO2", "Saturazione", "%", 50.0..100.0),
    SYSTOLIC("pressione_massima", "systolic", "Pressione massima", "mmHg", 70.0..250.0, whole = true),
    DIASTOLIC("pressione_minima", "diastolic", "Pressione minima", "mmHg", 40.0..150.0, whole = true),

    /** Only the profile of this app knows it. */
    HEIGHT("altezza_cm", null, "Altezza", "cm", 120.0..230.0),
    ;

    val isMark get() = unit == "/4"

    fun show(value: Double): String {
        if (this == SLEEP) {
            val minutes = Math.round(value * 60)
            return if (minutes % 60 == 0L) "${minutes / 60} ore" else "${minutes / 60} ore e ${minutes % 60} min"
        }
        val number = if (value % 1.0 == 0.0) "${value.toLong()}" else "%.1f".format(value).replace('.', ',')
        return if (unit.startsWith("/")) number + unit else "$number $unit"
    }
}

/** How hard an activity was. [kind] is a name of [sportName] in lower case, or null for the last one. */
@Serializable
data class Effort(
    /** 1 to 10. */
    val rpe: Int? = null,
    /** 1 (strong) to 5 (weak). */
    val feel: Int? = null,
    val kind: String? = null,
) {
    fun matches(sport: String): Boolean {
        val name = sportName(sport).lowercase()
        return kind == null || kind == name || kind == "bici" && name == "rulli"
    }

    fun show(): String = listOfNotNull(
        rpe?.let { "RPE $it" },
        feel?.let { "sensazione $it/5" },
        kind,
    ).joinToString(" · ")
}

/** What one dictation said, ready to be saved. */
data class Dictation(
    val foods: List<FoodEntry> = emptyList(),
    val measures: Map<Measure, Double> = emptyMap(),
    val efforts: List<Effort> = emptyList(),
    /** Symptoms and the like, in the person's own words. */
    val health: String = "",
    /** The person takes back the last meal. */
    val undo: Boolean = false,
    /** The assumptions behind the estimate. */
    val note: String = "",
    /** What was heard but not understood. */
    val unknown: List<String> = emptyList(),
) {
    val isEmpty get() = foods.isEmpty() && measures.isEmpty() && efforts.isEmpty() && health.isBlank() && !undo
}

fun sportName(sport: String): String = when {
    sport == "VirtualRide" -> "RULLI"
    sport.endsWith("Ride") -> "BICI"
    sport.endsWith("Run") -> "CORSA"
    sport.endsWith("Swim") -> "NUOTO"
    sport == "WeightTraining" || sport == "Workout" || sport == "Crossfit" -> "PALESTRA"
    sport == "Walk" -> "CAMMINATA"
    sport == "Hike" -> "ESCURSIONE"
    sport.endsWith("Ski") -> "SCI"
    sport == "Yoga" || sport == "Pilates" -> sport.uppercase()
    else -> "ALTRO"
}
