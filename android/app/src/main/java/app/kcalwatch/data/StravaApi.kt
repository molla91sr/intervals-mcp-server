package app.kcalwatch.data

import app.kcalwatch.core.Activity
import app.kcalwatch.core.Series
import app.kcalwatch.core.Source
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

@Serializable
data class StravaTokens(val access: String, val refresh: String, val expiresAt: Long)

@Serializable
data class StravaApp(val clientId: String, val clientSecret: String)

@Serializable
private data class StravaTokenDto(
    @SerialName("access_token") val access: String,
    @SerialName("refresh_token") val refresh: String,
    @SerialName("expires_at") val expiresAt: Long,
)

@Serializable
data class StravaActivityDto(
    val id: String,
    val name: String? = null,
    @SerialName("sport_type") val sportType: String? = null,
    val type: String? = null,
    @SerialName("start_date_local") val startLocal: String,
    @SerialName("moving_time") val movingTime: Double? = null,
    @SerialName("elapsed_time") val elapsedTime: Double? = null,
    @SerialName("average_watts") val averageWatts: Double? = null,
    @SerialName("average_heartrate") val averageHr: Double? = null,
    /** Only in the answer for a single activity, not in the list. */
    val calories: Double? = null,
) {
    fun toActivity(): Activity {
        val moving = movingTime?.roundToInt() ?: 0
        val sport = sportType ?: type ?: ""
        return Activity(
            id = id,
            sources = setOf(Source.STRAVA),
            name = name ?: sport,
            sport = sport,
            start = parseLocal(startLocal),
            movingSec = moving,
            elapsedSec = elapsedTime?.roundToInt() ?: moving,
            kcal = calories?.roundToInt()?.takeIf { it > 0 },
            avgWatts = averageWatts?.roundToInt()?.takeIf { it > 0 },
            avgHr = averageHr?.roundToInt()?.takeIf { it > 0 },
            stravaId = id,
        )
    }
}

@Serializable
private data class StravaStreamDto(val data: List<Double?> = emptyList())

@Serializable
private data class StravaStreamsDto(
    val watts: StravaStreamDto? = null,
    val heartrate: StravaStreamDto? = null,
)

/** The OAuth side of Strava, for the person's own API application. */
class StravaAuth(
    private val http: Http,
    private val tokenUrl: HttpUrl = "https://www.strava.com/oauth/token".toHttpUrl(),
) {
    suspend fun exchange(app: StravaApp, code: String): StravaTokens =
        token(app, "authorization_code", "code" to code)

    suspend fun refresh(app: StravaApp, refreshToken: String): StravaTokens =
        token(app, "refresh_token", "refresh_token" to refreshToken)

    private suspend fun token(app: StravaApp, grant: String, extra: Pair<String, String>): StravaTokens {
        val form = FormBody.Builder()
            .add("client_id", app.clientId)
            .add("client_secret", app.clientSecret)
            .add("grant_type", grant)
            .add(extra.first, extra.second)
            .build()
        val answer = http.fetch(
            Request.Builder().url(tokenUrl).post(form).build(),
            StravaTokenDto.serializer(),
        )
        return StravaTokens(answer.access, answer.refresh, answer.expiresAt)
    }

    companion object {
        /** Its host has to be the "Authorization Callback Domain" of the Strava application. */
        const val REDIRECT = "kcalwatch://localhost"

        fun authorizeUrl(clientId: String, state: String): HttpUrl =
            "https://www.strava.com/oauth/mobile/authorize".toHttpUrl().newBuilder()
                .addQueryParameter("client_id", clientId)
                .addQueryParameter("redirect_uri", REDIRECT)
                .addQueryParameter("response_type", "code")
                .addQueryParameter("approval_prompt", "auto")
                .addQueryParameter("scope", "activity:read_all")
                .addQueryParameter("state", state)
                .build()
    }
}

class StravaApi(
    private val http: Http,
    private val accessToken: String,
    private val base: HttpUrl = DEFAULT_BASE.toHttpUrl(),
) {
    suspend fun activities(day: LocalDate, zone: ZoneId): List<Activity> {
        // A margin on both sides, since the filter counts in UTC and the day is a local one.
        val after = day.atStartOfDay(zone).minusHours(14).toEpochSecond()
        val before = day.plusDays(1).atStartOfDay(zone).plusHours(14).toEpochSecond()
        return http.fetch(
            get("athlete/activities", "after" to "$after", "before" to "$before", "per_page" to "100"),
            ListSerializer(StravaActivityDto.serializer()),
        ).map { it.toActivity() }.filter { it.start.toLocalDate() == day }
    }

    suspend fun calories(stravaId: String): Int? =
        http.fetch(get("activities/$stravaId"), StravaActivityDto.serializer()).toActivity().kcal

    suspend fun series(stravaId: String, blocks: Int): Series? {
        val streams = http.fetch(
            get("activities/$stravaId/streams", "keys" to "watts,heartrate", "key_by_type" to "true"),
            StravaStreamsDto.serializer(),
        )
        return pickSeries(streams.watts?.data, streams.heartrate?.data, blocks)
    }

    private fun get(path: String, vararg query: Pair<String, String>): Request {
        val url = base.newBuilder().addPathSegments(path)
        query.forEach { (name, value) -> url.addQueryParameter(name, value) }
        return Request.Builder().url(url.build())
            .header("Authorization", "Bearer $accessToken")
            .build()
    }

    companion object {
        const val DEFAULT_BASE = "https://www.strava.com/api/v3/"
    }
}
