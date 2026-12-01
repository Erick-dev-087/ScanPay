package com.scanpay.app.ui.payment

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class PaymentStateTest {
    @Test fun onlySuccessWithAReceiptIsPaid() {
        assertEquals(PaymentStage.UNCERTAIN, paymentStage("success", " "))
        assertEquals(PaymentStage.PAID, paymentStage("success", "ABC123"))
        assertEquals(PaymentStage.CANCELLED, paymentStage("cancelled", null))
        assertEquals(PaymentStage.FAILED, paymentStage("failed", null))
    }

    @Test fun initiationAndUncertainStatesDoNotInventAResult() {
        assertEquals(PaymentStage.CHECKING, paymentStage("initiating", null))
        assertEquals(PaymentStage.WAITING, paymentStage("pending", null))
        assertEquals(PaymentStage.UNCERTAIN, paymentStage("unknown", null))
        assertFalse(paymentStage("unknown", null).isFinal)
    }
}
