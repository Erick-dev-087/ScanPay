package com.scanpay.app.ui.main

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.core.view.isVisible
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.scanpay.app.*
import com.scanpay.app.adapters.TransactionAdapter
import com.scanpay.app.data.api.*
import com.scanpay.app.databinding.ActivityMainBinding
import com.scanpay.app.ui.analytics.AnalyticsActivity
import com.scanpay.app.ui.history.HistoryActivity
import com.scanpay.app.ui.history.showPaymentDetails
import com.scanpay.app.ui.more.ProfileActivity
import com.scanpay.app.ui.scanner.QRScannerActivity
import com.scanpay.app.utils.CurrencyUtils
import com.scanpay.app.utils.applyScreenInsets
import kotlinx.coroutines.*

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private val adapter = TransactionAdapter { showPaymentDetails(it) }
    private var load: Job? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyScreenInsets(binding.root)
        binding.tvGreeting.text = "Hello, ${ScanPayApplication.sessionManager.userName}"
        binding.tvBalanceDelta.text = "Confirmed spending in the last 30 days"
        binding.rvRecentActivity.layoutManager = LinearLayoutManager(this)
        binding.rvRecentActivity.adapter = adapter
        binding.btnScanPay.setOnClickListener { openScanner() }
        binding.btnRetry.setOnClickListener { refresh() }
        binding.btnMenu.setOnClickListener { startActivity(Intent(this, ProfileActivity::class.java)) }
        binding.btnViewAll.setOnClickListener { startActivity(Intent(this, HistoryActivity::class.java)) }
        binding.btnNotifications.visibility = View.GONE
        binding.btnThemeToggle.setOnClickListener { toggleTheme() }
        binding.bottomNavigation.menu.findItem(R.id.navigation_qr_codes).apply { title = "Scan & Pay"; setIcon(R.drawable.ic_scan) }
        binding.bottomNavigation.setOnItemSelectedListener {
            when (it.itemId) {
                R.id.navigation_dashboard -> {}
                R.id.navigation_qr_codes -> openScanner()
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
    private fun openScanner() {
        startActivity(Intent(this, QRScannerActivity::class.java))
    }
    private fun refresh() {
        load?.cancel()
        load = lifecycleScope.launch {
            binding.btnRetry.isVisible = false
            binding.tvRecentStatus.text = "Loading payments…"
            binding.tvBalanceDelta.text = "Loading spending…"
            val api = ApiClient.getService()
            launch {
                try {
                    val txs = api.getUserTransactions(1, 3).awaitBody()
                    adapter.updateList(txs)
                    binding.tvRecentStatus.text = if (txs.isEmpty()) "No payments yet. Scan a merchant QR to get started." else ""
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) {
                    binding.tvRecentStatus.text = "Couldn’t load payments. Check your connection."
                    binding.btnRetry.isVisible = true
                }
            }
            launch {
                try {
                    val analytics = api.getUserAnalytics(30).awaitBody()
                    binding.tvTotalSpent.text = CurrencyUtils.formatKes(analytics.totalAmount)
                    binding.tvBalanceDelta.text = "${analytics.totalCount} confirmed payments"
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) {
                    binding.tvBalanceDelta.text = "Couldn’t refresh spending. Try again."
                    binding.btnRetry.isVisible = true
                }
            }
        }
    }
    private fun toggleTheme() {
        val night = resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES
        androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(if (night) androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO else androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES)
    }
}

