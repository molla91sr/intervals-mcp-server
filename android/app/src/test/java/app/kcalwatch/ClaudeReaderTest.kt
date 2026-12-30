package app.kcalwatch

import app.kcalwatch.core.Dictation
import app.kcalwatch.core.Effort
import app.kcalwatch.core.Macros
import app.kcalwatch.core.Measure
import app.kcalwatch.core.Moment
import app.kcalwatch.voice.ClaudeReader
import app.kcalwatch.voice.ReadingException
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import java.time.LocalTime
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The Messages API's answer around [json]. */
fun claudeSays(json: String, stop: String = "end_turn"): MockResponse = MockResponse()
    .setHeader("content-type", "application/json")
    .setBody(
        """{"id":"msg_1","type":"message","role":"assistant","model":"claude-opus-5-6","stop_reason":"$stop",
           "stop_sequence":null,"usage":{"input_tokens":1,"output_tokens":1},"content":[
           {"type":"thinking","thinking":"","signature":"x"},{"type":"text","text":${JsonPrimitive(json)}}]}""",
    )

fun claudeAt(server: MockWebServer) =
    ClaudeReader(AnthropicOkHttpClient.builder().apiKey("k").baseUrl(server.url("/").toString()).maxRetries(0).build())

const val ALL_IN_ONE = """{"voci":[
    {"alimento":"Gel","quantita":"2","kcal":200,"carboidrati":50,"proteine":0,"grassi":0,"momento":"attivita"},
    {"alimento":"Pasta","quantita":"100 g","kcal":353,"carboidrati":71,"proteine":13,"grassi":1.5,"momento":"giornata"}],
    "misure":[{"campo":"peso_kg","valore":70.4},{"campo":"sonno_ore","valore":7.5},{"campo":"stanchezza","valore":9}],
    "allenamenti":[{"quale":"bici","rpe":7,"sensazione":0},{"quale":"ultima","rpe":0,"sensazione":0}],
    "salute":"mal di gola","annulla_ultimo":false,"nota":"Pasta pesata cruda."}"""

class ClaudeReaderTest {
    private val server = MockWebServer()

    @Before fun start() = server.start()

    @After fun stop() = server.shutdown()

    private fun read(text: String): Dictation = runBlocking { claudeAt(server).read(text, LocalTime.of(13, 5)) }

    @Test fun `one dictation becomes meals, values and efforts`() {
        server.enqueue(claudeSays(ALL_IN_ONE))
        val said = read("due gel in bici, cento grammi di pasta, peso settanta e quattro")
        assertEquals(listOf(Moment.ACTIVITY, Moment.DAY), said.foods.map { it.moment })
        assertEquals(Macros(71.0, 13.0, 1.5), said.foods.last().macros)
        assertEquals(1, said.foods.map { it.batch }.distinct().size)
        // The tiredness of 9 is off the scale, and the second effort says nothing.
        assertEquals(mapOf(Measure.WEIGHT to 70.4, Measure.SLEEP to 7.5), said.measures)
        assertEquals(listOf(Effort(rpe = 7, kind = "bici")), said.efforts)
        assertEquals("mal di gola", said.health)
        assertEquals("Pasta pesata cruda.", said.note)

        val request = server.takeRequest()
        assertEquals("Bearer k", request.getHeader("Authorization"))
        assertTrue("server-side-fallback-2026-07-01" in request.getHeader("anthropic-beta").orEmpty())
        val body = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
        assertEquals("claude-opus-5-6", body["model"]!!.jsonPrimitive.content)
        assertEquals("default", body["fallbacks"]!!.jsonPrimitive.content)
        val output = body["output_config"]!!.jsonObject
        assertEquals("low", output["effort"]!!.jsonPrimitive.content)
        val format = output["format"]!!.jsonObject
        assertEquals("json_schema", format["type"]!!.jsonPrimitive.content)
        assertTrue("due gel" in body["messages"].toString())
        checkSchema(format["schema"]!!)
    }

    /** The API takes only closed objects with all their fields required, and no limits on numbers. */
    private fun checkSchema(node: JsonElement) {
        if (node is JsonArray) return node.forEach(::checkSchema)
        if (node !is JsonObject) return
        val properties = node["properties"] as? JsonObject
        if (properties != null) {
            assertEquals("false", node["additionalProperties"]!!.jsonPrimitive.content)
            assertEquals(properties.keys, node["required"]!!.jsonArray.map { it.jsonPrimitive.content }.toSet())
        }
        assertTrue(node.keys.none { it in setOf("minimum", "maximum", "nullable", "minLength") })
        node.values.forEach(::checkSchema)
    }

    @Test fun `an unfinished answer is not used`() {
        server.enqueue(claudeSays("""{"voci":[{"alim""", "schema_enforcement_failed"))
        assertThrows(ReadingException::class.java) { read("pasta") }
    }

    @Test fun `an absurd number is not saved`() {
        server.enqueue(claudeSays(ALL_IN_ONE.replace("\"kcal\":353", "\"kcal\":90000")))
        assertThrows(ReadingException::class.java) { read("pasta") }
    }

    @Test fun `the reason of a refusal reaches the person`() {
        fun error(type: String, message: String) = """{"type":"error","error":{"type":"$type","message":"$message"}}"""
        server.enqueue(MockResponse().setResponseCode(401).setBody(error("authentication_error", "bad key")))
        assertTrue("non è valida" in assertThrows(ReadingException::class.java) { read("x") }.message!!)
        server.enqueue(
            MockResponse().setResponseCode(400).setHeader("content-type", "application/json")
                .setBody(error("invalid_request_error", "credit too low")),
        )
        assertTrue("credit too low" in assertThrows(ReadingException::class.java) { read("x") }.message!!)
    }
}
