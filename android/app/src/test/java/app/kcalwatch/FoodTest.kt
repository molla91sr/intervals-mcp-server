package app.kcalwatch

import app.kcalwatch.core.Moment
import app.kcalwatch.food.FoodEstimator
import app.kcalwatch.food.FoodException
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import java.time.LocalTime
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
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

class FoodTest {
    private val server = MockWebServer()

    @Before fun start() = server.start()

    @After fun stop() = server.shutdown()

    private fun answer(json: String, stop: String = "end_turn") = MockResponse()
        .setHeader("content-type", "application/json")
        .setBody(
            """{"id":"msg_1","type":"message","role":"assistant","model":"claude-opus-5-6","stop_reason":"$stop",
               "stop_sequence":null,"usage":{"input_tokens":1,"output_tokens":1},"content":[
               {"type":"thinking","thinking":"","signature":"x"},{"type":"text","text":${JsonPrimitive(json)}}]}""",
        )

    private fun estimate(text: String) = runBlocking {
        val client = AnthropicOkHttpClient.builder().apiKey("k").baseUrl(server.url("/").toString()).maxRetries(0).build()
        FoodEstimator(client).estimate(text, LocalTime.of(13, 5))
    }

    @Test fun `a dictation becomes entries of both kinds`() {
        server.enqueue(
            answer(
                """{"voci":[{"alimento":"Gel","quantita":"2","kcal":200,"momento":"attivita"},
                   {"alimento":"Pasta","quantita":"100 g","kcal":350,"momento":"giornata"}],"nota":"Pasta pesata cruda."}""",
            ),
        )
        val estimate = estimate("due gel in bici e cento grammi di pasta")
        assertEquals(listOf(Moment.ACTIVITY, Moment.DAY), estimate.entries.map { it.moment })
        assertEquals(550, estimate.entries.sumOf { it.kcal })
        assertEquals(1, estimate.entries.map { it.batch }.distinct().size)
        assertEquals("Pasta pesata cruda.", estimate.note)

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
        val schema = format["schema"]!!.jsonObject
        assertEquals("false", schema["additionalProperties"]!!.jsonPrimitive.content)
        assertEquals(listOf("voci", "nota"), schema["required"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertTrue("due gel" in body["messages"].toString())
    }

    @Test fun `an unfinished answer is not used`() {
        server.enqueue(answer("""{"voci":[{"alim""", "schema_enforcement_failed"))
        assertThrows(FoodException::class.java) { estimate("pasta") }
    }

    @Test fun `an absurd number is not saved`() {
        server.enqueue(answer("""{"voci":[{"alimento":"Mela","quantita":"1","kcal":90000,"momento":"giornata"}],"nota":""}"""))
        assertThrows(FoodException::class.java) { estimate("mela") }
    }

    @Test fun `the reason of a refusal reaches the person`() {
        fun error(type: String, message: String) = """{"type":"error","error":{"type":"$type","message":"$message"}}"""
        server.enqueue(MockResponse().setResponseCode(401).setBody(error("authentication_error", "bad key")))
        assertTrue("non è valida" in assertThrows(FoodException::class.java) { estimate("x") }.message!!)
        server.enqueue(
            MockResponse().setResponseCode(400).setHeader("content-type", "application/json")
                .setBody(error("invalid_request_error", "credit too low")),
        )
        assertTrue("credit too low" in assertThrows(FoodException::class.java) { estimate("x") }.message!!)
    }
}
