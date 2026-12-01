package com.scanpay.server.db

import com.scanpay.server.config.AppConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.*
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class DatabaseUnavailable(message: String = "Database unavailable") : RuntimeException(message)

object AstraCassandraClient {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val dataApi by lazy { AstraDataApiClient(httpClient, AppConfig.dataApiUrl, AppConfig.token) }
    private val revokedTokens = ConcurrentHashMap.newKeySet<String>()
    private val claimedEmails = ConcurrentHashMap<String, Long>()

    fun connect(migrate: Boolean = true) {
        // Data API requests connect on demand; this does not validate connectivity or migrate CQL tables.
    }

    fun close() {
        // Cleanup if needed
    }

    suspend fun ping(): Boolean = withContext(Dispatchers.IO) {
        if (AppConfig.dataApiUrl.isBlank() || AppConfig.token.isBlank()) return@withContext false
        try {
            val response = executeCommand("transactions", buildJsonObject {
                putJsonObject("find") {
                    putJsonObject("options") { put("limit", 1) }
                }
            }.toString())
            response["data"]?.jsonObject?.get("documents") is JsonArray
        } catch (_: Exception) {
            false
        }
    }

    fun isRevoked(jti: String): Boolean = revokedTokens.contains(jti)

    suspend fun revoke(jti: String) {
        revokedTokens.add(jti)
    }

    suspend fun claimEmail(email: String, role: String, id: Long): Boolean {
        val normalized = email.lowercase().trim()
        val existing = findOne("users", buildJsonObject { put("email", normalized) })
            ?: findOne("vendors", buildJsonObject { put("email", normalized) })
        if (existing != null) return false
        val prev = claimedEmails.putIfAbsent(normalized, id)
        return prev == null || prev == id
    }

    suspend fun history(owner: String, id: Long, since: Instant, limit: Int = Int.MAX_VALUE): List<JsonObject> = withContext(Dispatchers.IO) {
        val filterKey = if (owner == "user") "user_id" else "vendor_id"
        val allTx = findMany("transactions", buildJsonObject { put(filterKey, id) }, limit = 1000)
        allTx.filter { doc ->
            val initiatedAt = doc["initiated_at"]?.jsonPrimitive?.content ?: ""
            runCatching { Instant.parse(initiatedAt) }.getOrNull()?.let { it >= since } ?: true
        }.sortedByDescending { doc ->
            doc["initiated_at"]?.jsonPrimitive?.content ?: ""
        }.take(limit)
    }

    suspend fun linkCheckout(transactionId: Long, checkoutId: String) {
        updateOne("transactions", buildJsonObject { put("id", transactionId) }, buildJsonObject { put("checkout_request_id", checkoutId) })
    }

    suspend fun transition(id: Long, expectedStatus: String, update: JsonObject): Boolean = withContext(Dispatchers.IO) {
        // Match and update in the same database command so competing callbacks cannot both win.
        updateOne("transactions", buildJsonObject { put("id", id); put("status", expectedStatus) }, update)
    }

    suspend fun deleteOne(collection: String, id: Long): Boolean =
        deleteOne(collection, buildJsonObject { put("id", id) })

    suspend fun insertOne(collection: String, document: JsonObject): Boolean = withContext(Dispatchers.IO) {
        val bodyJson = buildJsonObject {
            putJsonObject("insertOne") {
                put("document", document)
            }
        }.toString()

        val response = executeCommand(collection, bodyJson)
        val ids = response["status"]?.jsonObject?.get("insertedIds") as? JsonArray
        if (ids.isNullOrEmpty()) throw DatabaseUnavailable("Astra did not confirm the saved document")
        true
    }

    suspend fun findOne(collection: String, filter: JsonObject): JsonObject? = withContext(Dispatchers.IO) {
        val bodyJson = buildJsonObject {
            putJsonObject("findOne") {
                put("filter", filter)
            }
        }.toString()

        val data = executeCommand(collection, bodyJson)["data"] as? JsonObject
            ?: throw DatabaseUnavailable("Astra returned no query data")
        val doc = data["document"] ?: throw DatabaseUnavailable("Astra returned no document result")
        if (doc == JsonNull) null else doc.jsonObject
    }

    suspend fun findMany(collection: String, filter: JsonObject = buildJsonObject {}, limit: Int = 100): List<JsonObject> = withContext(Dispatchers.IO) {
        val bodyJson = buildJsonObject {
            putJsonObject("find") {
                put("filter", filter)
                putJsonObject("options") {
                    put("limit", limit)
                }
            }
        }.toString()

        val docs = executeCommand(collection, bodyJson)["data"]?.jsonObject?.get("documents") as? JsonArray
            ?: throw DatabaseUnavailable("Astra returned no query results")
        docs.map { it.jsonObject }
    }

    suspend fun updateOne(collection: String, filter: JsonObject, update: JsonObject): Boolean = withContext(Dispatchers.IO) {
        val bodyJson = buildJsonObject {
            putJsonObject("updateOne") {
                put("filter", filter)
                putJsonObject("update") {
                    // Serialized models include Astra's immutable document identifier.
                    put("\$set", JsonObject(update.filterKeys { it != "_id" }))
                }
            }
        }.toString()

        val status = executeCommand(collection, bodyJson)["status"]?.jsonObject
            ?: throw DatabaseUnavailable("Astra did not confirm the update")
        (status["matchedCount"]?.jsonPrimitive?.intOrNull
            ?: throw DatabaseUnavailable("Astra did not return an update count")) > 0
    }

    suspend fun deleteOne(collection: String, filter: JsonObject): Boolean = withContext(Dispatchers.IO) {
        val bodyJson = buildJsonObject {
            putJsonObject("deleteOne") {
                put("filter", filter)
            }
        }.toString()

        val status = executeCommand(collection, bodyJson)["status"]?.jsonObject
            ?: throw DatabaseUnavailable("Astra did not confirm the deletion")
        (status["deletedCount"]?.jsonPrimitive?.intOrNull
            ?: throw DatabaseUnavailable("Astra did not return a deletion count")) > 0
    }

    fun releaseEmailClaim(email: String, id: Long) {
        claimedEmails.remove(email.lowercase().trim(), id)
    }

    private fun executeCommand(collection: String, payload: String): JsonObject =
        dataApi.execute(collection, payload)
}
