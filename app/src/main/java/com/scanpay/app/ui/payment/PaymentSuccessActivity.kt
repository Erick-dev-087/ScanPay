package com.scanpay.app.ui.payment

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import com.scanpay.app.R
import com.scanpay.app.data.response.TransactionResponse
import com.scanpay.app.databinding.ActivityPaymentSuccessBinding
import com.scanpay.app.ui.history.HistoryActivity
import com.scanpay.app.utils.Constants
import com.scanpay.app.utils.CurrencyUtils
import com.scanpay.app.utils.applyScreenInsets
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class PaymentSuccessActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val binding = ActivityPaymentSuccessBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyScreenInsets(binding.root)

        val receipt = intent.getStringExtra(Constants.EXTRA_MPESA_RECEIPT)
        val id = intent.getLongExtra(Constants.EXTRA_TRANSACTION_ID, 0)
        if (receipt.isNullOrBlank() || id <= 0) {
            finish()
            return
        }
        val test = intent.getBooleanExtra(Constants.EXTRA_TEST_PAYMENT, false) || receipt.startsWith("TEST-")
        binding.tvReceiptTitle.text = if (test) getString(R.string.payment_test) else "Payment confirmed"
        binding.tvReceiptLabel.text = if (test) "Test receipt number" else "M-Pesa receipt number"
        binding.tvMerchantName.text = intent.getStringExtra(Constants.EXTRA_VENDOR_NAME)
            ?.takeIf { it.isNotBlank() } ?: getString(R.string.payment_merchant)
        binding.tvAmount.text = CurrencyUtils.formatKes(intent.getDoubleExtra(Constants.EXTRA_AMOUNT, 0.0))
        binding.tvReceiptNumber.text = receipt
        binding.tvTransactionId.text = "ScanPay payment ID $id"
        val reference = intent.getStringExtra(Constants.EXTRA_REFERENCE)
        binding.tvReference.isVisible = !reference.isNullOrBlank()
        binding.tvReference.text = getString(R.string.payment_reference, reference.orEmpty())
        val completedAt = formatPaymentTime(intent.getStringExtra(Constants.EXTRA_COMPLETED_AT))
        binding.tvDateTime.text = completedAt?.let { "Confirmed $it EAT" } ?: "Confirmation time unavailable"
        binding.ivBack.setOnClickListener { finish() }
        binding.btnDone.setOnClickListener { finish() }
        binding.btnHistory.setOnClickListener {
            startActivity(Intent(this, HistoryActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
            finish()
        }
        binding.btnCopyReceipt.setOnClickListener {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("M-Pesa receipt", receipt))
            if (Build.VERSION.SDK_INT < 33) Toast.makeText(this, "Receipt number copied", Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        fun intent(context: Context, tx: TransactionResponse) = Intent(context, PaymentSuccessActivity::class.java).apply {
            putExtra(Constants.EXTRA_TRANSACTION_ID, tx.id)
            putExtra(Constants.EXTRA_AMOUNT, tx.amount)
            putExtra(Constants.EXTRA_VENDOR_NAME, tx.merchantName)
            putExtra(Constants.EXTRA_REFERENCE, tx.accountReference)
            putExtra(Constants.EXTRA_MPESA_RECEIPT, tx.mpesaReceipt)
            putExtra(Constants.EXTRA_COMPLETED_AT, tx.completedAt)
            putExtra(Constants.EXTRA_TEST_PAYMENT, tx.checkoutRequestId?.startsWith("mock_") == true)
        }
    }
}

fun formatPaymentTime(timestamp: String?): String? = timestamp?.let {
    runCatching {
        Instant.parse(it).atZone(ZoneId.of("Africa/Nairobi"))
            .format(DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm", Locale.getDefault()))
    }.getOrNull()
}

