package com.scanpay.app.ui.payment

import android.content.Intent
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.scanpay.app.R
import com.scanpay.app.utils.Constants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckoutActivityTest {
    @Test fun fixedPaybillShowsItsAccountAndUnavailableAction() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(context, PaymentConfirmationActivity::class.java)
            .putExtra(Constants.EXTRA_QR_CODE_ID, Long.MAX_VALUE)
            .putExtra(Constants.EXTRA_VENDOR_NAME, "Test Shop")
            .putExtra(Constants.EXTRA_SHORTCODE, "123456")
            .putExtra(Constants.EXTRA_SHORTCODE_TYPE, "PAYBILL")
            .putExtra(Constants.EXTRA_REFERENCE, "ACCOUNT-1")
            .putExtra(Constants.EXTRA_AMOUNT, 100.0)
            .putExtra(Constants.EXTRA_IS_DYNAMIC, true)
            .putExtra(Constants.EXTRA_PAYMENT_UNAVAILABLE, true)
        ActivityScenario.launch<PaymentConfirmationActivity>(intent).use { scenario ->
            scenario.onActivity { activity ->
                fun text(id: Int) = activity.findViewById<TextView>(id).text.toString()
                assertEquals("Paybill account ACCOUNT-1", text(R.id.tv_reference))
                assertEquals("KES 100.00", text(R.id.tv_fixed_amount))
                assertEquals("Payment unavailable", text(R.id.tv_status_title))
                assertEquals(View.GONE, activity.findViewById<View>(R.id.til_amount).visibility)
                assertTrue(activity.findViewById<View>(R.id.btn_pay_now).isEnabled)
            }
        }
    }
}
