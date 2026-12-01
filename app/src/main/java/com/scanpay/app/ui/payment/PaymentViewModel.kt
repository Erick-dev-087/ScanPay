package com.scanpay.app.ui.payment

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.scanpay.app.ScanPayApplication
import com.scanpay.app.data.api.ApiClient
import com.scanpay.app.data.api.ApiRequestException
import com.scanpay.app.data.api.awaitBody
import com.scanpay.app.data.request.PaymentRequest
import com.scanpay.app.data.response.PaymentStatusResponse
import com.scanpay.app.utils.PaymentAttempt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class PaymentStage(val label: String) {
    READY("Confirm payment"),
    SENDING("Requesting an M-Pesa prompt…"),
    WAITING("Waiting for M-Pesa"),
    CHECKING("Checking payment status…"),
    UNAVAILABLE("Payment unavailable"),
    UNCERTAIN("We’re still checking your payment"),
    NOT_RECORDED("Payment request wasn’t found"),
    FAILED("Payment failed"),
    CANCELLED("Payment cancelled"),
    PAID("Paid");

    val isFinal get() = this in setOf(FAILED, CANCELLED, PAID)
}

fun paymentStage(status: String, receipt: String?): PaymentStage = when (status.lowercase()) {
    "success" -> if (receipt.isNullOrBlank()) PaymentStage.UNCERTAIN else PaymentStage.PAID
    "failed" -> PaymentStage.FAILED
    "cancelled" -> PaymentStage.CANCELLED
    "initiating" -> PaymentStage.CHECKING
    "pending" -> PaymentStage.WAITING
    else -> PaymentStage.UNCERTAIN
}

data class PaymentUiState(
    val stage: PaymentStage = PaymentStage.READY,
    val details: PaymentStatusResponse? = null,
    val busy: Boolean = false,
    val attempt: PaymentAttempt? = null,
    val testPayment: Boolean = false,
    val message: String? = null
)

class PaymentViewModel(private val savedState: SavedStateHandle) : ViewModel() {
    private val session = ScanPayApplication.sessionManager
    private val owner = session.userId
    private var attempt: PaymentAttempt? = null
    private var transactionId: Long? = null
    private var initialized = false
    private var historyOnly = false
    private var job: Job? = null
    private val mutableState = MutableStateFlow(PaymentUiState())
    val state = mutableState.asStateFlow()

    fun open(historyId: Long?, initialAttempt: PaymentAttempt?, unavailable: Boolean) {
        if (initialized) return
        initialized = true
        attempt = initialAttempt
        transactionId = historyId ?: attempt?.transactionId ?: savedState["transactionId"]
        historyOnly = historyId != null
        when {
            transactionId != null || attempt != null -> checkStatus()
            unavailable -> show(PaymentStage.UNAVAILABLE)
        }
    }

    fun start(newAttempt: PaymentAttempt) {
        if (job?.isActive == true || historyOnly) return
        val saved = session.pendingPayment(owner, newAttempt.qrId)
        if (saved != null && saved.key != newAttempt.key) {
            attempt = saved
            transactionId = saved.transactionId
            checkStatus()
            return
        }
        if (!session.savePayment(owner, newAttempt)) {
            show(PaymentStage.UNAVAILABLE, message = "ScanPay couldn’t save your payment attempt. Try again.")
            return
        }
        attempt = newAttempt
        transactionId = null
        savedState.remove<Long>("transactionId")
        job = viewModelScope.launch {
            show(PaymentStage.SENDING, details = null, busy = true)
            try {
                val api = ApiClient.getService()
                val tx = api.initiatePayment(PaymentRequest(newAttempt.qrId, newAttempt.amount, newAttempt.phone), newAttempt.key)
                    .awaitBody()
                transactionId = tx.id
                savedState["transactionId"] = tx.id
                attempt = newAttempt.copy(transactionId = tx.id).also { session.savePayment(owner, it) }
                val result = PaymentStatusResponse(tx.status, tx.id, tx.mpesaReceipt, tx.amount,
                    tx.message.orEmpty(), tx.merchantName, tx.accountReference, tx.completedAt,
                    tx.checkoutRequestId?.startsWith("mock_") == true)
                if (applyStatus(result) in setOf(PaymentStage.WAITING, PaymentStage.CHECKING)) poll()
            } catch (error: CancellationException) {
                throw error
            } catch (error: ApiRequestException) {
                if (error.code == "payment_unavailable" || error.status in setOf(400, 401, 403, 404)) {
                    clearAttempt()
                    val message = if (error.status == 401) "Sign in again before starting a payment."
                        else "ScanPay couldn’t send an M-Pesa request. Check the payment details or ask the merchant."
                    show(PaymentStage.UNAVAILABLE, message = message)
                } else {
                    show(PaymentStage.UNCERTAIN)
                }
            } catch (_: Exception) {
                show(PaymentStage.UNCERTAIN)
            }
        }
    }

    fun checkStatus() {
        if (job?.isActive == true || (transactionId == null && attempt == null)) return
        job = viewModelScope.launch {
            show(PaymentStage.CHECKING, busy = true)
            poll()
        }
    }

    private suspend fun poll() {
        val api = ApiClient.getService()
        repeat(20) {
            try {
                val id = transactionId
                val status = if (id != null) api.checkPaymentStatus(id).awaitBody()
                    else api.checkPaymentAttempt(requireNotNull(attempt).key).awaitBody()
                transactionId = status.transactionId
                savedState["transactionId"] = status.transactionId
                val current = attempt
                if (current != null && current.transactionId == null) {
                    attempt = current.copy(transactionId = status.transactionId).also { session.savePayment(owner, it) }
                }
                if (applyStatus(status) !in setOf(PaymentStage.WAITING, PaymentStage.CHECKING)) return
            } catch (error: CancellationException) {
                throw error
            } catch (error: ApiRequestException) {
                val stage = if (transactionId == null && error.code == "payment_attempt_not_found")
                    PaymentStage.NOT_RECORDED else PaymentStage.UNCERTAIN
                show(stage, message = if (error.status == 401) "Sign in again to check this payment." else null)
                return
            } catch (_: Exception) {
                show(PaymentStage.UNCERTAIN)
                return
            }
            delay(3000)
        }
        show(PaymentStage.UNCERTAIN)
    }

    private fun applyStatus(details: PaymentStatusResponse): PaymentStage {
        val stage = paymentStage(details.status, details.mpesaReceipt)
        if (stage.isFinal) clearAttempt()
        show(stage, details, busy = stage in setOf(PaymentStage.WAITING, PaymentStage.CHECKING))
        return stage
    }

    private fun clearAttempt() {
        attempt?.let { session.clearPayment(owner, it) }
        attempt = null
    }

    private fun show(
        stage: PaymentStage,
        details: PaymentStatusResponse? = mutableState.value.details,
        busy: Boolean = false,
        message: String? = null
    ) {
        val test = details?.let { it.testPayment || it.mpesaReceipt?.startsWith("TEST-") == true } ?: false
        mutableState.value = PaymentUiState(stage, details, busy, attempt, test, message)
    }
}

