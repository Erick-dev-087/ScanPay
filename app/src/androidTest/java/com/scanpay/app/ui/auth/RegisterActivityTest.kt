package com.scanpay.app.ui.auth

import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.material.textfield.TextInputLayout
import com.google.android.material.textfield.TextInputEditText
import com.scanpay.app.R
import com.scanpay.app.utils.Constants
import org.junit.Assert.*
import org.junit.Test

class RegisterActivityTest {
    @Test fun submittingEmptyCustomerFormFocusesMissingNameAndShowsError() {
        ActivityScenario.launch(RegisterActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.findViewById<android.view.View>(R.id.btn_register).performClick()
                assertEquals("Name is required", activity.findViewById<TextInputLayout>(R.id.til_name).error.toString())
                assertTrue(activity.findViewById<TextInputEditText>(R.id.et_name).hasFocus())
                assertTrue(activity.findViewById<android.view.View>(R.id.btn_register).isEnabled)
            }
        }
    }

    @Test fun mismatchedMerchantPasswordsShowAnActionableError() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(context, RegisterActivity::class.java)
            .putExtra("SELECTED_USER_TYPE", Constants.USER_TYPE_MERCHANT)
        ActivityScenario.launch<RegisterActivity>(intent).use { scenario ->
            scenario.onActivity { activity ->
                mapOf(R.id.et_name to "Test Merchant", R.id.et_business_name to "Test Shop",
                    R.id.et_short_code to "123456", R.id.et_email to "merchant@example.test",
                    R.id.et_phone to "0712345678", R.id.et_password to "password123",
                    R.id.et_confirm_password to "different123").forEach { (id, value) ->
                    activity.findViewById<TextInputEditText>(id).setText(value)
                }
                activity.findViewById<android.view.View>(R.id.btn_register).performClick()
                assertEquals("Passwords do not match", activity.findViewById<TextInputLayout>(R.id.til_confirm_password).error.toString())
                assertTrue(activity.findViewById<TextInputEditText>(R.id.et_confirm_password).hasFocus())
            }
        }
    }
}
