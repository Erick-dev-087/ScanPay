package com.scanpay.app.ui.merchant

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.scanpay.app.R
import com.scanpay.app.ScanPayApplication
import com.scanpay.app.adapters.TransactionAdapter
import com.scanpay.app.data.api.ApiClient
import com.scanpay.app.data.api.awaitBody
import com.scanpay.app.databinding.ActivityMerchantMainBinding
import com.scanpay.app.ui.analytics.AnalyticsActivity
import com.scanpay.app.ui.analytics.ChartRenderer
import com.scanpay.app.ui.history.HistoryActivity
import com.scanpay.app.ui.history.showPaymentDetails
import com.scanpay.app.ui.more.ProfileActivity
import com.scanpay.app.utils.CurrencyUtils
import com.scanpay.app.utils.applyScreenInsets
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class MerchantMainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMerchantMainBinding
    private val adapter = TransactionAdapter { showPaymentDetails(it) }
    private var load: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMerchantMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyScreenInsets(binding.root)
        binding.tvMerchantGreeting.text = ScanPayApplication.sessionManager.userName
        binding.rvRecentPayments.layoutManager = LinearLayoutManager(this)
        binding.rvRecentPayments.adapter = adapter
        binding.btnCreateQr.setOnClickListener { startActivity(Intent(this, QRGeneratorActivity::class.java)) }
        binding.btnRefresh.setOnClickListener { refresh() }
        binding.btnViewAllReceipts.setOnClickListener { startActivity(Intent(this, HistoryActivity::class.java)) }
        binding.bottomNavigation.setOnItemSelectedListener {
            when (it.itemId) {
                R.id.navigation_dashboard -> Unit
                R.id.navigation_qr_codes -> startActivity(Intent(this, QRGeneratorActivity::class.java))
                R.id.navigation_analytics -> startActivity(Intent(this, AnalyticsActivity::class.java))
                R.id.navigation_more -> startActivity(Intent(this, ProfileActivity::class.java))
            }
            true
        }
    }

    override fun onResume() {
        super.onResume()
        binding.bottomNavigation.selectedItemId = R.id.navigation_dashboard
        refresh()
    }

    private fun refresh() {
        load?.cancel()
        load = lifecycleScope.launch {
            val api = ApiClient.getService()
            binding.tvRecentStatus.text = "Loading payments…"
            binding.tvStatus.isVisible = true
            binding.tvStatus.text = "Checking M-Pesa setup…"
            launch {
                try {
                    val vendor = api.getMerchantProfile().awaitBody()
                    binding.tvStatus.text = when {
                        vendor.testPayment == true -> "Test mode. Customers won’t receive an M-Pesa prompt."
                        vendor.paymentAvailable == false -> "M-Pesa setup needed. Ask ScanPay support to activate payments for this till or Paybill."
                        vendor.paymentAvailable == true -> ""
                        else -> "Couldn’t verify M-Pesa setup. Refresh before sharing a QR."
                    }
                    binding.tvStatus.isVisible = binding.tvStatus.text.isNotEmpty()
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) {
                    binding.tvStatus.isVisible = true
                    binding.tvStatus.text = "Couldn’t verify M-Pesa setup. Refresh before sharing a QR."
                }
            }
            launch {
                try {
                    val rows = api.getMerchantTransactions(1, 3).awaitBody()
                    adapter.updateList(rows)
                    binding.tvRecentStatus.text = if (rows.isEmpty()) "No payments yet. Create a QR to get started." else ""
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { binding.tvRecentStatus.text = "Couldn’t load recent payments. Tap Refresh payments to try again." }
            }
            launch {
                try {
                    val analytics = api.getMerchantAnalytics(7).awaitBody()
                    binding.tvWeekRevenue.text = CurrencyUtils.formatKes(analytics.totalAmount)
                    binding.tvTodayRevenue.text = "Today ${CurrencyUtils.formatKes(analytics.todayAmount)} · ${analytics.todayCount} payments"
                    ChartRenderer.show(binding.lineChart, analytics.daily, "Received (KES)")
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { binding.tvTodayRevenue.text = "Couldn’t refresh revenue. Tap Refresh payments to try again." }
            }
        }
    }
}

