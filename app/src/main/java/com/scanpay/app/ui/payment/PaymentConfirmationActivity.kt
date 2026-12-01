package com.scanpay.app.ui.payment

import android.content.Intent
import android.os.Bundle
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.scanpay.app.R
import com.scanpay.app.ScanPayApplication
import com.scanpay.app.databinding.ActivityPaymentConfirmationBinding
import com.scanpay.app.utils.Constants
import com.scanpay.app.utils.CurrencyUtils
import com.scanpay.app.utils.PaymentAttempt
import com.scanpay.app.utils.applyScreenInsets
import kotlinx.coroutines.launch
import java.util.UUID

class PaymentConfirmationActivity : AppCompatActivity() {
    private lateinit var binding: ActivityPaymentConfirmationBinding
    private val model: PaymentViewModel by viewModels()
    private var checkout: PaymentAttempt? = null
    private var originalQrId = 0L
    private var historyOnly = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPaymentConfirmationBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyScreenInsets(binding.root)
        val session = ScanPayApplication.sessionManager
        originalQrId = intent.getLongExtra(Constants.EXTRA_QR_CODE_ID, 0)
        val transactionId = intent.getLongExtra(Constants.EXTRA_TRANSACTION_ID, 0).takeIf { it > 0 }
        historyOnly = transactionId != null
        val recoveryQrId = intent.getLongExtra(Constants.EXTRA_PAYMENT_ATTEMPT_QR, 0)
        val pending = when {
            transactionId != null -> session.pendingPayments().firstOrNull { it.transactionId == transactionId }
            recoveryQrId > 0 -> session.pendingPayment(session.userId, recoveryQrId)
            originalQrId > 0 -> session.pendingPayment(session.userId, originalQrId)
            else -> null
        }
        if (originalQrId <= 0 && transactionId == null && pending == null && savedInstanceState == null) {
            finish()
            return
        }
        checkout = pending
        if (checkout == null && originalQrId > 0) {
            checkout = PaymentAttempt(
                UUID.randomUUID().toString(), originalQrId, intent.getDoubleExtra(Constants.EXTRA_AMOUNT, 0.0),
                session.userPhone, intent.getStringExtra(Constants.EXTRA_VENDOR_NAME).orEmpty(),
                intent.getStringExtra(Constants.EXTRA_SHORTCODE).orEmpty(),
                intent.getStringExtra(Constants.EXTRA_SHORTCODE_TYPE) ?: "TILL",
                intent.getStringExtra(Constants.EXTRA_REFERENCE),
                intent.getBooleanExtra(Constants.EXTRA_IS_DYNAMIC, false)
            )
        }

