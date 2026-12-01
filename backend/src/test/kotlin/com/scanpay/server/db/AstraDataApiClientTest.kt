package com.scanpay.server.db

import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class AstraDataApiClientTest {
    private val insert = """{"insertOne":{"document":{"id":1,"name":"Test account"}}}"""

    @Test fun rejectedAccountWriteThrowsInsteadOfReportingSuccess() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(401).setBody("{}"))
            val client = AstraDataApiClient(OkHttpClient(), server.url("/api/json/v1/test").toString(), "test-token")
            assertThrows(DatabaseUnavailable::class.java) { client.execute("users", insert) }
        }
    }

    @Test fun errorsInSuccessfulHttpResponseAreDatabaseFailures() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"errors":[{"message":"collection missing"}]}"""))
            val client = AstraDataApiClient(OkHttpClient(), server.url("/").toString(), "test-token")
            assertThrows(DatabaseUnavailable::class.java) { client.execute("vendors", insert) }
        }
    }

    @Test fun failedWriteCannotBeReadFromMemory() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(503))
            server.enqueue(MockResponse().setBody("""{"data":{"document":null}}"""))
            val client = AstraDataApiClient(OkHttpClient(), server.url("/").toString(), "test-token")
            assertThrows(DatabaseUnavailable::class.java) { client.execute("users", insert) }
            assertEquals("null", client.execute("users", """{"findOne":{"filter":{"id":1}}}""")["data"]?.jsonObject?.get("document").toString())
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun successfulWriteRequiresARecognizedResponse() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"status":{"insertedIds":["1"]}}"""))
            server.enqueue(MockResponse().setBody("{}"))
            val client = AstraDataApiClient(OkHttpClient(), server.url("/").toString(), "test-token")
            assertNotNull(client.execute("users", insert)["status"])
            assertThrows(DatabaseUnavailable::class.java) { client.execute("users", insert) }
        }
    }
}
