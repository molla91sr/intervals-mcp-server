package app.kcalwatch.data

import app.kcalwatch.core.Activity
import app.kcalwatch.core.Series
import app.kcalwatch.core.SeriesKind
import app.kcalwatch.core.Source
import app.kcalwatch.core.toBlocks
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.roundToInt
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
data class IntervalsActivityDto(
    val id: String,
    @SerialName("start_date_local") val startLocal: String,
    val type: String? = null,
    val name: String? = null,
    val source: String? = null,
    @SerialName("strava_id") val stravaId: String? = null,
    @SerialName("moving_time") val movingTime: Double? = null,
    @SerialName("elapsed_time") val elapsedTime: Double? = null,
    val calories: Double? = null,
    @SerialName("icu_average_watts") val averageWatts: Double? = null,
    @SerialName("average_heartrate") val averageHr: Double? = null,
    @SerialName("paired_event_id") val pairedEventId: String? = null,
) {
    fun toActivity(): Activity {
        val moving = movingTime?.roundToInt() ?: 0
        return Activity(
            id = id,
            sources = setOf(Source.INTERVALS),
            name = name ?: type ?: "Attività",
            sport = type ?: "",
            start = parseLocal(startLocal),
            movingSec = moving,
            elapsedSec = elapsedTime?.roundToInt() ?: moving,
            kcal = calories?.roundToInt()?.takeIf { it > 0 },
            avgWatts = averageWatts?.roundToInt()?.takeIf { it > 0 },
            avgHr = averageHr?.roundToInt()?.takeIf { it > 0 },
            // What came from Strava carries Strava's own id.
            stravaId = stravaId ?: id.takeIf { source == "STRAVA" },
            pairedEventId = pairedEventId,
            shell = source == "STRAVA" && movingTime == null,
        )
    }
}

@Serializable
data class IntervalsEventDto(
    val id: String,
    val category: String? = null,
    val name: String? = null,
    val type: String? = null,
    @SerialName("start_date_local") val startLocal: String,
    @SerialName("end_date_local") val endLocal: String? = null,
    @SerialName("moving_time") val movingTime: Double? = null,
    @SerialName("icu_training_load") val load: Double? = null,
    @SerialName("icu_ftp") val ftp: Double? = null,
    val joules: Double? = null,
    val description: String? = null,
) {
    val isTraining get() = category == "WORKOUT" || category?.startsWith("RACE_") == true
    val startDate: LocalDate get() = parseLocal(startLocal).toLocalDate()
    val endDate: LocalDate? get() = endLocal?.let { parseLocal(it).toLocalDate() }
}

@Serializable
data class IntervalsAthleteDto(
    val id: String? = null,
    val sex: String? = null,
    @SerialName("icu_weight") val icuWeight: Double? = null,
    val weight: Double? = null,
    val height: Double? = null,
    /** "CM" or "FEET". */
    @SerialName("height_units") val heightUnits: String? = null,
    @SerialName("icu_date_of_birth") val birthDate: String? = null,
) {
    val heightCm: Double? get() = height?.takeIf { it > 0 }?.let {
        when {
            heightUnits == "FEET" && it < 10 -> it * 30.48
            it < 3 -> it * 100
            else -> it
        }
    }
}

@Serializable
private data class IntervalsStreamDto(val type: String, val data: List<Double?> = emptyList())

/** Reads Intervals.icu with the person's own API key. Athlete "0" is the owner of the key. */
class IntervalsApi(
    private val http: Http,
    private val apiKey: String,
    private val base: HttpUrl = "https://intervals.icu/api/v1/".toHttpUrl(),
) {
    suspend fun athlete(): IntervalsAthleteDto =
        http.fetch(get("athlete/0"), IntervalsAthleteDto.serializer())

    suspend fun activities(day: LocalDate): List<Activity> =
        http.fetch(
            get("athlete/0/activities", "oldest" to "$day", "newest" to "${day}T23:59:59"),
            ListSerializer(IntervalsActivityDto.serializer()),
        ).map { it.toActivity() }.filter { it.start.toLocalDate() == day }

    suspend fun events(from: LocalDate, to: LocalDate): List<IntervalsEventDto> =
        http.fetch(
            get("athlete/0/events", "oldest" to "$from", "newest" to "$to"),
            ListSerializer(IntervalsEventDto.serializer()),
        )

    suspend fun series(activityId: String, blocks: Int): Series? {
        val streams = http.fetch(
            get("activity/$activityId/streams.json", "types" to "watts,heartrate"),
            ListSerializer(IntervalsStreamDto.serializer()),
        ).associate { it.type to it.data }
        return pickSeries(streams["watts"], streams["heartrate"], blocks)
    }

    /** The note that the day already has, or an empty one. */
    suspend fun comments(day: LocalDate): String = try {
        val record = http.fetch(get("athlete/0/wellness/$day"), JsonObject.serializer())
        (record["comments"] as? JsonPrimitive)?.contentOrNull.orEmpty()
    } catch (e: HttpException) {
        if (e.status == 404) "" else throw e
    }

    /** Changes only the given fields of the day. */
    suspend fun putWellness(day: LocalDate, fields: JsonObject) = put("athlete/0/wellness/$day", fields)

    /** Changes only the given fields. The site refuses this for what it imported from Strava. */
    suspend fun putActivity(id: String, fields: JsonObject) = put("activity/$id", fields)

    private suspend fun put(path: String, fields: JsonObject) {
        val body = fields.toString().toRequestBody("application/json".toMediaType())
        http.send(request(path).put(body).build())
    }

    private fun get(path: String, vararg query: Pair<String, String>) = request(path, *query).build()

    private fun request(path: String, vararg query: Pair<String, String>): Request.Builder {
        val url = base.newBuilder().addPathSegments(path)
        query.forEach { (name, value) -> url.addQueryParameter(name, value) }
        return Request.Builder().url(url.build())
            .header("Authorization", Credentials.basic("API_KEY", apiKey))
    }
}

/** Power if there is any, else the heart rate. */
internal fun pickSeries(watts: List<Double?>?, heartRate: List<Double?>?, blocks: Int): Series? {
    fun usable(data: List<Double?>?) = data?.takeIf { list -> list.any { it != null && it > 0 } }
    usable(watts)?.let { return Series(SeriesKind.WATTS, toBlocks(it, blocks)) }
    usable(heartRate)?.let { return Series(SeriesKind.HEART_RATE, toBlocks(it, blocks)) }
    return null
}

/** Local times come as "2026-01-31T07:30:00", from Strava with a "Z" that does not mean UTC. */
internal fun parseLocal(text: String): LocalDateTime {
    val plain = text.removeSuffix("Z")
    return if ('T' in plain) LocalDateTime.parse(plain) else LocalDate.parse(plain).atStartOfDay()
}
