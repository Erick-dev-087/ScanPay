package com.scanpay.app.ui.scanner

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.journeyapps.barcodescanner.BarcodeCallback
import com.journeyapps.barcodescanner.BarcodeResult
import com.journeyapps.barcodescanner.CameraPreview
import com.journeyapps.barcodescanner.DefaultDecoderFactory
import com.scanpay.app.R
import com.scanpay.app.data.api.ApiClient
import com.scanpay.app.data.api.ApiRequestException
import com.scanpay.app.data.api.awaitBody
import com.scanpay.app.data.request.ScanQRRequest
import com.scanpay.app.databinding.ActivityQrScannerBinding
import com.scanpay.app.ui.payment.PaymentConfirmationActivity
import com.scanpay.app.utils.Constants
import com.scanpay.app.utils.applyScreenInsets
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class QRScannerActivity : AppCompatActivity() {
    private lateinit var binding: ActivityQrScannerBinding
    private var processing = false
    private var recovery = false
    private var cameraDenied = false
    private var torch = false
    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        cameraDenied = !granted
        if (granted) resumeScanner()
        else showRecovery("Camera access is off. Upload a QR image, or allow camera access in Android Settings.")
    }
    private val upload = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && !processing) {
            startChecking("Reading QR image…")
            lifecycleScope.launch {
                val payload = try {
                    withContext(Dispatchers.IO) { readQr(uri) }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    showRecovery("No readable QR code found. Choose a clear image with the full QR visible.")
                    return@launch
                }
                verify(payload)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityQrScannerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyScreenInsets(binding.root)
        binding.barcodeView.barcodeView.decoderFactory = DefaultDecoderFactory(listOf(BarcodeFormat.QR_CODE))
        binding.barcodeView.setStatusText("")
        binding.barcodeView.barcodeView.addStateListener(object : CameraPreview.StateListener {
            override fun previewSized() = Unit
            override fun previewStarted() = Unit
            override fun previewStopped() = Unit
            override fun cameraClosed() = Unit
            override fun cameraError(error: Exception) {
                if (!processing && !recovery) showRecovery("Camera couldn’t start. Upload a QR image or try scanning again.")
            }
        })
        binding.barcodeView.decodeContinuous(object : BarcodeCallback {
            override fun barcodeResult(result: BarcodeResult?) {
                if (processing || recovery || result == null) return
                startChecking("Checking QR…")
                lifecycleScope.launch { verify(result.text) }
            }
        })
        binding.btnBack.setOnClickListener { finish() }
        binding.btnFlashlight.setOnClickListener {
            torch = !torch
            if (torch) binding.barcodeView.setTorchOn() else binding.barcodeView.setTorchOff()
            updateTorch()
        }
        binding.btnUpload.setOnClickListener { upload.launch("image/*") }
        binding.btnScanAgain.setOnClickListener {
            when {
                hasCamera() -> resumeScanner()
                cameraDenied && !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) ->
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
                else -> cameraPermission.launch(Manifest.permission.CAMERA)
            }
        }
        if (!hasHardware()) showRecovery("Camera unavailable on this device. Upload a ScanPay QR image.")
        else if (!hasCamera()) cameraPermission.launch(Manifest.permission.CAMERA)
        updateTorch()
    }

    override fun onResume() {
        super.onResume()
        if (!processing && (!recovery || cameraDenied) && hasCamera() && hasHardware()) {
            cameraDenied = false
            resumeScanner()
        }
    }

    override fun onPause() {
        pauseCamera()
        super.onPause()
    }

    private fun hasHardware() = packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
    private fun hasCamera() = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun pauseCamera() {
        if (torch) binding.barcodeView.setTorchOff()
        torch = false
        binding.barcodeView.pause()
        updateTorch()
    }

    private fun updateTorch() {
        binding.btnFlashlight.isVisible = hasHardware() && hasCamera() && !processing && !recovery &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)
        binding.btnFlashlight.setIconResource(if (torch) R.drawable.ic_flashlight_on else R.drawable.ic_flashlight_off)
        ViewCompat.setStateDescription(binding.btnFlashlight, getString(
            if (torch) R.string.scan_flashlight_on else R.string.scan_flashlight_off
        ))
    }

    private fun resumeScanner() {
        recovery = false
        binding.tvScanStatus.setText(R.string.scan_instruction)
        binding.btnScanAgain.isVisible = false
        binding.barcodeView.resume()
        updateTorch()
    }

    private fun startChecking(message: String) {
        processing = true
        pauseCamera()
        binding.tvScanStatus.text = message
        binding.btnUpload.isEnabled = false
        binding.btnScanAgain.isVisible = false
    }

    private fun showRecovery(message: String) {
        processing = false
        recovery = true
        pauseCamera()
        binding.tvScanStatus.text = message
        binding.btnUpload.isEnabled = true
        binding.btnScanAgain.isVisible = hasHardware()
        binding.btnScanAgain.text = when {
            hasCamera() -> "Scan again"
            cameraDenied && !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) -> "Open camera settings"
            else -> "Allow camera"
        }
    }

    private suspend fun verify(payload: String) {
        binding.tvScanStatus.text = "Checking QR…"
        try {
            val scan = ApiClient.getService().scanQRCode(ScanQRRequest(payload)).awaitBody()
            val vendor = scan.vendor
            val qr = scan.qrCode
            if (!scan.valid || vendor == null || qr == null) {
                showRecovery(getString(R.string.scan_unsupported))
                return
            }
            startActivity(Intent(this, PaymentConfirmationActivity::class.java).apply {
                putExtra(Constants.EXTRA_VENDOR_NAME, vendor.getDisplayName())
                putExtra(Constants.EXTRA_SHORTCODE, vendor.businessShortcode)
                putExtra(Constants.EXTRA_SHORTCODE_TYPE, vendor.shortcodeType)
                putExtra(Constants.EXTRA_QR_CODE_ID, qr.id)
                putExtra(Constants.EXTRA_IS_DYNAMIC, scan.isDynamic)
                putExtra(Constants.EXTRA_REFERENCE, scan.accountReference ?: qr.referenceNumber)
                putExtra(Constants.EXTRA_PAYMENT_UNAVAILABLE, vendor.paymentAvailable == false)
                putExtra(Constants.EXTRA_TEST_PAYMENT, vendor.testPayment == true)
                scan.amount?.let { putExtra(Constants.EXTRA_AMOUNT, it) }
            })
            finish()
        } catch (error: CancellationException) {
            throw error
        } catch (error: ApiRequestException) {
            showRecovery(when (error.status) {
                400, 404 -> getString(R.string.scan_unsupported)
                401 -> "Your session expired. Sign in again to scan a payment QR."
                else -> "Couldn’t verify the QR. Check your connection and try again."
            })
        } catch (_: Exception) {
            showRecovery("Couldn’t connect to ScanPay. Check your connection and try again.")
        }
    }

    private fun readQr(uri: Uri): String {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, options) }
        val longest = maxOf(options.outWidth, options.outHeight)
        options.inSampleSize = 1
        while (longest / options.inSampleSize > 2048) options.inSampleSize *= 2
        options.inJustDecodeBounds = false
        val bitmap = contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, options) }
            ?: error("Cannot open image")
        try {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            val source = RGBLuminanceSource(bitmap.width, bitmap.height, pixels)
            return MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(source)),
                mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE), DecodeHintType.TRY_HARDER to true)).text
        } finally {
            bitmap.recycle()
        }
    }
}

