package com.scanpay.server.routes

import com.scanpay.server.config.AppConfig
import com.scanpay.server.db.AstraCassandraClient
import com.scanpay.server.models.User
import com.scanpay.server.models.Vendor
import com.scanpay.server.module
import com.scanpay.server.repository.QRRepository
import com.scanpay.server.repository.TransactionRepository
import com.scanpay.server.repository.UserRepository
import com.scanpay.server.repository.VendorRepository
import com.scanpay.server.security.JwtService
import io.ktor.client.request.*
import io.ktor.client.statement.bodyAsText
import io.ktor.http.*
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import java.util.UUID

@EnabledIfEnvironmentVariable(named = "SCANPAY_INTEGRATION_TESTS", matches = "true")
@EnabledIfEnvironmentVariable(named = "PAYMENT_MODE", matches = "mock")
class PaymentMockFlowIntegrationTest {
    @Test fun fixedPaybillIsRecoverableAndDuplicateRequestsShareOneReceipt() = testApplication {
        check(AppConfig.paymentMode == "mock")
        application { module() }
        val key = UUID.randomUUID().toString()
        val user = User(name = "Payment test", email = "verify-payer-$key@example.test",
            phone_number = "254712345678", password_hash = "integration-fixture")
        val vendor = Vendor(name = "Payment test", email = "verify-paybill-$key@example.test", phone = "254712345679",
            business_shortcode = "174379", shortcode_type = "PAYBILL", paybill_account_number = "TEST-ACC",
            password_hash = "integration-fixture")
        val payerToken = JwtService.generateToken(user.id, "customer", user.email)
        val vendorToken = JwtService.generateToken(vendor.id, "vendor", vendor.email)

        try {
            assertTrue(UserRepository.save(user))
            assertTrue(VendorRepository.save(vendor))
            val created = client.post("/api/qr/generate") {
                bearerAuth(vendorToken)
                contentType(ContentType.Application.Json)
                setBody("""{"qr_type":"DYNAMIC","amount":100}""")
            }
            assertEquals(HttpStatusCode.Created, created.status)
            val saved = Json.parseToJsonElement(created.bodyAsText()).jsonObject
            val qrId = saved.getValue("qr_code").jsonObject.getValue("id").jsonPrimitive.long
            val image = saved.getValue("payload").jsonPrimitive.content
            val scanned = client.post("/api/qr/scan") {
                bearerAuth(payerToken)
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject { put("payload", image) }.toString())
            }
            assertEquals(HttpStatusCode.OK, scanned.status)
            val scan = Json.parseToJsonElement(scanned.bodyAsText()).jsonObject
            assertEquals("TEST-ACC", scan.getValue("account_reference").jsonPrimitive.content)
            assertEquals(100.0, scan.getValue("amount").jsonPrimitive.double)
            val listed = client.get("/api/merchant/qr") { bearerAuth(vendorToken) }
            assertEquals(100.0, Json.parseToJsonElement(listed.bodyAsText()).jsonArray.single()
                .jsonObject.getValue("amount").jsonPrimitive.double)

            val missing = client.get("/api/payment/attempt/$key") { bearerAuth(payerToken) }
            assertEquals(HttpStatusCode.NotFound, missing.status)
            assertTrue(missing.bodyAsText().contains("payment_attempt_not_found"))
            val attempts = coroutineScope {
                List(2) { async {
                    client.post("/api/payment/initiate") {
                        bearerAuth(payerToken)
                        header("Idempotency-Key", key)
                        contentType(ContentType.Application.Json)
                        setBody("""{"qr_code_id":$qrId,"amount":100}""")
                    }
                } }.awaitAll()
            }
            assertEquals(setOf(HttpStatusCode.Created, HttpStatusCode.OK), attempts.map { it.status }.toSet())
            val ids = attempts.map { Json.parseToJsonElement(it.bodyAsText()).jsonObject.getValue("id").jsonPrimitive.long }
            assertEquals(ids.first(), ids.last())
            assertEquals(1, TransactionRepository.findByUserId(user.id).size)

            val recovered = client.get("/api/payment/attempt/$key") { bearerAuth(payerToken) }
            assertEquals(HttpStatusCode.OK, recovered.status)
            val pending = Json.parseToJsonElement(recovered.bodyAsText()).jsonObject
            assertEquals("pending", pending.getValue("status").jsonPrimitive.content)
            assertTrue(pending.getValue("test_payment").jsonPrimitive.boolean)

            val transactionId = ids.first()
            val completed = client.post("/api/payment/simulate_callback") {
                bearerAuth(payerToken)
                contentType(ContentType.Application.Json)
                setBody("""{"transaction_id":"$transactionId"}""")
            }
            assertEquals(HttpStatusCode.OK, completed.status)
            val customerStatus = client.get("/api/payment/attempt/$key") { bearerAuth(payerToken) }
            val merchantStatus = client.get("/api/payment/$transactionId/status") { bearerAuth(vendorToken) }
            assertEquals(HttpStatusCode.OK, customerStatus.status)
            assertEquals(HttpStatusCode.OK, merchantStatus.status)
            val receipt = Json.parseToJsonElement(customerStatus.bodyAsText()).jsonObject
            assertEquals(receipt, Json.parseToJsonElement(merchantStatus.bodyAsText()).jsonObject)
            assertEquals("TEST-$transactionId", receipt.getValue("mpesa_receipt").jsonPrimitive.content)
            assertTrue(receipt.getValue("completed_at").jsonPrimitive.content.isNotBlank())
        } finally {
            val cleanup = listOf<suspend () -> Unit>(
                {
                    TransactionRepository.findByUserId(user.id).forEach {
                        check(AstraCassandraClient.deleteOne("transactions", it.id))
                    }
                    check(TransactionRepository.findAttempt(user.id, key) == null)
                },
                {
                    QRRepository.findByVendorId(vendor.id).forEach {
                        check(AstraCassandraClient.deleteOne("qr_codes", it.id))
                    }
                    check(QRRepository.findByVendorId(vendor.id).isEmpty())
                },
                { AstraCassandraClient.deleteOne("users", user.id) },
                { AstraCassandraClient.deleteOne("vendors", vendor.id) }
            )
            cleanup.map { runCatching { it() } }.forEach { it.getOrThrow() }
        }
    }
}
