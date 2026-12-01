package com.scanpay.app.ui.auth

import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputLayout
import org.json.JSONObject
import com.scanpay.app.R
import com.scanpay.app.ScanPayApplication
import com.scanpay.app.data.api.ApiClient
import com.scanpay.app.data.request.CustomerRegisterRequest
import com.scanpay.app.data.request.MerchantRegisterRequest
import com.scanpay.app.data.response.AuthResponse
import com.scanpay.app.data.response.VendorAuthResponse
import com.scanpay.app.databinding.ActivityRegisterBinding
import com.scanpay.app.ui.main.MainActivity
import com.scanpay.app.ui.merchant.MerchantMainActivity
import com.scanpay.app.utils.Constants
import com.scanpay.app.utils.ValidationUtils
import com.scanpay.app.utils.applyScreenInsets
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response

class RegisterActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRegisterBinding
    private var isMerchantMode = false
    private val businessCategories = linkedMapOf(
        "Groceries and supermarkets" to "5411",
        "Utilities and bills" to "4900",
        "Restaurants" to "5812",
        "General retail" to "5999"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRegisterBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyScreenInsets(binding.root)

        val selectedType = intent.getStringExtra("SELECTED_USER_TYPE") ?: Constants.USER_TYPE_CUSTOMER
        isMerchantMode = selectedType == Constants.USER_TYPE_MERCHANT

        setupViews()
        setupListeners()
    }

    private fun setupViews() {
        if (isMerchantMode) {
            binding.tvUserType.text = "Merchant / Business Registration"
            binding.tilBusinessName.visibility = View.VISIBLE
            binding.tilShortCode.visibility = View.VISIBLE
            binding.tilStoreLabel.visibility = View.VISIBLE
            binding.tvPaymentMethodLabel.visibility = View.VISIBLE
            binding.rgPaymentMethod.visibility = View.VISIBLE
            binding.rbTill.isChecked = true

            val adapter = ArrayAdapter(this, android.R.layout.simple_dropdown_item_1line, businessCategories.keys.toList())
            binding.dropdownMcc.setAdapter(adapter)
            binding.tilMcc.visibility = View.VISIBLE
        } else {
            binding.tvUserType.text = "Customer Registration"
            binding.tilBusinessName.visibility = View.GONE
            binding.tilShortCode.visibility = View.GONE
            binding.tilStoreLabel.visibility = View.GONE
            binding.tilMcc.visibility = View.GONE
            binding.tvPaymentMethodLabel.visibility = View.GONE
            binding.rgPaymentMethod.visibility = View.GONE
            binding.tilBusinessNumber.visibility = View.GONE
        }
        binding.tilBusinessNumber.hint = "Paybill account number"
        if (isMerchantMode) binding.tilShortCode.hint = "Till number"
    }

    private fun setupListeners() {
        binding.btnBack.setOnClickListener { finish() }
        binding.tvLogin.setOnClickListener {
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
        }

        binding.rgPaymentMethod.setOnCheckedChangeListener { _, checkedId ->
            if (checkedId == R.id.rb_paybill) {
                binding.tilBusinessNumber.visibility = View.VISIBLE
                binding.tilShortCode.hint = "Paybill number"
            } else {
                binding.tilBusinessNumber.visibility = View.GONE
                binding.tilShortCode.hint = "Till number"
            }
        }

        binding.btnRegister.setOnClickListener {
            listOf(binding.tilName, binding.tilEmail, binding.tilPhone, binding.tilPassword,
                binding.tilConfirmPassword, binding.tilBusinessName, binding.tilShortCode,
                binding.tilBusinessNumber).forEach { it.error = null }
            binding.tvRegistrationStatus.visibility = View.GONE
            if (isMerchantMode) {
                registerMerchant()
            } else {
                registerCustomer()
            }
        }
    }

    private fun registerCustomer() {
        val name = binding.etName.text?.toString()?.trim().orEmpty()
        val email = binding.etEmail.text?.toString()?.trim().orEmpty()
        val phone = binding.etPhone.text?.toString()?.trim().orEmpty()
        val password = binding.etPassword.text?.toString().orEmpty()
        val confirm = binding.etConfirmPassword.text?.toString().orEmpty()

        if (name.isBlank()) { showFieldError(binding.tilName, "Name is required"); return }
        if (!ValidationUtils.isValidEmail(email)) { showFieldError(binding.tilEmail, "Valid email is required"); return }
        if (!ValidationUtils.isValidPhone(phone)) { showFieldError(binding.tilPhone, "Valid Kenyan phone number is required"); return }
        if (!ValidationUtils.isValidPassword(password)) { showFieldError(binding.tilPassword, "Password must have at least 8 characters and at most 72 bytes"); return }
        if (password != confirm) { showFieldError(binding.tilConfirmPassword, "Passwords do not match"); return }

        setLoading(true)
        val normalizedPhone = ValidationUtils.normalizePhone(phone)
        val req = CustomerRegisterRequest(name = name, email = email, phoneNumber = normalizedPhone, password = password)

        ApiClient.getService().registerCustomer(req).enqueue(object : Callback<AuthResponse> {
            override fun onResponse(call: Call<AuthResponse>, response: Response<AuthResponse>) {
                setLoading(false)
                if (response.isSuccessful && response.body() != null) {
                    val auth = response.body()!!
                    val session = ScanPayApplication.sessionManager
                    val token = auth.accessToken
                    val user = auth.user
                    if (token.isNullOrBlank() || user == null || user.id <= 0) {
                        showStatus("Account response is incomplete. Please sign in or try again.")
                        return
                    }
                    session.saveAuthToken(token)
                    user.let { u ->
                        session.saveUserSession(u.id, u.name, u.email, u.phoneNumber, Constants.USER_TYPE_CUSTOMER)
                    }

                    Toast.makeText(this@RegisterActivity, "Account created successfully!", Toast.LENGTH_SHORT).show()
                    val intent = Intent(this@RegisterActivity, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                    }
                    startActivity(intent)
                    finish()
                } else {
                    showStatus(registrationError(response))
                }
            }

            override fun onFailure(call: Call<AuthResponse>, t: Throwable) {
                setLoading(false)
                showStatus("Cannot reach ScanPay. Check your connection and try again. If an account was created, use Login.")
            }
        })
    }

    private fun registerMerchant() {
        val name = binding.etName.text?.toString()?.trim().orEmpty()
        val bName = binding.etBusinessName.text?.toString()?.trim().orEmpty()
        val shortcode = binding.etShortCode.text?.toString()?.trim().orEmpty()
        val email = binding.etEmail.text?.toString()?.trim().orEmpty()
        val phone = binding.etPhone.text?.toString()?.trim().orEmpty()
        val password = binding.etPassword.text?.toString().orEmpty()
        val confirm = binding.etConfirmPassword.text?.toString().orEmpty()
        val storeLabel = binding.etStoreLabel.text?.toString()?.trim()

        val isPaybill = binding.rbPaybill.isChecked
        val shortcodeType = if (isPaybill) "PAYBILL" else "TILL"
        val account = binding.etBusinessNumber.text?.toString()?.trim().orEmpty()
        if (isPaybill && (account.isBlank() || account.length > 12)) {
            showFieldError(binding.tilBusinessNumber, "Enter the paybill account (1 to 12 characters)")
            return
        }

        if (name.isBlank()) { showFieldError(binding.tilName, "Contact person name is required"); return }
        if (bName.isBlank()) { showFieldError(binding.tilBusinessName, "Business name is required"); return }
        if (!shortcode.matches(Regex("[0-9]{5,10}"))) { showFieldError(binding.tilShortCode, "Enter a till or paybill number of 5 to 10 digits"); return }
        if (!ValidationUtils.isValidEmail(email)) { showFieldError(binding.tilEmail, "Valid email is required"); return }
        if (!ValidationUtils.isValidPhone(phone)) { showFieldError(binding.tilPhone, "Valid phone is required"); return }
        if (!ValidationUtils.isValidPassword(password)) { showFieldError(binding.tilPassword, "Password must have at least 8 characters and at most 72 bytes"); return }
        if (password != confirm) { showFieldError(binding.tilConfirmPassword, "Passwords do not match"); return }

        setLoading(true)
        val normalizedPhone = ValidationUtils.normalizePhone(phone)
        val req = MerchantRegisterRequest(
            name = name,
            businessName = bName,
            businessShortcode = shortcode,
            shortcodeType = shortcodeType,
            paybillAccountNumber = if (isPaybill) account else null,
            storeLabel = storeLabel,
            email = email,
            phone = normalizedPhone,
            password = password,
            mcc = businessCategories[binding.dropdownMcc.text.toString()] ?: if (isPaybill) "4900" else "5411"
        )

        ApiClient.getService().registerVendor(req).enqueue(object : Callback<VendorAuthResponse> {
            override fun onResponse(call: Call<VendorAuthResponse>, response: Response<VendorAuthResponse>) {
                setLoading(false)
                if (response.isSuccessful && response.body() != null) {
                    val auth = response.body()!!
                    val session = ScanPayApplication.sessionManager
                    val token = auth.accessToken
                    val v = auth.vendor
                    if (token.isNullOrBlank() || v == null || v.id <= 0) {
                        showStatus("Merchant response is incomplete. Please sign in or try again.")
                        return
                    }
                    session.saveAuthToken(token)
                    session.saveUserSession(
                        id = v.id,
                        name = v.getDisplayName(),
                        email = v.email,
                        phone = v.phone,
                        userType = Constants.USER_TYPE_MERCHANT,
                        shortcode = v.businessShortcode
                    )

                    Toast.makeText(this@RegisterActivity, "Merchant registered successfully!", Toast.LENGTH_SHORT).show()
                    val intent = Intent(this@RegisterActivity, MerchantMainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                    }
                    startActivity(intent)
                    finish()
                } else {
                    showStatus(registrationError(response))
                }
            }

            override fun onFailure(call: Call<VendorAuthResponse>, t: Throwable) {
                setLoading(false)
                showStatus("Cannot reach ScanPay. Check your connection and try again. If an account was created, use Login.")
            }
        })
    }

    private fun setLoading(loading: Boolean) {
        binding.progressBar.visibility = if (loading) View.VISIBLE else View.GONE
        binding.btnRegister.isEnabled = !loading
        binding.btnRegister.text = if (loading) "Creating account..." else getString(R.string.register)
        if (loading) {
            binding.tvRegistrationStatus.text = "Creating your account. This may take a minute while the server starts."
            binding.tvRegistrationStatus.visibility = View.VISIBLE
        }
    }

    private fun showFieldError(field: TextInputLayout, message: String) {
        field.error = message
        field.editText?.let { input ->
            input.requestFocus()
            input.post { input.requestRectangleOnScreen(Rect(0, 0, input.width, input.height), false) }
        }
        Snackbar.make(binding.root, message, Snackbar.LENGTH_LONG).show()
    }

    private fun showStatus(message: String) {
        binding.tvRegistrationStatus.text = message
        binding.tvRegistrationStatus.visibility = View.VISIBLE
        Snackbar.make(binding.root, message, Snackbar.LENGTH_LONG).show()
    }

    private fun registrationError(response: Response<*>): String {
        val raw = response.errorBody()?.string().orEmpty()
        val serverMessage = runCatching { JSONObject(raw).optString("error") }.getOrNull()
        return serverMessage?.takeIf { it.isNotBlank() }
            ?: "Registration failed (HTTP ${response.code()}). Please try again."
    }
}


