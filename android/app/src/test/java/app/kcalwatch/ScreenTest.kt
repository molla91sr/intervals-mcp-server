package app.kcalwatch

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration as WorkConfiguration
import androidx.work.WorkManager
import app.kcalwatch.core.DaySnapshot
import app.kcalwatch.core.FoodEntry
import app.kcalwatch.core.Macros
import app.kcalwatch.core.Moment
import app.kcalwatch.core.PlannedWorkout
import app.kcalwatch.core.Source
import app.kcalwatch.data.Store
import app.kcalwatch.ui.DictationActivity
import app.kcalwatch.ui.MainActivity
import app.kcalwatch.ui.SettingsActivity
import app.kcalwatch.voice.Report
import app.kcalwatch.voice.Voice
import app.kcalwatch.voice.VoiceState
import java.io.File
import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** Opens each screen with made-up data and draws all of it to build/screens, to be looked at. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w384dp-h832dp-xhdpi")
class ScreenTest {
    private val out = File("build/screens").apply { mkdirs() }

    @Before fun fill() {
        val today = LocalDate.now()
        if (!WorkManager.isInitialized()) WorkManager.initialize(app, WorkConfiguration.Builder().build())
        val store = Store(ApplicationProvider.getApplicationContext(), PlainBox())
        store.body = PERSON
        val ride = onIntervals("i1", today.atTime(9, 0), 5520, kcal = 1180)
            .copy(name = "Soglia sui rulli", sources = Source.entries.toSet())
        val gym = onStrava("77", today.atTime(18, 0), 3300, "WeightTraining", 321)
            .copy(name = "Pesi", kcalEstimated = true)
        store.snapshot = DaySnapshot(
            today, today.atTime(20, 5), listOf(ride, gym), listOf(PlannedWorkout("1", "Soglia", "Ride", 5400, 1120, done = true)),
        )
        store.addFood(
            today,
            listOf(
                FoodEntry("1", "a", "Gel", "2", 200, Moment.ACTIVITY),
                FoodEntry("2", "b", "Pasta al pomodoro con parmigiano", "120 g", 560, Moment.DAY, 94.0, 22.0, 13.0),
            ),
        )
    }

    private fun open(name: String, type: Class<out Activity>): String {
        val activity = Robolectric.buildActivity(type).setup().windowFocusChanged(true).get()
        val scroll = activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as ViewGroup
        val width = View.MeasureSpec.makeMeasureSpec(768, View.MeasureSpec.EXACTLY)
        scroll.measure(width, View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val height = scroll.paddingTop + scroll.getChildAt(0).measuredHeight + scroll.paddingBottom
        scroll.layout(0, 0, 768, height)
        val bitmap = Bitmap.createBitmap(768, height, Bitmap.Config.ARGB_8888)
        scroll.draw(Canvas(bitmap))
        File(out, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return texts(scroll).joinToString("\n")
    }

    private fun texts(view: View): List<CharSequence> = when (view) {
        is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        is TextView -> listOf(view.text)
        else -> emptyList()
    }

    @Test fun `the diary shows the food and where each activity comes from`() {
        val text = open("diario", MainActivity::class.java)
        assertTrue("Pasta al pomodoro con parmigiano, 120 g" in text)
        assertTrue("Intervals e Strava, contata una volta" in text)
        assertTrue("321 kcal (stima)" in text)
    }

    @Test fun `the dictation screen says how it works`() =
        assertTrue("Tocca Stop per finire" in open("dettatura", DictationActivity::class.java))

    @Test fun `a report shows what was saved and can take it back`() {
        val report = Report(
            "SALVATE 353 KCAL", listOf("Pasta, 100 g a crudo" to "353 kcal", "Peso" to "70,4 kg"),
            Macros(71.0, 13.0, 1.5), "Stima del telefono.", canUndo = true,
        )
        Voice.set(VoiceState.Done(report))
        val text = open("salvato", DictationActivity::class.java)
        assertTrue("70,4 kg" in text && "Carbo 71" in text && "Annulla il pasto" in text)
    }

    @Test fun `a typed sentence is saved like a spoken one`() {
        val activity = Robolectric.buildActivity(DictationActivity::class.java).setup().windowFocusChanged(true).get()
        val content = activity.findViewById<ViewGroup>(android.R.id.content)
        all(content).filterIsInstance<EditText>().single().setText("due banane")
        find(activity, "Salva il testo scritto")!!.performClick()
        // The sentence is read off the main thread.
        repeat(200) {
            ShadowLooper.idleMainLooper()
            if (Voice.state.value !is VoiceState.Done) Thread.sleep(20)
        }
        assertEquals(211, store().food(LocalDate.now()).last().kcal)
        assertEquals("SALVATE 211 KCAL", texts(content).map { "$it" }.first { it.startsWith("SAL") })
    }

    @Test fun `the settings show a weight that was dictated meanwhile`() {
        val screen = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        val content = screen.get().findViewById<ViewGroup>(android.R.id.content)
        screen.pause().stop()
        store().run { body = body.copy(weightKg = 88.8) }
        screen.restart().start().resume()
        assertTrue("88,8" in texts(content).map { "$it" })
    }

    @After fun quiet() = Voice.set(VoiceState.Idle)

    private fun all(view: View): List<View> =
        listOf(view) + if (view is ViewGroup) (0 until view.childCount).flatMap { all(view.getChildAt(it)) } else emptyList()

    private val app get() = ApplicationProvider.getApplicationContext<Application>()

    private fun store() = Store(app, PlainBox())

    private fun find(activity: Activity, label: String): View? =
        arrayListOf<View>().also {
            activity.window.decorView.findViewsWithText(it, label, View.FIND_VIEWS_WITH_TEXT)
        }.firstOrNull { it is TextView && it.text.toString() == label }

    @Test fun `the settings open with the saved profile`() =
        assertTrue("1/1/1990" in open("impostazioni", SettingsActivity::class.java))
}