        if (savedInstanceState == null) checkout?.let {
            if (!it.fixedAmount && it.amount > 0) binding.etAmount.setText(it.amount.toLong().toString())
        }
        binding.btnBack.setOnClickListener { finish() }
        binding.etAmount.doAfterTextChanged {
            binding.tilAmount.error = null
            renderButton(model.state.value)
        }
        binding.btnPayNow.setOnClickListener { onAction(model.state.value) }
        model.open(transactionId, pending, intent.getBooleanExtra(Constants.EXTRA_PAYMENT_UNAVAILABLE, false))
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                model.state.collect { render(it) }
            }
        }
    }

    private fun render(state: PaymentUiState) {
        val info = state.attempt ?: checkout
        val details = state.details
        val reference = details?.accountReference ?: info?.reference
        val merchant = details?.merchantName ?: info?.merchant
        binding.tvMerchantName.text = merchant?.takeIf { it.isNotBlank() } ?: getString(R.string.payment_merchant)
        binding.tvMerchantCode.isVisible = !info?.shortcode.isNullOrBlank()
        if (info != null) {
            val label = if (info.shortcodeType == "PAYBILL") R.string.payment_paybill_number else R.string.payment_till_number
            binding.tvMerchantCode.text = getString(label, info.shortcode)
        }
        binding.tvReference.isVisible = !reference.isNullOrBlank()
        binding.tvReference.text = getString(
            if (info?.shortcodeType == "PAYBILL") R.string.payment_paybill_account else R.string.payment_reference,
            reference.orEmpty()
        )
        binding.tvPromptNumber.isVisible = !info?.phone.isNullOrBlank()
        binding.tvPromptNumber.text = getString(R.string.payment_prompt_number, info?.phone.orEmpty())
        val editable = !historyOnly && info?.fixedAmount == false &&
            state.attempt == null && state.stage in setOf(PaymentStage.READY, PaymentStage.FAILED, PaymentStage.CANCELLED, PaymentStage.UNAVAILABLE)
        binding.tilAmount.isVisible = editable
        val amount = details?.amount ?: info?.amount ?: 0.0
        binding.fixedAmountGroup.isVisible = !editable && amount > 0
        binding.tvAmountLabel.setText(if (info?.fixedAmount == true) R.string.payment_fixed_amount else R.string.amount)
        binding.tvFixedAmount.text = CurrencyUtils.formatKes(amount)
        val testPayment = state.testPayment || intent.getBooleanExtra(Constants.EXTRA_TEST_PAYMENT, false)
        binding.tvStatusTitle.isVisible = state.stage != PaymentStage.READY
        binding.tvStatusTitle.text = if (testPayment && state.stage == PaymentStage.PAID)
            getString(R.string.payment_test) else state.stage.label
        binding.tvPaymentStatus.text = state.message ?: getString(
            when (state.stage) {
                PaymentStage.READY -> if (testPayment) R.string.payment_mock_waiting else R.string.payment_ready_help
                PaymentStage.SENDING -> if (testPayment) R.string.payment_mock_waiting else R.string.payment_sending_help
                PaymentStage.WAITING -> if (testPayment) R.string.payment_mock_waiting else R.string.payment_waiting_help
                PaymentStage.CHECKING -> R.string.payment_checking_help
                PaymentStage.UNAVAILABLE -> R.string.payment_unavailable_help
                PaymentStage.UNCERTAIN -> R.string.payment_uncertain_help
                PaymentStage.NOT_RECORDED -> R.string.payment_not_recorded_help
                PaymentStage.FAILED -> R.string.payment_failed_help
                PaymentStage.CANCELLED -> R.string.payment_cancelled_help
                PaymentStage.PAID -> if (state.testPayment) R.string.payment_mock_paid else R.string.payment_paid_help
            }
        )
        binding.progressBar.isVisible = state.busy
        renderButton(state)
    }

    private fun canStartAgain() = !historyOnly && originalQrId > 0 && checkout?.qrId == originalQrId

    private fun renderButton(state: PaymentUiState) {
        val amount = if (checkout?.fixedAmount == true) checkout?.amount else enteredAmount()
        binding.btnPayNow.text = when (state.stage) {
            PaymentStage.READY -> if (amount != null && amount in 1.0..500000.0) getString(R.string.payment_pay_amount, CurrencyUtils.formatKes(amount))
                else getString(R.string.payment_pay)
            PaymentStage.SENDING -> getString(R.string.payment_sending)
            PaymentStage.WAITING, PaymentStage.CHECKING, PaymentStage.UNCERTAIN -> getString(R.string.payment_check_status)
            PaymentStage.NOT_RECORDED -> getString(R.string.payment_send_original)
            PaymentStage.PAID -> getString(R.string.payment_view_receipt)
            PaymentStage.FAILED, PaymentStage.CANCELLED -> if (canStartAgain()) getString(R.string.payment_try_again) else getString(R.string.done)
            PaymentStage.UNAVAILABLE -> if (canStartAgain() && !intent.getBooleanExtra(Constants.EXTRA_PAYMENT_UNAVAILABLE, false))
                getString(R.string.payment_try_again) else getString(R.string.cd_back_button)
        }
        binding.btnPayNow.isEnabled = !state.busy
    }

    private fun onAction(state: PaymentUiState) {
        when (state.stage) {
            PaymentStage.PAID -> state.details?.let { paid ->
                startActivity(Intent(this, PaymentSuccessActivity::class.java).apply {
                    putExtra(Constants.EXTRA_TRANSACTION_ID, paid.transactionId)
                    putExtra(Constants.EXTRA_AMOUNT, paid.amount)
                    putExtra(Constants.EXTRA_VENDOR_NAME, paid.merchantName ?: checkout?.merchant)
                    putExtra(Constants.EXTRA_REFERENCE, paid.accountReference ?: checkout?.reference)
                    putExtra(Constants.EXTRA_MPESA_RECEIPT, paid.mpesaReceipt)
                    putExtra(Constants.EXTRA_COMPLETED_AT, paid.completedAt)
                    putExtra(Constants.EXTRA_TEST_PAYMENT, state.testPayment)
                })
                finish()
            }
            PaymentStage.UNCERTAIN, PaymentStage.WAITING -> model.checkStatus()
            PaymentStage.NOT_RECORDED -> state.attempt?.let(model::start)
            PaymentStage.READY, PaymentStage.FAILED, PaymentStage.CANCELLED, PaymentStage.UNAVAILABLE -> {
                if (!canStartAgain() || intent.getBooleanExtra(Constants.EXTRA_PAYMENT_UNAVAILABLE, false)) {
                    finish()
                    return
                }
                val seed = checkout ?: return
                val amount = if (seed.fixedAmount) seed.amount else enteredAmount()
                if (amount == null || amount !in 1.0..500000.0) {
                    binding.tilAmount.error = getString(R.string.payment_amount_error)
                    binding.etAmount.requestFocus()
                    return
                }
                binding.etAmount.clearFocus()
                androidx.core.view.WindowCompat.getInsetsController(window, binding.root)
                    .hide(androidx.core.view.WindowInsetsCompat.Type.ime())
                model.start(seed.copy(key = UUID.randomUUID().toString(), amount = amount, transactionId = null))
            }
            PaymentStage.SENDING, PaymentStage.CHECKING -> Unit
        }
    }

    private fun enteredAmount() = binding.etAmount.text?.toString()?.toLongOrNull()?.toDouble()
}

