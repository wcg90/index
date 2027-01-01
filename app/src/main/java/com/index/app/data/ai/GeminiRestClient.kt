package com.index.app.data.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

data class GeminiHttpResponse(
    val statusCode: Int,
    val body: String,
)

sealed class GeminiJsonResult {
    data class Success(val json: JSONObject) : GeminiJsonResult()
    data class Error(val message: String, val statusCode: Int? = null) : GeminiJsonResult()
}

/**
 * Minimal stateless REST client for the Gemini Interactions API (`POST /v1/interactions`)
 * using `HttpURLConnection` with zero extra Gradle dependencies. Supports text and inline
 * multimodal image inputs with strict JSON Schema output formatting.
 */
class GeminiRestClient(
    val endpointUrl: String = DEFAULT_ENDPOINT,
    val model: String = DEFAULT_MODEL,
    private val transport: suspend (url: String, headers: Map<String, String>, body: String, readTimeoutMs: Int) -> GeminiHttpResponse? =
        ::defaultTransport,
) {
    fun buildRequestHeaders(apiKey: String): Map<String, String> = mapOf(
        "Content-Type" to "application/json",
        "x-goog-api-key" to apiKey,
        "Api-Revision" to API_REVISION,
    )

    fun buildRequestJsonWithSchema(
        systemInstruction: String,
        userInput: String,
        schema: JSONObject,
        modelOverride: String = model,
        thinkingLevel: String = DEFAULT_THINKING_LEVEL,
    ): JSONObject = JSONObject().apply {
        put("model", modelOverride)
        put("system_instruction", systemInstruction)
        put("input", userInput)
        put("store", false)
        put(
            "generation_config",
            JSONObject().apply {
                put("thinking_level", thinkingLevel)
            },
        )
        put(
            "response_format",
            JSONObject().apply {
                put("type", "text")
                put("mime_type", "application/json")
                put("schema", schema)
            },
        )
    }

    fun buildMultimodalRequestJson(
        systemInstruction: String,
        userText: String,
        imageBase64: String,
        imageMimeType: String,
        schema: JSONObject,
        modelOverride: String = model,
        thinkingLevel: String = DEFAULT_THINKING_LEVEL,
    ): JSONObject = JSONObject().apply {
        put("model", modelOverride)
        put("system_instruction", systemInstruction)
        put(
            "input",
            JSONArray()
                .put(
                    JSONObject()
                        .put("type", "text")
                        .put("text", userText),
                )
                .put(
                    JSONObject()
                        .put("type", "image")
                        .put("data", imageBase64)
                        .put("mime_type", imageMimeType),
                ),
        )
        put("store", false)
        put(
            "generation_config",
            JSONObject().apply {
                put("thinking_level", thinkingLevel)
            },
        )
        put(
            "response_format",
            JSONObject().apply {
                put("type", "text")
                put("mime_type", "application/json")
                put("schema", schema)
            },
        )
    }

    fun extractOutputJson(rawResponse: String): JSONObject? = runCatching {
        val root = JSONObject(rawResponse)
        val steps = root.optJSONArray("steps") ?: return@runCatching null
        if (steps.length() == 0) return@runCatching null

        var endIdx = -1
        for (i in steps.length() - 1 downTo 0) {
            val step = steps.optJSONObject(i) ?: continue
            if (step.optString("type") == "model_output") {
                endIdx = i
                break
            }
        }
        if (endIdx < 0) return@runCatching null

        var startIdx = endIdx
        while (startIdx > 0) {
            val prev = steps.optJSONObject(startIdx - 1) ?: break
            if (prev.optString("type") != "model_output") break
            startIdx -= 1
        }

        val combined = buildString {
            for (i in startIdx..endIdx) {
                val content = steps.optJSONObject(i)?.optJSONArray("content") ?: continue
                for (j in 0 until content.length()) {
                    val item = content.optJSONObject(j) ?: continue
                    val type = item.optString("type", "")
                    if (type == "text" || (type.isEmpty() && item.has("text"))) {
                        append(item.optString("text", ""))
                    }
                }
            }
        }.trim()

        if (combined.isEmpty()) return@runCatching null
        JSONObject(stripMarkdownCodeFence(combined))
    }.getOrNull()

    suspend fun generateStructuredJsonResult(
        apiKey: String,
        systemInstruction: String,
        userInput: String,
        schema: JSONObject,
        modelOverride: String = model,
        thinkingLevel: String = DEFAULT_THINKING_LEVEL,
    ): GeminiJsonResult {
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isEmpty()) {
            return GeminiJsonResult.Error("Add a Gemini API key in Settings first.")
        }
        val headers = buildRequestHeaders(trimmedKey)
        val body = buildRequestJsonWithSchema(
            systemInstruction = systemInstruction,
            userInput = userInput,
            schema = schema,
            modelOverride = modelOverride,
            thinkingLevel = thinkingLevel,
        ).toString()
        val response = runCatching {
            transport(endpointUrl, headers, body, TEXT_READ_TIMEOUT_MS)
        }.getOrNull() ?: return GeminiJsonResult.Error("Network error or timeout talking to Gemini.")
        return mapHttpResponse(response)
    }

    suspend fun generateStructuredJson(
        apiKey: String,
        systemInstruction: String,
        userInput: String,
        schema: JSONObject,
        modelOverride: String = model,
        thinkingLevel: String = DEFAULT_THINKING_LEVEL,
    ): JSONObject? = (
        generateStructuredJsonResult(
            apiKey = apiKey,
            systemInstruction = systemInstruction,
            userInput = userInput,
            schema = schema,
            modelOverride = modelOverride,
            thinkingLevel = thinkingLevel,
        ) as? GeminiJsonResult.Success
        )?.json

    suspend fun generateStructuredJsonWithImageResult(
        apiKey: String,
        systemInstruction: String,
        userText: String,
        imageBase64: String,
        imageMimeType: String,
        schema: JSONObject,
        modelOverride: String = model,
        thinkingLevel: String = DEFAULT_THINKING_LEVEL,
    ): GeminiJsonResult {
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isEmpty()) {
            return GeminiJsonResult.Error("Add a Gemini API key in Settings first.")
        }
        val headers = buildRequestHeaders(trimmedKey)
        val body = buildMultimodalRequestJson(
            systemInstruction = systemInstruction,
            userText = userText,
            imageBase64 = imageBase64,
            imageMimeType = imageMimeType,
            schema = schema,
            modelOverride = modelOverride,
            thinkingLevel = thinkingLevel,
        ).toString()
        val response = runCatching {
            transport(endpointUrl, headers, body, IMAGE_READ_TIMEOUT_MS)
        }.getOrNull() ?: return GeminiJsonResult.Error("Network error or timeout analyzing image with Gemini.")
        return mapHttpResponse(response)
    }

    suspend fun generateStructuredJsonWithImage(
        apiKey: String,
        systemInstruction: String,
        userText: String,
        imageBase64: String,
        imageMimeType: String,
        schema: JSONObject,
        modelOverride: String = model,
        thinkingLevel: String = DEFAULT_THINKING_LEVEL,
    ): JSONObject? = (
        generateStructuredJsonWithImageResult(
            apiKey = apiKey,
            systemInstruction = systemInstruction,
            userText = userText,
            imageBase64 = imageBase64,
            imageMimeType = imageMimeType,
            schema = schema,
            modelOverride = modelOverride,
            thinkingLevel = thinkingLevel,
        ) as? GeminiJsonResult.Success
        )?.json

    private fun mapHttpResponse(response: GeminiHttpResponse): GeminiJsonResult {
        if (response.statusCode !in 200..299) {
            return GeminiJsonResult.Error(
                message = mapHttpStatusToMessage(response.statusCode),
                statusCode = response.statusCode,
            )
        }
        val parsed = extractOutputJson(response.body)
            ?: return GeminiJsonResult.Error("Gemini returned an unreadable response. Try again.")
        return GeminiJsonResult.Success(parsed)
    }

    private fun stripMarkdownCodeFence(raw: String): String {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("```")) return trimmed
        val firstNewline = trimmed.indexOf('\n')
        if (firstNewline < 0) return trimmed
        val lastFence = trimmed.lastIndexOf("```")
        if (lastFence <= firstNewline) return trimmed
        return trimmed.substring(firstNewline + 1, lastFence).trim()
    }

    companion object {
        const val DEFAULT_ENDPOINT = "https://generativelanguage.googleapis.com/v1/interactions"
        const val DEFAULT_MODEL = "gemini-3.5-flash-lite"
        const val DEFAULT_THINKING_LEVEL = "minimal"
        const val API_REVISION = "2026-05-20"
        const val CONNECT_TIMEOUT_MS = 10_000
        const val TEXT_READ_TIMEOUT_MS = 30_000
        const val IMAGE_READ_TIMEOUT_MS = 45_000

        fun mapHttpStatusToMessage(statusCode: Int): String = when (statusCode) {
            401, 403 -> "Invalid Gemini API key. Double-check your key in Settings."
            404 -> "Selected Gemini model is unavailable. Try switching models in Settings."
            429 -> "Rate limit reached — try again shortly or switch to 3.5 Flash-Lite."
            in 500..599 -> "Gemini is temporarily unavailable (HTTP $statusCode). Try again shortly."
            else -> "Gemini request failed (HTTP $statusCode)."
        }

        private suspend fun defaultTransport(
            url: String,
            headers: Map<String, String>,
            body: String,
            readTimeoutMs: Int,
        ): GeminiHttpResponse? = withContext(Dispatchers.IO) {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = readTimeoutMs
                    doOutput = true
                    useCaches = false
                    headers.forEach { (key, value) -> setRequestProperty(key, value) }
                }
                connection.outputStream.use { out ->
                    out.write(body.toByteArray(Charsets.UTF_8))
                }
                val code = connection.responseCode
                if (code in 200..299) {
                    val responseBody = connection.inputStream.use { stream ->
                        BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
                    }
                    GeminiHttpResponse(code, responseBody)
                } else {
                    // Drain error stream quietly without logging headers, body, or credentials.
                    runCatching { connection.errorStream?.close() }
                    GeminiHttpResponse(code, "")
                }
            } catch (_: Throwable) {
                null
            } finally {
                connection?.disconnect()
            }
        }
    }
}
