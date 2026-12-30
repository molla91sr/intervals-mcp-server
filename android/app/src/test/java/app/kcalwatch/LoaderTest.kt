package app.kcalwatch

import androidx.test.core.app.ApplicationProvider
import app.kcalwatch.core.SeriesKind
import app.kcalwatch.core.Warning
import app.kcalwatch.data.DayLoader
import app.kcalwatch.data.Http
import app.kcalwatch.data.IntervalsApi
import app.kcalwatch.data.SecretBox
import app.kcalwatch.data.Store
import app.kcalwatch.data.StravaApi
import app.kcalwatch.data.StravaApp
import app.kcalwatch.data.StravaAuth
import app.kcalwatch.data.StravaTokens
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The box of the tests only turns the text around: the phone's key store is not here. */
class PlainBox : SecretBox {
    override fun seal(plain: String) = plain.reversed()
    override fun open(sealed: String) = sealed.reversed()
}

@RunWith(RobolectricTestRunner::class)
class LoaderTest {
    private val server = MockWebServer()
    private val answers = mutableMapOf<String, MockResponse>()
    private val asked = mutableListOf<RecordedRequest>()
    private lateinit var store: Store

    private val intervalsDay = """[
      {"id":"i1","start_date_local":"2026-03-14T09:00:00","type":"VirtualRide","name":"Giro","source":"ZWIFT",
       "moving_time":3600,"elapsed_time":3600,"calories":700,"icu_average_watts":200,"average_heartrate":140,"extra":{"a":1}},
      {"id":"77","start_date_local":"2026-03-14T18:00:00","source":"STRAVA","_note":"STRAVA activities are not available via the API"}
    ]"""
    private val stravaDay = """[
      {"id":76,"name":"Giro","sport_type":"VirtualRide","start_date_local":"2026-03-14T09:00:00Z","moving_time":3600,"elapsed_time":3600},
      {"id":77,"name":"Pesi","sport_type":"WeightTraining","start_date_local":"2026-03-14T18:00:00Z","moving_time":3600,"elapsed_time":3600},
      {"id":60,"name":"Ieri","sport_type":"Run","start_date_local":"2026-03-13T23:00:00Z","moving_time":600,"elapsed_time":600}
    ]"""
    private val events = """[
      {"id":5,"category":"NOTE","name":"Carico 1","start_date_local":"2026-03-09T00:00:00","end_date_local":"2026-03-16T00:00:00"},
      {"id":6,"category":"WORKOUT","name":"Soglia","type":"Ride","start_date_local":"2026-03-14T00:00:00","moving_time":3600,
       "icu_training_load":80,"joules":850000,"icu_ftp":280,"description":"Serie\n- 10m 60%\n\n3x\n- 8m 95%\n- 4m 55%"},
      {"id":7,"category":"WORKOUT","name":"Palestra","type":"WeightTraining","start_date_local":"2026-03-14T00:00:00","moving_time":3600},
      {"id":8,"category":"WORKOUT","name":"Lungo","type":"Ride","start_date_local":"2026-03-15T00:00:00","moving_time":10800}
    ]"""

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                synchronized(asked) { asked += request }
                val path = request.requestUrl!!.encodedPath
                return answers.entries.firstOrNull { path.endsWith(it.key) }?.value ?: MockResponse().setResponseCode(404)
            }
        }
        server.start()
        store = Store(ApplicationProvider.getApplicationContext(), PlainBox())
        store.intervalsKey = "key"
        store.body = PERSON
        store.stravaApp = StravaApp("1", "s")
        store.stravaTokens = StravaTokens("old", "r1", 4_000_000_000)
        say("/icu/athlete/0/activities", intervalsDay)
        say("/icu/athlete/0/events", events)
        say("/icu/activity/i1/streams.json", """[{"type":"watts","data":[100,null,300]},{"type":"heartrate","data":[1,2,3]}]""")
        say("/strava/athlete/activities", stravaDay)
        say("/strava/activities/77", """{"id":77,"start_date_local":"2026-03-14T18:00:00Z","calories":0}""")
        say("/strava/activities/77/streams", "{}")
        say("/token", """{"access_token":"new","refresh_token":"r2","expires_at":4000000000}""")
    }

    @After fun stop() = server.shutdown()

    private fun say(path: String, body: String) { answers[path] = MockResponse().setBody(body) }

    private fun fail(path: String, status: Int) { answers[path] = MockResponse().setResponseCode(status) }

    private fun load() = runBlocking {
        val http = Http()
        DayLoader(
            store,
            http,
            { IntervalsApi(http, it, server.url("/icu/")) },
            { StravaApi(http, it, server.url("/strava/")) },
            StravaAuth(http, server.url("/token")),
        ).load(DAY, ZoneId.of("Europe/Rome")).also { store.snapshot = it }
    }

    @Test fun `both sites make one day`() {
        val day = load()
        assertEquals(listOf("i1", "77"), day.activities.map { it.id })
        val (ride, gym) = day.activities
        assertEquals(700, ride.kcal)
        assertFalse(ride.kcalEstimated)
        assertEquals(SeriesKind.WATTS, ride.series!!.kind)
        assertEquals(listOf(100, 0, 300), ride.series!!.blocks)
        // Strava has no calories for the gym: 5 MET x 70 kg x 1 h.
        assertEquals(350, gym.kcal)
        assertTrue(gym.kcalEstimated)
        assertEquals("Carico 1", day.phase)
        assertEquals("Lungo", day.next!!.name)
        assertEquals(listOf(850, 350), day.planned.map { it.kcal })
        assertTrue(day.planned.all { it.done })
        assertEquals("10m 60% · 3× 8m 95% · 4m 55%", day.planned[0].steps)
        assertTrue(day.warnings.isEmpty())
        // It survives the way to storage and back.
        assertEquals(day, store.snapshot)
    }

    @Test fun `each site gets its own credentials`() {
        load()
        val byPath = asked.associate { it.requestUrl!!.encodedPath to it.getHeader("Authorization") }
        assertEquals("Basic QVBJX0tFWTprZXk=", byPath["/icu/athlete/0/activities"])
        assertEquals("Bearer old", byPath["/strava/athlete/activities"])
    }

    @Test fun `an expired token is renewed and the new pair kept`() {
        store.stravaTokens = StravaTokens("old", "r1", 1)
        load()
        assertEquals("new", store.stravaTokens!!.access)
        assertEquals("r2", store.stravaTokens!!.refresh)
        val list = asked.first { it.requestUrl!!.encodedPath == "/strava/athlete/activities" }
        assertEquals("Bearer new", list.getHeader("Authorization"))
    }

    @Test fun `without Strava the shell counts nothing and the display says why`() {
        store.stravaTokens = null
        val day = load()
        assertEquals(3600, day.activities.sumOf { it.movingSec })
        assertTrue(day.activities.last().shell)
        assertEquals(listOf(Warning.STRAVA_MISSING), day.warnings)
    }

    @Test fun `a site that fails later does not take away what it had said`() {
        val before = load()
        fail("/strava/athlete/activities", 500)
        val after = load()
        assertEquals(before.activities, after.activities)
        assertEquals(listOf(Warning.STRAVA_DOWN), after.warnings)

        fail("/icu/athlete/0/activities", 503)
        val offline = load()
        assertEquals(before.activities, offline.activities)
        assertEquals(before.planned, offline.planned)
        assertEquals(after.fetchedAt, offline.fetchedAt)
    }

    @Test fun `with Intervals down the rides of Strava still count once`() {
        load()
        fail("/icu/athlete/0/activities", 503)
        val day = load()
        assertEquals(7200, day.activities.sumOf { it.movingSec })
        assertEquals(1050, day.activities.sumOf { it.kcal!! })
    }

    @Test fun `an activity deleted on Intervals goes away without Strava`() {
        store.stravaTokens = null
        assertEquals(2, load().activities.size)
        say("/icu/athlete/0/activities", "[]")
        assertTrue(load().activities.isEmpty())
    }

    @Test fun `a wrong key is named`() {
        fail("/icu/athlete/0/activities", 401)
        assertTrue(Warning.INTERVALS_KEY in load().warnings)
    }
}
