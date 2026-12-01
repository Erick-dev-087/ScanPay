package com.scanpay.app.ui.merchant

import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeEncoder
import com.scanpay.app.ScanPayApplication
import com.scanpay.app.R
import com.scanpay.app.data.api.*
import com.scanpay.app.data.request.GenerateQRRequest
import com.scanpay.app.data.model.QRCode
import com.scanpay.app.databinding.ActivityQrGeneratorBinding
import com.scanpay.app.utils.CurrencyUtils
import com.scanpay.app.utils.applyScreenInsets
import com.scanpay.app.ui.payment.formatPaymentTime
import kotlinx.coroutines.*
import java.io.File

class QRGeneratorActivity : AppCompatActivity() {
    private lateinit var binding: ActivityQrGeneratorBinding
    private val gson = com.google.gson.Gson()
    private var bitmap: Bitmap? = null
    private var selectedQr: QRCode? = null
    private val saveImage = registerForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        val image = bitmap
        if (uri != null && image != null) lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    requireNotNull(contentResolver.openOutputStream(uri)).use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                }
                binding.tvQrStatus.text = "QR image saved."
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { binding.tvQrStatus.text = "Couldn’t save the QR image. Choose a destination and try again." }
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityQrGeneratorBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyScreenInsets(binding.root)
        val session = ScanPayApplication.sessionManager
        binding.tvPreviewTitle.text = session.userName
        binding.tvPreviewShortcode.text = "Till or Paybill ${session.businessShortcode.orEmpty()}"
        binding.btnBack.setOnClickListener { finish() }
        binding.rgQrType.setOnCheckedChangeListener { _, _ ->
            binding.tilAmount.visibility = if (binding.rbDynamic.isChecked) View.VISIBLE else View.GONE
        }
        binding.btnGenerate.setOnClickListener { generate() }
        binding.btnShareQr.setOnClickListener { share() }
        binding.btnSaveQr.setOnClickListener { if (bitmap != null) saveImage.launch("ScanPay-${System.currentTimeMillis()}.png") }
        binding.btnSavedQr.setOnClickListener { loadSaved() }
        loadReadiness()
        val restored: QRCode? = savedInstanceState?.getString("qr_preview")?.let {
            gson.fromJson(it, QRCode::class.java)
        }
        restored?.let(::show)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        selectedQr?.let { outState.putString("qr_preview", gson.toJson(it)) }
        super.onSaveInstanceState(outState)
    }

    private fun loadReadiness() {
        lifecycleScope.launch {
            try {
                val vendor = ApiClient.getService().getMerchantProfile().awaitBody()
                binding.tvPreviewShortcode.text = getString(
                    if (vendor.shortcodeType == "PAYBILL") R.string.payment_paybill_number else R.string.payment_till_number,
                    vendor.businessShortcode
                )
                showReadiness(when {
                    vendor.testPayment == true -> "Test mode. This QR won’t send a real M-Pesa prompt."
                    vendor.paymentAvailable == false -> "Payments aren’t active for this till or Paybill. Contact ScanPay support before sharing."
                    vendor.paymentAvailable == true -> ""
                    else -> "Payment readiness couldn’t be verified. Check before sharing."
                })
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                showReadiness("Couldn’t check M-Pesa setup. Reopen this screen to try again.")
            }
        }
    }

    private fun showReadiness(message: String) {
        listOf(binding.tvPaymentReadiness, binding.tvPreviewReadiness).forEach {
            it.text = message
            it.isVisible = message.isNotEmpty()
        }
    }
    private fun generate() {
        val dynamic = binding.rbDynamic.isChecked
        val amount = if (dynamic) binding.etAmount.text.toString().toDoubleOrNull() else null
        binding.tilAmount.error = null
        binding.etReference.error = null
        if (dynamic && (amount == null || !amount.isFinite() || amount !in 1.0..500000.0 || amount % 1.0 != 0.0)) {
            binding.tilAmount.error = getString(R.string.payment_amount_error)
            binding.etAmount.requestFocus()
            return
        }
        val ref = binding.etReference.text.toString().trim().takeIf { it.isNotBlank() }
        if (ref != null && ref.length > 12) { binding.etReference.error = "Use at most 12 characters"; return }
        lifecycleScope.launch {
            binding.btnGenerate.isEnabled = false
            binding.btnSavedQr.isEnabled = false
            binding.btnShareQr.isEnabled = false
            binding.btnSaveQr.isEnabled = false
            binding.btnGenerate.text = "Creating QR…"
            binding.tvQrStatus.text = "Creating payment QR…"
            try {
                val result = ApiClient.getService().generateQRCode(GenerateQRRequest(if (dynamic) "DYNAMIC" else "STATIC", amount, ref)).awaitBody()
                show(result.qrCode.copy(payloadData = result.payload, amount = result.qrCode.amount ?: amount))
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { binding.tvQrStatus.text = "Couldn’t create the QR. Check your connection and try again." }
            finally {
                binding.btnGenerate.isEnabled = true
                binding.btnSavedQr.isEnabled = true
                binding.btnShareQr.isEnabled = true
                binding.btnSaveQr.isEnabled = true
                binding.btnGenerate.text = "Create QR"
            }
        }
    }
    private fun show(qr: QRCode) {
        val image = BarcodeEncoder().encodeBitmap(qr.payloadData, BarcodeFormat.QR_CODE, 900, 900)
        selectedQr = qr
        bitmap = image
        binding.ivGeneratedQr.setImageBitmap(bitmap)
        binding.tvPreviewAmount.text = caption(qr)
        binding.tvPreviewReference.isVisible = !qr.referenceNumber.isNullOrBlank()
        binding.tvPreviewReference.text = getString(R.string.payment_reference, qr.referenceNumber.orEmpty())
        binding.cardQrPreview.visibility = View.VISIBLE
        binding.tvQrStatus.text = ""
        binding.cardQrPreview.requestRectangleOnScreen(android.graphics.Rect(0, 0, 1, 1), true)
    }

    private fun caption(qr: QRCode) = if (qr.qrType == "DYNAMIC") {
        qr.amount?.let { "Fixed amount · ${CurrencyUtils.formatKes(it)}" } ?: "Fixed amount · Amount unavailable"
    } else "Reusable QR · Customer enters the amount"
    private fun loadSaved() {
        lifecycleScope.launch {
            binding.btnSavedQr.isEnabled = false
            binding.tvQrStatus.text = "Loading saved payment QRs…"
            try {
                val codes = ApiClient.getService().getMerchantQRCodes().awaitBody()
                binding.tvQrStatus.text = ""
                if (codes.isEmpty()) {
                    binding.tvQrStatus.text = "Create your first QR to see it here."
                    return@launch
                }
                val labels = codes.map { listOfNotNull(caption(it), it.referenceNumber, formatPaymentTime(it.createdAt)).joinToString(" · ") }
                MaterialAlertDialogBuilder(this@QRGeneratorActivity).setTitle("Your payment QRs")
                    .setItems(labels.toTypedArray()) { _, index ->
                        show(codes[index])
                    }.setNegativeButton("Close", null).show()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { binding.tvQrStatus.text = "Couldn’t load saved QRs. Check your connection and try again." }
            finally { binding.btnSavedQr.isEnabled = true }
        }
    }
    private fun share() {
        val image = bitmap ?: return
        lifecycleScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    val dir = File(cacheDir, "qr").apply { mkdirs() }
                    File.createTempFile("scanpay-", ".png", dir).also { it.outputStream().use { output -> check(image.compress(Bitmap.CompressFormat.PNG, 100, output)) } }
                }
                val uri = FileProvider.getUriForFile(this@QRGeneratorActivity, "$packageName.files", file)
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"; putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_TEXT, "Pay ${ScanPayApplication.sessionManager.userName} with ScanPay")
                    clipData = ClipData.newUri(contentResolver, "ScanPay QR", uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }, "Share payment QR"))
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { binding.tvQrStatus.text = "Couldn’t share the QR image. Try sharing again." }
        }
    }
}

