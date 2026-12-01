package com.scanpay.server.db

import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

/** A failed database operation must never become an in-memory success. */
internal class AstraDataApiClient(
    private val http: OkHttpClient,
    private val baseUrl: String,
    private val token: String
) {
    fun execute(collection: String, payload: String): JsonObject {
        try {
            val request = Request.Builder().url("${baseUrl.trimEnd('/')}/$collection")
                .header("Token", token)
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType())).build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw DatabaseUnavailable("Astra rejected the request (HTTP ${response.code})")
                val root = Json.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
                val errors = root["errors"]
                if (errors != null && errors != JsonNull && errors.jsonArray.isNotEmpty()) {
                    val code = errors.jsonArray.first().jsonObject["errorCode"]?.jsonPrimitive?.content
                        ?.takeIf { it.matches(Regex("[A-Z0-9_]+")) }
                    throw DatabaseUnavailable("Astra could not complete the database operation${code?.let { " ($it)" }.orEmpty()}")
                }
                if (root["data"] !is JsonObject && root["status"] !is JsonObject)
                    throw DatabaseUnavailable("Astra returned an invalid response")
                return root
            }
        } catch (error: DatabaseUnavailable) {
            throw error
        } catch (_: Exception) {
            // Do not log request bodies or provider errors containing account data or credentials.
            throw DatabaseUnavailable("Astra request failed")
        }
    }
}
