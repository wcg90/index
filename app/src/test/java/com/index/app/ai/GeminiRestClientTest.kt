package com.index.app.ai

import com.index.app.data.ai.GeminiHttpResponse
import com.index.app.data.ai.GeminiJsonResult
import com.index.app.data.ai.GeminiRestClient
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class GeminiRestClientTest {

    @Test
    fun buildRequestHeadersIncludesApiRevisionAndKey() {
        val client = GeminiRestClient()
        val headers = client.buildRequestHeaders("AIzaTest123")
        assertEquals("application/json", headers["Content-Type"])
        assertEquals("AIzaTest123", headers["x-goog-api-key"])
        assertEquals(GeminiRestClient.API_REVISION, headers["Api-Revision"])
    }

    @Test
    fun buildMultimodalRequestUsesInlineImageArrayAndNoStore() {
        val client = GeminiRestClient()
        val schema = JSONObject().put("type", "object")
        val json = client.buildMultimodalRequestJson(
            systemInstruction = "Extract titles",
            userText = "Read this shelf",
            imageBase64 = "aGVsbG8=",
            imageMimeType = "image/jpeg",
            schema = schema,
            modelOverride = "gemini-3.5-flash-lite",
            thinkingLevel = "minimal",
        )
        assertEquals("gemini-3.5-flash-lite", json.getString("model"))
        assertEquals(false, json.getBoolean("store"))
        val input = json.getJSONArray("input")
        assertEquals(2, input.length())
        assertEquals("text", input.getJSONObject(0).getString("type"))
        assertEquals("Read this shelf", input.getJSONObject(0).getString("text"))
        assertEquals("image", input.getJSONObject(1).getString("type"))
        assertEquals("aGVsbG8=", input.getJSONObject(1).getString("data"))
        assertEquals("image/jpeg", input.getJSONObject(1).getString("mime_type"))
        assertEquals("application/json", json.getJSONObject("response_format").getString("mime_type"))
    }

    @Test
    fun extractOutputJsonHandlesMultipleStepsAndCodeFences() {
        val client = GeminiRestClient()
        val raw = """
            {
              "steps": [
                {"type": "reasoning", "content": [{"type": "text", "text": "thinking..."}]},
                {"type": "model_output", "content": [{"type": "text", "text": "```json\n{\"headline\":\"Hi\","}]},
                {"type": "model_output", "content": [{"type": "text", "text": "\"picks\":[]}\n```"}]}
              ]
            }
        """.trimIndent()
        val parsed = client.extractOutputJson(raw)
        assertNotNull(parsed)
        assertEquals("Hi", parsed!!.getString("headline"))
    }

    @Test
    fun extractOutputJsonReturnsNullForMalformedOutput() {
        val client = GeminiRestClient()
        assertNull(client.extractOutputJson("{\"steps\":[]}"))
        assertNull(client.extractOutputJson("not json"))
    }

    @Test
    fun mapsHttpErrorsWithoutLeakingPayload() = runTest {
        var lastStatus = 401
        val client = GeminiRestClient(
            transport = { _, _, _, _ -> GeminiHttpResponse(lastStatus, "secret error body") },
        )
        val r401 = client.generateStructuredJsonResult("key", "sys", "in", JSONObject())
        assertTrue(r401 is GeminiJsonResult.Error)
        assertTrue((r401 as GeminiJsonResult.Error).message.contains("Invalid Gemini API key"))

        lastStatus = 429
        val r429 = client.generateStructuredJsonResult("key", "sys", "in", JSONObject())
        assertTrue(r429 is GeminiJsonResult.Error)
        assertTrue((r429 as GeminiJsonResult.Error).message.contains("Rate limit"))

        lastStatus = 500
        val r500 = client.generateStructuredJsonResult("key", "sys", "in", JSONObject())
        assertTrue(r500 is GeminiJsonResult.Error)
        assertTrue((r500 as GeminiJsonResult.Error).message.contains("500"))
    }
}
