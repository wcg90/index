package com.index.app.data.remote

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

object HttpClientFactory {
    val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    val json: Json by lazy {
        Json {
            ignoreUnknownKeys = true
            isLenient = true
            explicitNulls = false
        }
    }
}

internal fun JsonElement?.objOrNull(): JsonObject? = this as? JsonObject

internal fun JsonElement?.arrOrNull(): JsonArray? = this as? JsonArray

internal fun JsonElement?.strOrNull(): String? = (this as? JsonPrimitive)?.contentOrNull

internal fun JsonElement?.intOrNullSafe(): Int? = (this as? JsonPrimitive)?.intOrNull

internal fun JsonElement?.doubleOrNullSafe(): Double? = (this as? JsonPrimitive)?.doubleOrNull

internal fun JsonElement?.boolOrNullSafe(): Boolean? = (this as? JsonPrimitive)?.booleanOrNull
