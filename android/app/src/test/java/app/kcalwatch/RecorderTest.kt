package app.kcalwatch

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.kcalwatch.core.DaySnapshot
import app.kcalwatch.core.Measure
import app.kcalwatch.data.Http
import app.kcalwatch.data.IntervalsApi
import app.kcalwatch.data.Outbox
import app.kcalwatch.data.Outgoing
import app.kcalwatch.data.Store
import app.kcalwatch.voice.Recorder
import app.kcalwatch.voice.Report
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** From the words to what is saved on the phone and what reaches Intervals.icu. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RecorderTest {
    private val server = MockWebServer()
    private val store = Store(ApplicationProvider.getApplicationContext<Application>(), PlainBox())
    private val changes = mutableListOf<Pair<String, JsonObject>>()
    private var comments = ""
    private var offline = false
    private var refused = emptySet<String>()

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path!!.removePrefix("/")
                if (offline) return MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)
                if (path == "v1/messages" || path.startsWith("v1/messages?")) return MockResponse().setResponseCode(500).setBody("{}")
                if (request.method == "GET") return MockResponse().setBody(Json.encodeToString(mapOf("comments" to comments)))
                if (path in refused) return MockResponse().setResponseCode(422)
                val body = Json.parseToJsonElement(request.body.readUtf8()) as JsonObject
                changes += path to body
                return MockResponse().setBody("{}")
            }
        }
        server.start()
        store.intervalsKey = "k"
        store.body = PERSON
    }

    @After fun stop() = server.shutdown()

    private fun outbox(day: LocalDate = DAY) = Outbox(store, day) { IntervalsApi(Http(), it, server.url("/")) }

    private fun say(text: String): Report = runBlocking { Recorder(store, DAY, outbox()) { claudeAt(server) }.record(text) }

    private fun sent() = changes.map { (path, body) -> "$path $body" }

    @Test fun `a meal is saved with its nutrients and nothing is sent`() {
        val report = say("cento grammi di pasta e due gel in bici")
        assertEquals("SALVATE 553 KCAL", report.title)
        assertTrue(report.canUndo)
        val view = store.dayView(DAY)
        assertEquals(listOf(200, 353), listOf(view.eatenActivityKcal, view.eatenDayKcal))
        assertEquals(121.0, view.eatenMacros!!.carbs, 1e-9)
        assertEquals(emptyList<String>(), sent())
    }

    @Test fun `the weight goes to the profile and, with the sleep, to Intervals`() {
        val report = say("peso 69 virgola 5 e ho dormito sette ore e mezza")
        assertEquals(69.5, store.body.weightKg!!, 0.0)
        assertEquals(PERSON.heightCm, store.body.heightCm)
        assertEquals(listOf("""athlete/0/wellness/$DAY {"weight":69.5,"sleepSecs":27000}"""), sent())
        assertEquals(listOf("Peso" to "69,5 kg", "Sonno" to "7 ore e 30 min"), report.lines)
        assertEquals("", report.note)
    }

    @Test fun `a symptom is added to the day's note, which stays`() {
        comments = "Nota mia"
        say("ho mal di gola")
        assertEquals(listOf("""athlete/0/wellness/$DAY {"comments":"Nota mia\nho mal di gola"}"""), sent())
    }

    @Test fun `the effort goes to the activity that was meant`() {
        store.snapshot = DaySnapshot(
            DAY, at(20),
            listOf(onIntervals("i1", at(9), 3600), onIntervals("i2", at(18), 3600, "WeightTraining"), onIntervals("i3", at(7), 900)),
        )
        say("rpe 7 sui rulli")
        say("rpe 5 con sensazioni buone")
        assertEquals(listOf("""activity/i1 {"icu_rpe":7}""", """activity/i2 {"icu_rpe":5,"feel":2}"""), sent())
    }

    @Test fun `an activity that only Strava has gets its effort in the day's note`() {
        store.snapshot = DaySnapshot(DAY, at(20), listOf(onStrava("77", at(9), 3600)))
        say("rpe 8")
        assertEquals(listOf("""athlete/0/wellness/$DAY {"comments":"RPE 8 · 77"}"""), sent())
        // The same where Intervals has it but may not change it.
        changes.clear()
        refused = setOf("activity/i5")
        store.snapshot = DaySnapshot(DAY, at(20), listOf(onIntervals("i5", at(9), 3600)))
        say("rpe 6")
        assertEquals(listOf("""athlete/0/wellness/$DAY {"comments":"RPE 6 · i5"}"""), sent())
    }

    @Test fun `without a network it waits, and goes once`() {
        offline = true
        assertTrue("prossimo aggiornamento" in say("peso 70").note)
        assertEquals(listOf(Outgoing(DAY, mapOf(Measure.WEIGHT to 70.0))), store.outbox)
        offline = false
        assertTrue(runBlocking { outbox().send(emptyList()) })
        assertTrue(runBlocking { outbox().send(emptyList()) })
        assertEquals(1, changes.size)
    }

    @Test fun `an effort waits for its activity, but not beyond the day`() {
        say("rpe 7")
        assertEquals(1, store.outbox.size)
        assertEquals(emptyList<String>(), sent())
        runBlocking { outbox(DAY.plusDays(1)).send(emptyList()) }
        assertEquals(listOf("""athlete/0/wellness/$DAY {"comments":"RPE 7"}"""), sent())
        assertEquals(emptyList<Outgoing>(), store.outbox)
    }

    @Test fun `one refused change does not hold up the others`() {
        refused = setOf("athlete/0/wellness/${DAY.minusDays(1)}")
        store.outbox = listOf(Outgoing(DAY.minusDays(1), mapOf(Measure.WEIGHT to 70.0)))
        say("peso 71")
        assertEquals(1, changes.size)
        assertEquals(emptyList<Outgoing>(), store.outbox)
    }

    @Test fun `if Claude fails the phone does it`() {
        store.claudeKey = "k"
        val report = say("una mela")
        assertEquals("SALVATE 94 KCAL", report.title)
        assertTrue("Claude" in report.note)
    }

    @Test fun `the last meal can be taken back by voice`() {
        say("una mela")
        say("una banana e un caffè")
        assertEquals("TOLTE 107 KCAL", say("annulla l'ultimo pasto").title)
        assertEquals(listOf("Mela"), store.food(DAY).map { it.name })
    }

    @Test fun `what is not understood is said, and nothing is saved`() {
        assertEquals("NON HO CAPITO", say("buongiorno come va").title)
        assertEquals("NON HO SENTITO NULLA", say(" ").title)
        assertTrue("seitan" in say("un piatto di seitan e una mela").note)
        assertEquals(1, store.food(DAY).size)
    }
}
