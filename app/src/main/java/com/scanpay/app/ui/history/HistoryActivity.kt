package com.scanpay.app.ui.history

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.scanpay.app.ScanPayApplication
import com.scanpay.app.adapters.TransactionAdapter
import com.scanpay.app.data.api.ApiClient
import com.scanpay.app.data.api.awaitBody
import com.scanpay.app.data.response.TransactionResponse
import com.scanpay.app.databinding.ActivityHistoryBinding
import com.scanpay.app.ui.payment.PaymentConfirmationActivity
import com.scanpay.app.ui.payment.PaymentStage
import com.scanpay.app.ui.payment.PaymentSuccessActivity
import com.scanpay.app.ui.payment.paymentStage
import com.scanpay.app.utils.Constants
import com.scanpay.app.utils.CurrencyUtils
import com.scanpay.app.utils.applyScreenInsets
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class HistoryActivity : AppCompatActivity() {
    private lateinit var binding: ActivityHistoryBinding
    private val rows = mutableListOf<TransactionResponse>()
    private val adapter = TransactionAdapter { showPaymentDetails(it) }
    private var page = 1
    private var loadJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityHistoryBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyScreenInsets(binding.root)
        binding.rvTransactions.layoutManager = LinearLayoutManager(this)
        binding.rvTransactions.adapter = adapter
        binding.btnBack.setOnClickListener { finish() }
        binding.btnMore.setOnClickListener { load() }
        binding.btnPendingPayment.setOnClickListener { showPendingPayments() }
    }

    override fun onResume() {
        super.onResume()
        val session = ScanPayApplication.sessionManager
        binding.btnPendingPayment.isVisible = !session.isMerchant && session.pendingPayments().isNotEmpty()
        loadJob?.cancel()
        page = 1
        load()
    }

    private fun showPendingPayments() {
        val attempts = ScanPayApplication.sessionManager.pendingPayments()
        fun open(qrId: Long) {
            startActivity(Intent(this, PaymentConfirmationActivity::class.java)
                .putExtra(Constants.EXTRA_PAYMENT_ATTEMPT_QR, qrId))
        }
        if (attempts.size == 1) {
            open(attempts.single().qrId)
        } else if (attempts.isNotEmpty()) {
            val labels = attempts.map { "${it.merchant} · ${CurrencyUtils.formatKes(it.amount)}" }
            MaterialAlertDialogBuilder(this).setTitle("Payments awaiting confirmation")
                .setItems(labels.toTypedArray()) { _, index -> open(attempts[index].qrId) }
                .setNegativeButton("Close", null).show()
        }
    }

    private fun load() {
        val requestPage = page
        binding.btnMore.isEnabled = false
        if (requestPage == 1) binding.tvStatus.text = "Loading payments…"
        loadJob = lifecycleScope.launch {
            try {
                val api = ApiClient.getService()
                val result = (if (ScanPayApplication.sessionManager.isMerchant) api.getMerchantTransactions(requestPage, 50)
                    else api.getUserTransactions(requestPage, 50)).awaitBody()
                if (requestPage == 1) rows.clear()
                rows.addAll(result)
                adapter.updateList(rows.toList())
                page = requestPage + 1
                binding.tvStatus.text = if (rows.isEmpty()) "No payments yet." else "${rows.size} payments shown · Past 12 months"
                binding.btnMore.text = "Load more"
                binding.btnMore.isVisible = result.size == 50
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                binding.tvStatus.text = "Couldn’t load payments. Check your connection and try again."
                binding.btnMore.text = "Retry"
                binding.btnMore.isVisible = true
            } finally {
                binding.btnMore.isEnabled = true
            }
        }
    }
}

fun AppCompatActivity.showPaymentDetails(tx: TransactionResponse) {
    val stage = paymentStage(tx.status, tx.mpesaReceipt)
    if (stage == PaymentStage.PAID) {
        startActivity(PaymentSuccessActivity.intent(this, tx))
        return
    }
    val message = buildString {
        append(CurrencyUtils.formatKes(tx.amount))
        append("\n${stage.label}")
        tx.accountReference?.let { append("\nReference $it") }
        append("\nScanPay payment ID ${tx.id}")
    }
    val dialog = MaterialAlertDialogBuilder(this).setTitle(tx.merchantName ?: "Merchant").setMessage(message)
        .setNegativeButton("Close", null)
    if (!stage.isFinal) dialog.setPositiveButton("Check payment status") { _, _ ->
        startActivity(Intent(this, PaymentConfirmationActivity::class.java).putExtra(Constants.EXTRA_TRANSACTION_ID, tx.id))
    }
    dialog.show()
}

