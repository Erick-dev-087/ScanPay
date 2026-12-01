package com.scanpay.server.routes

import com.scanpay.server.db.AstraCassandraClient
import com.scanpay.server.module
import com.scanpay.server.repository.UserRepository
import com.scanpay.server.repository.VendorRepository
import io.ktor.client.request.*
import io.ktor.client.statement.bodyAsText
import io.ktor.http.*
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import java.util.UUID

/** Explicit integration mode: unique account fixtures only, removed in finally. No payments. */
@EnabledIfEnvironmentVariable(named = "SCANPAY_INTEGRATION_TESTS", matches = "true")
class AuthRegistrationIntegrationTest {
    @Test fun customersTillMerchantsAndPaybillMerchantsCanRegisterAndLogin() = testApplication {
        application { module() }
        val suffix = UUID.randomUUID().toString()
        val password = UUID.randomUUID().toString()
        val customerEmail = "verify-customer-$suffix@example.test"
        val tillEmail = "verify-till-$suffix@example.test"
        val paybillEmail = "verify-paybill-$suffix@example.test"
        val accounts = listOf(customerEmail to "customer", tillEmail to "vendor", paybillEmail to "vendor")
        try {
            for ((email, role) in accounts) {
                val merchant = role == "vendor"
                val paybill = email == paybillEmail
                val request = buildJsonObject {
                    put("name", "ScanPay verification")
                    put("email", email)
                    put("password", password)
                    put(if (merchant) "phone" else "phone_number", "254712345678")
                    if (merchant) {
                        put("business_name", "ScanPay verification")
                        put("business_shortcode", "174379")
                        put("shortcode_type", if (paybill) "PAYBILL" else "TILL")
                        if (paybill) put("paybill_account_number", "TEST-ACCOUNT")
                    }
                }
                val response = client.post("/api/auth/register/${if (merchant) "vendor" else "user"}") {
                    contentType(ContentType.Application.Json)
                    setBody(request.toString())
                }
                assertEquals(HttpStatusCode.Created, response.status)
                val auth = Json.parseToJsonElement(response.bodyAsText()).jsonObject
                assertFalse(auth.getValue("access_token").jsonPrimitive.content.isBlank())
                assertEquals(role, auth.getValue("user_type").jsonPrimitive.content)
                val id = auth.getValue(if (merchant) "vendor" else "user").jsonObject.getValue("id").jsonPrimitive.long
                val savedId = if (merchant) VendorRepository.findByEmail(email)?.id else UserRepository.findByEmail(email)?.id
                assertEquals(id, savedId)
                val login = client.post("/api/auth/login") {
                    contentType(ContentType.Application.Json)
                    setBody(buildJsonObject { put("email", email); put("password", password) }.toString())
                }
                assertEquals(HttpStatusCode.OK, login.status)
                assertEquals(role, Json.parseToJsonElement(login.bodyAsText()).jsonObject.getValue("user_type").jsonPrimitive.content)
                val duplicate = client.post("/api/auth/register/${if (merchant) "vendor" else "user"}") {
                    contentType(ContentType.Application.Json)
                    setBody(request.toString())
                }
                assertEquals(HttpStatusCode.Conflict, duplicate.status)
            }
        } finally {
            val cleanup = accounts.map { (email, role) ->
                runCatching {
                    val merchant = role == "vendor"
                    val id = if (merchant) VendorRepository.findByEmail(email)?.id else UserRepository.findByEmail(email)?.id
                    if (id != null) {
                        check(AstraCassandraClient.deleteOne(if (merchant) "vendors" else "users", id))
                        AstraCassandraClient.releaseEmailClaim(email, id)
                        val remaining = if (merchant) VendorRepository.findByEmail(email)?.id else UserRepository.findByEmail(email)?.id
                        check(remaining == null) { "Verification account cleanup failed" }
                    }
                }
            }
            cleanup.forEach { it.getOrThrow() }
        }
    }
}
