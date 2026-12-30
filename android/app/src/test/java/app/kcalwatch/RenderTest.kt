package app.kcalwatch

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import app.kcalwatch.core.DaySnapshot
import app.kcalwatch.core.DayView
import app.kcalwatch.core.EnergyRules
import app.kcalwatch.core.FoodEntry
import app.kcalwatch.core.Macros
import app.kcalwatch.core.Moment
import app.kcalwatch.core.NextWorkout
import app.kcalwatch.core.PlannedWorkout
import app.kcalwatch.core.Series
import app.kcalwatch.core.SeriesKind
import app.kcalwatch.core.Warning
import app.kcalwatch.widget.DisplayStatus
import app.kcalwatch.widget.LcdRenderer
import app.kcalwatch.voice.PhoneReader
import app.kcalwatch.voice.Report
import app.kcalwatch.voice.VoiceState
import java.io.File
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Draws the widget in each state and size to build/widget, to be looked at. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class RenderTest {
    private val renderer = LcdRenderer(ApplicationProvider.getApplicationContext<Context>())
    private val rules = EnergyRules(PERSON)
    private val out = File("build/widget").apply { mkdirs() }

    private fun watts(low: Int, high: Int) =
        Series(SeriesKind.WATTS, List(60) { i -> if (i < 8 || i > 54) low else if ((i / 7) % 2 == 0) high else low + 30 + (12 * sin(i.toDouble())).toInt() })

    private val ride = onIntervals("i1", at(9), 5520, kcal = 1180).copy(avgWatts = 214, avgHr = 141, series = watts(120, 290))
    private val gym = onStrava("77", at(18), 3300, "WeightTraining", 321).copy(kcalEstimated = true)
    private val threshold = PlannedWorkout(
        "1", "Soglia 3x12 minuti", "Ride", 5400, 1120, 92, "15m 60% · 3× 12m 95-100% · 5m 55% · 10m 50%",
    )
    private val weights = PlannedWorkout("2", "Palestra forza", "WeightTraining", 3600, 350, 20)
    private val meals = listOf(
        FoodEntry("1", "a", "Gel", "2", 200, Moment.ACTIVITY, 50.0, 0.0, 0.0),
        FoodEntry("2", "a", "Borraccia", "750 ml", 160, Moment.ACTIVITY, 40.0, 0.0, 0.0),
        FoodEntry("3", "a", "Pasta", "120 g", 1060, Moment.DAY, 160.0, 41.0, 28.0),
    )
    private val next = NextWorkout(DAY.plusDays(2), "Fondo lento", 9000)

    private fun day(snapshot: DaySnapshot?, food: List<FoodEntry> = meals, rules: EnergyRules = this.rules) =
        DayView.of(DAY, snapshot, food, rules)

    private fun draw(name: String, view: DayView, status: DisplayStatus = DisplayStatus()) {
        for ((size, width, height) in listOf(Triple("4x5", 360, 470), Triple("4x4", 360, 380), Triple("alto", 360, 600), Triple("basso", 340, 290))) {
            val bitmap = renderer.render(view, status, width * 3, height * 3)
            assertEquals(width * 3, bitmap.width)
            File(out, "$name-$size.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun `morning with the table`() =
        draw("tabella", day(DaySnapshot(DAY, at(7, 40), planned = listOf(threshold, weights), phase = "Blocco 2"), meals.takeLast(1)))

    @Test fun `one of two done`() =
        draw("meta", day(DaySnapshot(DAY, at(13, 10), listOf(ride), listOf(threshold.copy(done = true), weights), phase = "Blocco 2")))

    @Test fun `all done, one ride`() =
        draw("grafico", day(DaySnapshot(DAY, at(13, 10), listOf(ride), listOf(threshold.copy(done = true)), phase = "Blocco 2")))

    @Test fun `many activities`() = draw(
        "molte",
        day(
            DaySnapshot(
                DAY, at(20, 5),
                listOf(
                    ride.copy(id = "i1", movingSec = 1500, series = watts(100, 200)),
                    ride.copy(id = "i2", movingSec = 2300, series = watts(140, 300)),
                    ride.copy(id = "i3", movingSec = 900, series = watts(90, 160)),
                    gym,
                ),
                phase = "Settimana di recupero attivo", warnings = listOf(Warning.STRAVA_DOWN),
            ),
        ),
    )

    @Test fun `rest day`() = draw("riposo", day(DaySnapshot(DAY, at(9, 30), next = next)))

    @Test fun `too much eaten, big numbers`() = draw(
        "oltre",
        day(
            DaySnapshot(DAY, at(22, 0), listOf(ride.copy(movingSec = 39_900, kcal = 8450)), listOf(threshold.copy(done = true, kcal = 8200, durationSec = 38_000))),
            meals + FoodEntry("9", "b", "Cena", "", 11_200, Moment.DAY),
        ),
    )

    @Test fun `no profile yet`() =
        draw("profilo", day(null, emptyList(), EnergyRules(PERSON.copy(heightCm = null))), DisplayStatus(refreshing = true))

    @Test fun `listening, then the result`() {
        val done = day(DaySnapshot(DAY, at(13, 10), listOf(ride), listOf(threshold.copy(done = true))))
        draw("ascolto-inizio", done, DisplayStatus(voice = VoiceState.Listening("")))
        val long = "allora a colazione ho mangiato uno yogurt greco con due cucchiai di miele e una manciata di noci poi in bici " +
            "due gel e una borraccia di maltodestrine e a pranzo cento grammi di riso con il pollo e un cucchiaio di olio ho dormito sette ore"
        draw("ascolto", done, DisplayStatus(voice = VoiceState.Listening(long)))
        draw("calcolo", done, DisplayStatus(voice = VoiceState.Thinking(long)))
        val eaten = PhoneReader.read(
            "yogurt greco con due cucchiai di miele e una manciata di noci, 100 g di riso, 150 g di petto di pollo e un cucchiaio di olio",
        )
        val report = Report(
            "SALVATE ${eaten.foods.sumOf { it.kcal }} KCAL",
            eaten.foods.map { "${it.name}, ${it.quantity}" to "${it.kcal} kcal" } +
                listOf("Peso" to "70,4 kg", "RPE 7 · rulli" to "", "ho mal di gola" to ""),
            eaten.foods.mapNotNull { it.macros }.reduce(Macros::plus), eaten.note, canUndo = true,
        )
        draw("salvato", done, DisplayStatus(voice = VoiceState.Done(report)))
        draw("salvato-breve", done, DisplayStatus(voice = VoiceState.Done(Report("SALVATO", listOf("Peso" to "70,4 kg", "Sonno" to "7 ore e 30 min")))))
        draw("non-capito", done, DisplayStatus(voice = VoiceState.Done(Report("NON HO CAPITO", note = "Ho sentito: buongiorno come va"))))
    }

    @Test fun `not connected`() = draw("inizio", day(null, emptyList()), DisplayStatus(configured = false))
}
