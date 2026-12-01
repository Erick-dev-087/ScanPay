package com.scanpay.app.adapters

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.scanpay.app.R
import com.scanpay.app.ScanPayApplication
import com.scanpay.app.data.response.TransactionResponse
import com.scanpay.app.databinding.ItemTransactionBinding
import com.scanpay.app.ui.payment.PaymentStage
import com.scanpay.app.ui.payment.formatPaymentTime
import com.scanpay.app.ui.payment.paymentStage
import com.scanpay.app.utils.CurrencyUtils

class TransactionAdapter(private val onItemClick: (TransactionResponse) -> Unit) :
    RecyclerView.Adapter<TransactionAdapter.Holder>() {
    private var rows = emptyList<TransactionResponse>()

    fun updateList(values: List<TransactionResponse>) {
        rows = values
        notifyDataSetChanged()
    }

    override fun getItemCount() = rows.size
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemTransactionBinding.inflate(LayoutInflater.from(parent.context), parent, false))
    override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(rows[position])

    inner class Holder(private val binding: ItemTransactionBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(tx: TransactionResponse) {
            val merchant = ScanPayApplication.sessionManager.isMerchant
            val stage = paymentStage(tx.status, tx.mpesaReceipt)
            val test = tx.checkoutRequestId?.startsWith("mock_") == true || tx.mpesaReceipt?.startsWith("TEST-") == true
            binding.tvMerchantName.text = (if (merchant) tx.customerName else tx.merchantName) ?: "M-Pesa payment"
            binding.tvTransactionStatus.text = listOfNotNull(
                if (test) "Test · ${stage.label}" else stage.label,
                formatPaymentTime(tx.completedAt ?: tx.initiatedAt)
            ).joinToString(" · ")
            val reference = tx.mpesaReceipt ?: tx.accountReference
            binding.tvTransactionReference.isVisible = !reference.isNullOrBlank()
            binding.tvTransactionReference.text = reference
            val prefix = if (stage == PaymentStage.PAID && !test) {
                if (merchant) "+ " else "− "
            } else ""
            binding.tvAmount.text = prefix + CurrencyUtils.formatKes(tx.amount)
            binding.tvAmount.setTextColor(binding.root.context.getColor(
                if (stage == PaymentStage.PAID && !test) R.color.ui_secondary else R.color.ui_on_surface
            ))
            binding.root.setOnClickListener { onItemClick(tx) }
        }
    }
}

