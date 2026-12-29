package app.kcalwatch

import android.app.Activity
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.kcalwatch.core.DaySnapshot
import app.kcalwatch.core.FoodEntry
import app.kcalwatch.core.Moment
import app.kcalwatch.core.PlannedWorkout
import app.kcalwatch.core.Source
import app.kcalwatch.data.Store
import app.kcalwatch.food.ClaudeApp
import app.kcalwatch.ui.DictationActivity
import app.kcalwatch.ui.MainActivity
import app.kcalwatch.ui.SettingsActivity
import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Opens each screen with made-up data and draws all of it to build/screens, to be looked at. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w384dp-h832dp-xhdpi")
class ScreenTest {
    private val out = File("build/screens").apply { mkdirs() }

    @Before fun fill() {
        val today = LocalDate.now()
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
                FoodEntry("2", "b", "Pasta al pomodoro con parmigiano", "120 g", 560, Moment.DAY),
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

    @Test fun `without speech recognition the dictation asks to write`() =
        assertTrue("Scrivi qui sotto" in open("dettatura", DictationActivity::class.java))

    @Test fun `a dictation that is with Claude shows the way on`() {
        store().question = ClaudeApp.question("due gel in bici")
        val text = open("attesa", DictationActivity::class.java)
        assertTrue("copia la risposta e torna qui" in text)
        assertTrue("Incolla la risposta" in text)
    }

    @Test fun `the question can be copied by hand and is not taken for its answer`() {
        val question = ClaudeApp.question("una mela")
        store().question = question
        val activity = Robolectric.buildActivity(DictationActivity::class.java).setup().windowFocusChanged(true).get()
        find(activity, "Copia la richiesta")!!.performClick()
        val copied = app.getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text
        assertEquals(ClaudeApp.prompt(question), copied.toString())
        find(activity, "Incolla la risposta")!!.performClick()
        assertEquals(question, store().question)
        assertTrue(store().food(question.day).none { it.name == "una mela" })
    }

    @Test fun `the copied answer is saved once, on the day of the meal`() {
        val yesterday = LocalDate.now().minusDays(1)
        val question = ClaudeApp.question("una mela", yesterday.atTime(23, 58))
        store().question = question
        val answer = """{"codice":"${question.code}","voci":[{"alimento":"Mela","quantita":"1","kcal":80,"momento":"giornata"}],"nota":"Mela media."}"""
        app.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("", answer))
        val activity = Robolectric.buildActivity(DictationActivity::class.java).setup().windowFocusChanged(true).get()
        find(activity, "Incolla la risposta")?.performClick()
        assertEquals(listOf(80), store().food(yesterday).map { it.kcal })
        assertNull(store().question)
        find(activity, "Annulla")!!.performClick()
        assertTrue(store().food(yesterday).isEmpty())
    }

    private val app get() = ApplicationProvider.getApplicationContext<Application>()

    private fun store() = Store(app, PlainBox())

    private fun find(activity: Activity, label: String): View? =
        arrayListOf<View>().also {
            activity.window.decorView.findViewsWithText(it, label, View.FIND_VIEWS_WITH_TEXT)
        }.firstOrNull { it is TextView && it.text.toString() == label }

    @Test fun `the settings open with the saved profile`() =
        assertTrue("1/1/1990" in open("impostazioni", SettingsActivity::class.java))
}
