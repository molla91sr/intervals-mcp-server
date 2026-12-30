package app.kcalwatch.core

import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

object LocalDateSerializer : KSerializer<LocalDate> {
    override val descriptor = PrimitiveSerialDescriptor("LocalDate", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: LocalDate) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): LocalDate = LocalDate.parse(decoder.decodeString())
}

object LocalDateTimeSerializer : KSerializer<LocalDateTime> {
    override val descriptor = PrimitiveSerialDescriptor("LocalDateTime", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: LocalDateTime) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): LocalDateTime = LocalDateTime.parse(decoder.decodeString())
}

@Serializable
enum class Source { INTERVALS, STRAVA }

@Serializable
enum class SeriesKind { WATTS, HEART_RATE }

/** The day's trace of one activity, already reduced to a few averaged blocks. */
@Serializable
data class Series(val kind: SeriesKind, val blocks: List<Int>)

@Serializable
data class Activity(
    val id: String,
    val sources: Set<Source>,
    val name: String,
    val sport: String,
    @Serializable(with = LocalDateTimeSerializer::class) val start: LocalDateTime,
    val movingSec: Int,
    val elapsedSec: Int,
    val kcal: Int? = null,
    val kcalEstimated: Boolean = false,
    val avgWatts: Int? = null,
    val avgHr: Int? = null,
    val stravaId: String? = null,
    val pairedEventId: String? = null,
    val series: Series? = null,
    /**
     * Intervals.icu may not pass on what it imported from Strava: such an activity arrives as an
     * empty shell (id and start only). It stays one until Strava itself fills it in.
     */
    val shell: Boolean = false,
)

@Serializable
data class PlannedWorkout(
    val id: String,
    val name: String,
    val sport: String,
    val durationSec: Int,
    val kcal: Int,
    val load: Int? = null,
    val steps: String? = null,
    val done: Boolean = false,
)

@Serializable
data class NextWorkout(
    @Serializable(with = LocalDateSerializer::class) val date: LocalDate,
    val name: String,
    val durationSec: Int,
)

/** All that the last refresh learned about one day. */
@Serializable
data class DaySnapshot(
    @Serializable(with = LocalDateSerializer::class) val date: LocalDate,
    @Serializable(with = LocalDateTimeSerializer::class) val fetchedAt: LocalDateTime,
    val activities: List<Activity> = emptyList(),
    val planned: List<PlannedWorkout> = emptyList(),
    val next: NextWorkout? = null,
    val phase: String? = null,
    val warnings: List<Warning> = emptyList(),
)

@Serializable
enum class Warning(val label: String) {
    INTERVALS_KEY("CHIAVE INTERVALS NON VALIDA"),
    INTERVALS_DOWN("INTERVALS NON RISPONDE"),
    STRAVA_MISSING("STRAVA NON COLLEGATA"),
    STRAVA_AUTH("RICOLLEGA STRAVA"),
    STRAVA_DOWN("STRAVA NON RISPONDE"),
}

@Serializable
enum class Sex { MALE, FEMALE }

/** What the energy formula needs to know about the person. */
@Serializable
data class Body(
    val weightKg: Double? = null,
    val heightCm: Double? = null,
    @Serializable(with = LocalDateSerializer::class) val birthDate: LocalDate? = null,
    val sex: Sex? = null,
) {
    val complete get() = weightKg != null && heightCm != null && birthDate != null && sex != null
}

@Serializable
enum class Moment(val label: String) {
    @SerialName("attivita") ACTIVITY("IN ATTIVITÀ"),

    @SerialName("giornata") DAY("GIORNATA"),
}

@Serializable
data class FoodEntry(
    val id: String,
    /** Entries that came out of one dictation share it, so that one tap undoes them all. */
    val batch: String,
    val name: String,
    val quantity: String,
    val kcal: Int,
    val moment: Moment,
    /** Grams. Unknown for what was typed in by hand. */
    val carbs: Double? = null,
    val protein: Double? = null,
    val fat: Double? = null,
) {
    val macros get() = if (carbs != null && protein != null && fat != null) Macros(carbs, protein, fat) else null
}
