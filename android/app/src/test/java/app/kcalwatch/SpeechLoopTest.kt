package app.kcalwatch

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.test.core.app.ApplicationProvider
import app.kcalwatch.voice.SpeechLoop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowSpeechRecognizer

/** The phone's recognition stops at every pause; the person decides when it is over. */
@RunWith(RobolectricTestRunner::class)
class SpeechLoopTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private var text = ""
    private var ended: Pair<String, SpeechLoop.Problem?>? = null
    private val loop = SpeechLoop(app, { text = it }) { words, problem -> ended = words to problem }

    private val phone get() = shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer())

    @Before fun install() {
        val service = ComponentName("speech", "speech.Service")
        shadowOf(app.packageManager).run {
            addServiceIfNotPresent(service)
            addIntentFilterForService(service, IntentFilter(RecognitionService.SERVICE_INTERFACE))
        }
    }

    private fun words(value: String) =
        Bundle().apply { putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(value)) }

    private fun pass(ms: Long = 0) = ShadowLooper.idleMainLooper(ms)

    private fun begin() {
        loop.start()
        pass()
    }

    @Test @Config(sdk = [31]) fun `it goes on after each pause until the person stops it`() {
        begin()
        val asked: Intent = phone.lastRecognizerIntent
        assertEquals("it-IT", asked.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE))
        // As a Long the service ignores it and stops after one phrase.
        assertEquals(10_000, asked.extras!!.get(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS))
        phone.triggerOnPartialResults(words("una"))
        assertEquals("una", text)
        phone.triggerOnResults(words("una mela"))
        pass(1000)
        phone.triggerOnError(SpeechRecognizer.ERROR_NO_MATCH)
        pass(1000)
        phone.triggerOnPartialResults(words("e una pera"))
        assertEquals("una mela e una pera", text)
        assertNull(ended)
        loop.stop()
        phone.triggerOnResults(words("e una pera matura"))
        pass()
        assertEquals("una mela e una pera matura" to null, ended)
    }

    @Test @Config(sdk = [35]) fun `parts of one long session are joined`() {
        begin()
        assertEquals(
            RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS,
            phone.lastRecognizerIntent.getStringExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION),
        )
        loop.ear!!.onSegmentResults(words("peso settanta"))
        loop.ear!!.onSegmentResults(words("rpe sei"))
        loop.stop()
        loop.ear!!.onEndOfSegmentedSession()
        pass()
        assertEquals("peso settanta rpe sei" to null, ended)
    }

    @Test @Config(sdk = [31]) fun `the last words count even if the service never confirms them`() {
        begin()
        phone.triggerOnPartialResults(words("due uova"))
        loop.stop()
        pass(2900)
        assertNull(ended)
        pass(200)
        assertEquals("due uova" to null, ended)
    }

    @Test @Config(sdk = [31]) fun `a forgotten microphone closes by itself`() {
        begin()
        phone.triggerOnResults(words("un caffè"))
        pass(119_000)
        assertNull(ended)
        pass(5_000)
        assertEquals("un caffè" to null, ended)
    }

    @Test @Config(sdk = [31]) fun `a service that keeps failing is given up, with a reason`() {
        begin()
        repeat(5) {
            phone.triggerOnError(SpeechRecognizer.ERROR_CLIENT)
            pass(2000)
        }
        assertEquals("" to SpeechLoop.Problem.FAILED, ended)
    }

    @Test @Config(sdk = [31]) fun `a refused microphone is reported at once`() {
        begin()
        phone.triggerOnError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
        assertEquals("" to SpeechLoop.Problem.MICROPHONE, ended)
    }
}
