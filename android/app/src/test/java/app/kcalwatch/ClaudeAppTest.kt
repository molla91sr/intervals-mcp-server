package app.kcalwatch

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.test.core.app.ApplicationProvider
import app.kcalwatch.core.Moment
import app.kcalwatch.food.ClaudeApp
import app.kcalwatch.food.FoodException
import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ClaudeAppTest {
    private val question = ClaudeApp.question("due gel & 100 g di pasta", LocalDateTime.of(2026, 3, 1, 13, 5))

    private fun json(code: String = question.code, moment: String = "attivita") =
        """{"codice": "$code", "voci": [{"alimento": "Gel", "quantita": "2", "kcal": 200, "momento": "$moment"}], "nota": "Gel da 40 g."}"""

    @Test fun `the question carries the words, the time and its code`() {
        val prompt = ClaudeApp.prompt(question)
        assertTrue("due gel & 100 g di pasta" in prompt)
        assertTrue("Ora: 13:05" in prompt)
        assertTrue(question.code in prompt)
        assertEquals(LocalDate.of(2026, 3, 1), question.day)
    }

    @Test fun `an answer is read with or without the text around it`() {
        val bare = ClaudeApp.read(json(), question)!!
        assertEquals(200, bare.entries.single().kcal)
        assertEquals("Gel da 40 g.", bare.note)
        val chatty = ClaudeApp.read("Ecco la stima:\n```json\n${json(moment = "attività")}\n```\nBuona pedalata!", question)!!
        assertEquals(Moment.ACTIVITY, chatty.entries.single().moment)
    }

    @Test fun `other copied text is not an answer`() {
        assertNull(ClaudeApp.read("", question))
        assertNull(ClaudeApp.read("lista della spesa", question))
        assertNull(ClaudeApp.read("""{"altro": 1}""", question))
        assertNull(ClaudeApp.read(ClaudeApp.prompt(question), question))
    }

    @Test fun `an old or broken answer is refused with a reason`() {
        val old = ClaudeApp.question("x").code.let { if (it == question.code) "0000" else it }
        assertTrue("altra richiesta" in assertThrows(FoodException::class.java) { ClaudeApp.read(json(old), question) }.message!!)
        val cut = """{"codice": "${question.code}", "voci": [{"alimento": "Gel"}]}"""
        assertThrows(FoodException::class.java) { ClaudeApp.read(cut, question) }
    }

    @Test fun `the Claude app gets the text, else its web page does`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val page = ClaudeApp.intent(question, app.packageManager)
        assertEquals(Intent.ACTION_VIEW, page.action)
        assertEquals("claude.ai", page.data!!.host)
        assertEquals(ClaudeApp.prompt(question), page.data!!.getQueryParameter("q"))

        val target = ComponentName(ClaudeApp.PACKAGE, "Share")
        shadowOf(app.packageManager).apply {
            addActivityIfNotPresent(target)
            addIntentFilterForActivity(
                target,
                IntentFilter(Intent.ACTION_SEND).apply { addCategory(Intent.CATEGORY_DEFAULT); addDataType("text/plain") },
            )
        }
        val share = ClaudeApp.intent(question, app.packageManager)
        assertEquals(Intent.ACTION_SEND, share.action)
        assertEquals(ClaudeApp.PACKAGE, share.`package`)
        assertEquals(ClaudeApp.prompt(question), share.getStringExtra(Intent.EXTRA_TEXT))
    }
}
