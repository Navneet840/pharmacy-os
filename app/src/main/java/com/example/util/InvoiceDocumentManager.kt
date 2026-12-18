package com.example.util

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.domain.models.Batch
import com.example.domain.models.Customer
import com.example.domain.models.Product
import com.example.domain.models.Purchase
import com.example.domain.models.Sale
import com.example.domain.models.StoreSettings
import com.example.domain.models.Supplier
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.URLEncoder
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

enum class InvoiceKind { SALE, PURCHASE }

data class NormalizedInvoiceItem(
    val srNo: Int,
    val productName: String,
    val batchNumber: String,
    val mfgDate: Long,
    val expiryDate: Long,
    val hsnCode: String,
    val quantity: Int,
    val unit: String,
    val mrp: Double,
    val rate: Double,
    val discountPercent: Double,
    val discountAmount: Double,
    val gstRate: Double,
    val taxableAmount: Double,
    val cgstAmount: Double,
    val sgstAmount: Double,
    val igstAmount: Double,
    val taxAmount: Double,
    val subtotal: Double
)

data class NormalizedHsnRow(
    val hsnCode: String,
    val description: String,
    val gstRate: Double,
    val taxableAmount: Double,
    val cgstAmount: Double,
    val sgstAmount: Double,
    val igstAmount: Double,
    val taxAmount: Double
)

data class NormalizedInvoice(
    val kind: InvoiceKind,
    val docId: String,
    val titleBadge: String,
    val partyHeading: String,
    val copyLabel: String,
    val invoiceNumber: String,
    val invoiceDateMs: Long,
    val storeName: String,
    val storeLegalName: String,
    val storeAddress: String,
    val storePhone: String,
    val storeEmail: String,
    val storeGstin: String,
    val storeDlNo: String,
    val storeTagline: String,
    val partyId: String = "",
    val partyName: String,
    val partyContactPerson: String,
    val partyAddress: String,
    val partyPhone: String,
    val partyGstin: String,
    val partyDlNo: String,
    val placeOfSupply: String,
    val taxType: GstTaxType,
    val items: List<NormalizedInvoiceItem>,
    val hsnRows: List<NormalizedHsnRow>,
    val totalQty: Int,
    val totalDiscount: Double,
    val taxableAmount: Double,
    val cgstAmount: Double,
    val sgstAmount: Double,
    val igstAmount: Double,
    val totalTax: Double,
    val totalAmount: Double,
    val amountPaid: Double,
    val outstanding: Double,
    val paymentStatus: String,
    val paymentMethod: String,
    val bankName: String,
    val bankBranch: String,
    val bankAccountNumber: String,
    val bankIfsc: String,
    val upiId: String,
    val invoiceTerms: String,
    val upiPayableAmount: Double
)

object InvoiceDocumentManager {

    private const val EXPORTS_DIR_NAME = "exports"
    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN_X = 28f
    private const val CONTENT_WIDTH = PAGE_WIDTH - (MARGIN_X * 2f)

    private val ONES = arrayOf(
        "", "ONE", "TWO", "THREE", "FOUR", "FIVE", "SIX", "SEVEN", "EIGHT", "NINE",
        "TEN", "ELEVEN", "TWELVE", "THIRTEEN", "FOURTEEN", "FIFTEEN", "SIXTEEN",
        "SEVENTEEN", "EIGHTEEN", "NINETEEN"
    )
    private val TENS = arrayOf(
        "", "", "TWENTY", "THIRTY", "FORTY", "FIFTY", "SIXTY", "SEVENTY", "EIGHTY", "NINETY"
    )

    private val indianMoneyFormat by lazy {
        DecimalFormat("#,##,##0.00", DecimalFormatSymbols(Locale("en", "IN")))
    }

    fun formatMoney(amount: Double): String = indianMoneyFormat.format(GstTaxEngine.cleanMoney(amount))

    fun formatDate(ms: Long): String {
        if (ms <= 0L) return "—"
        return SimpleDateFormat("dd-MMM-yyyy", Locale.ENGLISH).format(Date(ms))
    }

    fun formatMonthYear(ms: Long): String {
        if (ms <= 0L) return "—"
        return SimpleDateFormat("MMM yyyy", Locale.ENGLISH).format(Date(ms))
    }

    fun parseMonthYearToMillis(raw: String): Long {
        val clean = raw.trim()
        if (clean.isBlank()) return 0L
        val patterns = listOf("MM/yyyy", "M/yyyy", "MM-yyyy", "MMM yyyy", "yyyy-MM", "dd/MM/yyyy")
        for (pattern in patterns) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.ENGLISH).apply { isLenient = false }
                val date = sdf.parse(clean)
                if (date != null) return date.time
            } catch (_: Exception) {
            }
        }
        return 0L
    }

    private fun twoDigitsToWords(n: Int): String {
        if (n <= 0) return ""
        if (n < 20) return ONES[n]
        val t = n / 10
        val u = n % 10
        return if (u > 0) "${TENS[t]}-${ONES[u]}" else TENS[t]
    }

    private fun intToIndianWords(n: Long): String {
        val num = max(0L, n)
        if (num == 0L) return "ZERO"
        val parts = mutableListOf<String>()
        val crore = num / 10_000_000L
        val lakh = (num % 10_000_000L) / 100_000L
        val thousand = (num % 100_000L) / 1_000L
        val hundred = ((num % 1_000L) / 100L).toInt()
        val rest = (num % 100L).toInt()

        if (crore > 0L) parts.add("${intToIndianWords(crore)} CRORE")
        if (lakh > 0L) parts.add("${twoDigitsToWords(lakh.toInt())} LAKH")
        if (thousand > 0L) parts.add("${twoDigitsToWords(thousand.toInt())} THOUSAND")
        if (hundred > 0) parts.add("${ONES[hundred]} HUNDRED")
        if (rest > 0) {
            if (parts.isNotEmpty()) parts.add("AND ${twoDigitsToWords(rest)}")
            else parts.add(twoDigitsToWords(rest))
        }
        return parts.joinToString(" ")
    }

    fun numberToIndianWords(amount: Double): String {
        val clean = GstTaxEngine.cleanMoney(amount.coerceAtLeast(0.0))
        val rupees = floor(clean).toLong()
        val paisa = ((clean - rupees) * 100.0).roundToInt().coerceIn(0, 99)
        val rupeeWords = "${intToIndianWords(rupees)} RUPEES"
        return if (paisa > 0) {
            "$rupeeWords AND ${twoDigitsToWords(paisa)} PAISA ONLY"
        } else {
            "$rupeeWords ONLY"
        }
    }

    fun buildUpiPaymentUri(
        upiId: String,
        payeeName: String,
        amount: Double,
        invoiceNumber: String
    ): String {
        val cleanUpi = upiId.trim().take(120)
        if (!cleanUpi.contains("@")) return ""
        val cleanName = payeeName.trim().ifBlank { "Pharmacy" }.take(80)
        val amt = GstTaxEngine.cleanMoney(amount)
        fun enc(v: String) = URLEncoder.encode(v, "UTF-8").replace("+", "%20")
        val sb = StringBuilder("upi://pay?pa=").append(enc(cleanUpi))
            .append("&pn=").append(enc(cleanName))
            .append("&cu=INR")
            .append("&tn=").append(enc("Invoice ${invoiceNumber.trim().take(40)}"))
        if (amt > 0.0) {
            sb.append("&am=").append(String.format(Locale.US, "%.2f", amt))
        }
        return sb.toString()
    }

    fun generateQrBitmap(text: String, sizePx: Int = 240): Bitmap? {
        if (text.isBlank()) return null
        return try {
            val hints = mapOf(
                EncodeHintType.MARGIN to 1,
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M
            )
            val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            val bmp = Bitmap.createBitmap(matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
            for (x in 0 until matrix.width) {
                for (y in 0 until matrix.height) {
                    bmp.setPixel(x, y, if (matrix.get(x, y)) Color.rgb(16, 25, 21) else Color.WHITE)
                }
            }
            bmp
        } catch (_: Exception) {
            null
        }
    }

    private fun buildInvoiceHsnRows(
        items: List<NormalizedInvoiceItem>,
        taxType: GstTaxType
    ): List<NormalizedHsnRow> {
        if (taxType == GstTaxType.NO_GST) return emptyList()
        val map = linkedMapOf<Pair<String, Double>, NormalizedHsnRow>()
        for (it in items) {
            val hsn = GstTaxEngine.sanitizeHsn(it.hsnCode).ifBlank { "3004" }
            val rate = it.gstRate.coerceIn(0.0, 100.0)
            val key = hsn to rate
            val existing = map[key] ?: NormalizedHsnRow(
                hsnCode = hsn,
                description = GstTaxEngine.inferDescriptionForHsn(hsn, rate),
                gstRate = rate,
                taxableAmount = 0.0,
                cgstAmount = 0.0,
                sgstAmount = 0.0,
                igstAmount = 0.0,
                taxAmount = 0.0
            )
            map[key] = existing.copy(
                taxableAmount = GstTaxEngine.cleanMoney(existing.taxableAmount + it.taxableAmount),
                cgstAmount = GstTaxEngine.cleanMoney(existing.cgstAmount + it.cgstAmount),
                sgstAmount = GstTaxEngine.cleanMoney(existing.sgstAmount + it.sgstAmount),
                igstAmount = GstTaxEngine.cleanMoney(existing.igstAmount + it.igstAmount),
                taxAmount = GstTaxEngine.cleanMoney(existing.taxAmount + it.taxAmount)
            )
        }
        return map.values.sortedByDescending { it.taxableAmount }
    }

    fun normalizeSaleToInvoice(
        sale: Sale,
        settings: StoreSettings,
        customers: List<Customer>,
        products: List<Product>,
        batches: List<Batch>
    ): NormalizedInvoice {
        val cust = customers.find { it.id == sale.customerId }
        val prodMap = products.associateBy { it.id }
        val batchMap = batches.associateBy { it.id }
        val taxType = GstTaxType.fromCode(sale.taxType)

        val items = sale.items.mapIndexed { idx, it ->
            val prod = prodMap[it.productId]
            val batch = batchMap[it.batchId]
            val qty = max(1, it.quantity)
            val rate = GstTaxEngine.cleanMoney(it.price)
            val mrp = GstTaxEngine.cleanMoney(
                when {
                    it.mrp > 0.0 -> it.mrp
                    (batch?.sellingPrice ?: 0.0) > 0.0 -> batch?.sellingPrice ?: 0.0
                    (prod?.sellingPrice ?: 0.0) > 0.0 -> prod?.sellingPrice ?: 0.0
                    else -> rate
                }
            )
            val discPct = it.discountPercent.coerceIn(0.0, 100.0)
            val discAmt = if (it.discountAmount > 0.0) {
                GstTaxEngine.cleanMoney(it.discountAmount)
            } else {
                GstTaxEngine.cleanMoney((qty * rate * discPct) / 100.0)
            }
            val subtotal = GstTaxEngine.cleanMoney(
                if (it.subtotal > 0.0) it.subtotal else (qty * rate - discAmt).coerceAtLeast(0.0)
            )
            val hsn = GstTaxEngine.sanitizeHsn(it.hsnCode.ifBlank { prod?.hsnCode ?: "" }).ifBlank { "3004" }
            val gstRate = if (it.gstRate > 0.0 || (it.taxAmount == 0.0 && it.taxableAmount > 0.0)) {
                it.gstRate
            } else {
                prod?.taxRate ?: settings.taxRate
            }
            val computed = GstTaxEngine.calculateInclusiveLine(
                grossAmount = subtotal,
                gstRate = gstRate,
                quantity = qty,
                hsnCode = hsn,
                taxType = taxType
            )
            NormalizedInvoiceItem(
                srNo = idx + 1,
                productName = it.productName.ifBlank { prod?.name ?: "Medicine" },
                batchNumber = it.batchNumber.ifBlank { batch?.batchNumber ?: "—" },
                mfgDate = if (it.mfgDate > 0L) it.mfgDate else (batch?.mfgDate ?: 0L),
                expiryDate = if (it.expiryDate > 0L) it.expiryDate else (batch?.expiryDate ?: 0L),
                hsnCode = hsn,
                quantity = qty,
                unit = it.unit.ifBlank { prod?.unit ?: "PCS" },
                mrp = mrp,
                rate = rate,
                discountPercent = discPct,
                discountAmount = discAmt,
                gstRate = gstRate,
                taxableAmount = GstTaxEngine.cleanMoney(if (it.taxableAmount > 0.0) it.taxableAmount else computed.taxableAmount),
                cgstAmount = GstTaxEngine.cleanMoney(if (it.taxAmount > 0.0) it.cgstAmount else computed.cgstAmount),
                sgstAmount = GstTaxEngine.cleanMoney(if (it.taxAmount > 0.0) it.sgstAmount else computed.sgstAmount),
                igstAmount = GstTaxEngine.cleanMoney(if (it.taxAmount > 0.0) it.igstAmount else computed.igstAmount),
                taxAmount = GstTaxEngine.cleanMoney(if (it.taxAmount > 0.0) it.taxAmount else computed.taxAmount),
                subtotal = subtotal
            )
        }

        val totalAmount = GstTaxEngine.cleanMoney(
            if (sale.totalAmount > 0.0) sale.totalAmount else items.sumOf { it.subtotal }
        )
        val amountPaid = GstTaxEngine.cleanMoney(sale.amountPaid)
        val outstanding = GstTaxEngine.cleanMoney((totalAmount - amountPaid).coerceAtLeast(0.0))
        val paymentStatus = when {
            outstanding <= 0.0 -> "PAID"
            amountPaid > 0.0 -> "PARTIAL"
            else -> "UNPAID"
        }
        val totalDiscount = GstTaxEngine.cleanMoney(
            if (sale.totalDiscount > 0.0) sale.totalDiscount else items.sumOf { it.discountAmount }
        )
        val taxableAmt = GstTaxEngine.cleanMoney(
            if (sale.taxableAmount > 0.0) sale.taxableAmount else items.sumOf { it.taxableAmount }
        )
        val cgstAmt = GstTaxEngine.cleanMoney(if (sale.cgstAmount > 0.0) sale.cgstAmount else items.sumOf { it.cgstAmount })
        val sgstAmt = GstTaxEngine.cleanMoney(if (sale.sgstAmount > 0.0) sale.sgstAmount else items.sumOf { it.sgstAmount })
        val igstAmt = GstTaxEngine.cleanMoney(if (sale.igstAmount > 0.0) sale.igstAmount else items.sumOf { it.igstAmount })
        val totalTax = GstTaxEngine.cleanMoney(if (sale.totalTax > 0.0) sale.totalTax else (cgstAmt + sgstAmt + igstAmt))

        val resolvedCust = cust ?: customers.find {
            sale.customerName.isNotBlank() && it.name.trim().equals(sale.customerName.trim(), ignoreCase = true)
        }
        return NormalizedInvoice(
            kind = InvoiceKind.SALE,
            docId = sale.id,
            titleBadge = "TAX INVOICE",
            partyHeading = "Customer Detail",
            copyLabel = "ORIGINAL FOR RECIPIENT",
            invoiceNumber = sale.invoiceNumber.ifBlank { sale.id.takeLast(6).uppercase().ifBlank { "INV" } },
            invoiceDateMs = if (sale.timestamp > 0L) sale.timestamp else System.currentTimeMillis(),
            storeName = settings.storeName.ifBlank { "PharmacyOS Medicals" },
            storeLegalName = settings.legalName,
            storeAddress = settings.address,
            storePhone = settings.phone,
            storeEmail = settings.email,
            storeGstin = settings.gstin,
            storeDlNo = settings.drugLicenseNumber,
            storeTagline = settings.tagline.ifBlank { "A single stop for all your Healthcare needs!" },
            partyId = sale.customerId.ifBlank { resolvedCust?.id ?: "" },
            partyName = sale.customerName.ifBlank { resolvedCust?.name ?: "Walk-in Customer" },
            partyContactPerson = sale.customerContactPerson.ifBlank { resolvedCust?.contactPerson ?: "" },
            partyAddress = sale.customerAddress.ifBlank { resolvedCust?.address ?: "" },
            partyPhone = sale.customerPhone.ifBlank { resolvedCust?.phone ?: "" },
            partyGstin = sale.customerGstin.ifBlank { resolvedCust?.gstin ?: "" },
            partyDlNo = sale.customerDlNo.ifBlank { resolvedCust?.drugLicenseNumber ?: "" },
            placeOfSupply = sale.placeOfSupply.ifBlank { resolvedCust?.placeOfSupply ?: settings.placeOfSupply },
            taxType = taxType,
            items = items,
            hsnRows = buildInvoiceHsnRows(items, taxType),
            totalQty = items.sumOf { it.quantity },
            totalDiscount = totalDiscount,
            taxableAmount = taxableAmt,
            cgstAmount = cgstAmt,
            sgstAmount = sgstAmt,
            igstAmount = igstAmt,
            totalTax = totalTax,
            totalAmount = totalAmount,
            amountPaid = amountPaid,
            outstanding = outstanding,
            paymentStatus = paymentStatus,
            paymentMethod = sale.paymentMethod.ifBlank { "Cash" },
            bankName = settings.bankName,
            bankBranch = settings.bankBranch,
            bankAccountNumber = settings.bankAccountNumber,
            bankIfsc = settings.bankIfsc,
            upiId = settings.upiId,
            invoiceTerms = settings.invoiceTerms.ifBlank {
                "Goods once sold will not be taken back.\nOur responsibility ceases as soon as goods leave our premises."
            },
            upiPayableAmount = if (outstanding > 0.0) outstanding else totalAmount
        )
    }

    fun normalizePurchaseToInvoice(
        purchase: Purchase,
        settings: StoreSettings,
        suppliers: List<Supplier>,
        products: List<Product>,
        batches: List<Batch>
    ): NormalizedInvoice {
        val supp = suppliers.find { it.id == purchase.supplierId }
        val prodMap = products.associateBy { it.id }
        val batchByNo = batches.associateBy { "${it.productId}::${it.batchNumber}" }
        val taxType = GstTaxType.fromCode(purchase.taxType)

        val items = purchase.items.mapIndexed { idx, it ->
            val prod = prodMap[it.productId]
            val batch = batchByNo["${it.productId}::${it.batchNumber}"]
            val qty = max(1, it.quantity)
            val rate = GstTaxEngine.cleanMoney(it.purchasePrice)
            val mrp = GstTaxEngine.cleanMoney(
                when {
                    it.mrp > 0.0 -> it.mrp
                    it.sellingPrice > 0.0 -> it.sellingPrice
                    (batch?.sellingPrice ?: 0.0) > 0.0 -> batch?.sellingPrice ?: 0.0
                    (prod?.sellingPrice ?: 0.0) > 0.0 -> prod?.sellingPrice ?: 0.0
                    else -> rate
                }
            )
            val discPct = it.discountPercent.coerceIn(0.0, 100.0)
            val discAmt = if (it.discountAmount > 0.0) {
                GstTaxEngine.cleanMoney(it.discountAmount)
            } else {
                GstTaxEngine.cleanMoney((qty * rate * discPct) / 100.0)
            }
            val subtotal = GstTaxEngine.cleanMoney(
                if (it.subtotal > 0.0) it.subtotal else (qty * rate - discAmt).coerceAtLeast(0.0)
            )
            val hsn = GstTaxEngine.sanitizeHsn(it.hsnCode.ifBlank { prod?.hsnCode ?: "" }).ifBlank { "3004" }
            val gstRate = if (it.gstRate > 0.0 || (it.taxAmount == 0.0 && it.taxableAmount > 0.0)) {
                it.gstRate
            } else {
                prod?.taxRate ?: settings.taxRate
            }
            val computed = GstTaxEngine.calculateInclusiveLine(
                grossAmount = subtotal,
                gstRate = gstRate,
                quantity = qty,
                hsnCode = hsn,
                taxType = taxType
            )
            NormalizedInvoiceItem(
                srNo = idx + 1,
                productName = it.productName.ifBlank { prod?.name ?: "Medicine" },
                batchNumber = it.batchNumber.ifBlank { batch?.batchNumber ?: "—" },
                mfgDate = if (it.mfgDate > 0L) it.mfgDate else (batch?.mfgDate ?: 0L),
                expiryDate = if (it.expiryDate > 0L) it.expiryDate else (batch?.expiryDate ?: 0L),
                hsnCode = hsn,
                quantity = qty,
                unit = it.unit.ifBlank { prod?.unit ?: "PCS" },
                mrp = mrp,
                rate = rate,
                discountPercent = discPct,
                discountAmount = discAmt,
                gstRate = gstRate,
                taxableAmount = GstTaxEngine.cleanMoney(if (it.taxableAmount > 0.0) it.taxableAmount else computed.taxableAmount),
                cgstAmount = GstTaxEngine.cleanMoney(if (it.taxAmount > 0.0) it.cgstAmount else computed.cgstAmount),
                sgstAmount = GstTaxEngine.cleanMoney(if (it.taxAmount > 0.0) it.sgstAmount else computed.sgstAmount),
                igstAmount = GstTaxEngine.cleanMoney(if (it.taxAmount > 0.0) it.igstAmount else computed.igstAmount),
                taxAmount = GstTaxEngine.cleanMoney(if (it.taxAmount > 0.0) it.taxAmount else computed.taxAmount),
                subtotal = subtotal
            )
        }

        val totalAmount = GstTaxEngine.cleanMoney(
            if (purchase.totalAmount > 0.0) purchase.totalAmount else items.sumOf { it.subtotal }
        )
        val amountPaid = GstTaxEngine.cleanMoney(purchase.amountPaid)
        val outstanding = GstTaxEngine.cleanMoney(
            if (purchase.outstanding > 0.0) purchase.outstanding else (totalAmount - amountPaid).coerceAtLeast(0.0)
        )
        val paymentStatus = when {
            outstanding <= 0.0 -> "PAID"
            amountPaid > 0.0 -> "PARTIAL"
            else -> "UNPAID"
        }
        val totalDiscount = GstTaxEngine.cleanMoney(
            if (purchase.totalDiscount > 0.0) purchase.totalDiscount else items.sumOf { it.discountAmount }
        )
        val taxableAmt = GstTaxEngine.cleanMoney(
            if (purchase.taxableAmount > 0.0) purchase.taxableAmount else items.sumOf { it.taxableAmount }
        )
        val cgstAmt = GstTaxEngine.cleanMoney(if (purchase.cgstAmount > 0.0) purchase.cgstAmount else items.sumOf { it.cgstAmount })
        val sgstAmt = GstTaxEngine.cleanMoney(if (purchase.sgstAmount > 0.0) purchase.sgstAmount else items.sumOf { it.sgstAmount })
        val igstAmt = GstTaxEngine.cleanMoney(if (purchase.igstAmount > 0.0) purchase.igstAmount else items.sumOf { it.igstAmount })
        val totalTax = GstTaxEngine.cleanMoney(if (purchase.totalTax > 0.0) purchase.totalTax else (cgstAmt + sgstAmt + igstAmt))

        val resolvedSupp = supp ?: suppliers.find {
            purchase.supplierName.isNotBlank() && it.name.trim().equals(purchase.supplierName.trim(), ignoreCase = true)
        }
        return NormalizedInvoice(
            kind = InvoiceKind.PURCHASE,
            docId = purchase.id,
            titleBadge = "PURCHASE TAX INVOICE",
            partyHeading = "Supplier / Distributor Detail",
            copyLabel = when (paymentStatus) {
                "PAID" -> "PAID PURCHASE BILL"
                "PARTIAL" -> "PARTIAL UDHAR BILL"
                else -> "CREDIT / UDHAR BILL"
            },
            invoiceNumber = purchase.invoiceNumber.ifBlank { purchase.id.takeLast(6).uppercase().ifBlank { "PUR" } },
            invoiceDateMs = when {
                purchase.purchaseDate > 0L -> purchase.purchaseDate
                purchase.timestamp > 0L -> purchase.timestamp
                else -> System.currentTimeMillis()
            },
            storeName = settings.storeName.ifBlank { "PharmacyOS Medicals" },
            storeLegalName = settings.legalName,
            storeAddress = settings.address,
            storePhone = settings.phone,
            storeEmail = settings.email,
            storeGstin = settings.gstin,
            storeDlNo = settings.drugLicenseNumber,
            storeTagline = settings.tagline.ifBlank { "Inward Distributor Stock & GST Purchase Record" },
            partyId = purchase.supplierId.ifBlank { resolvedSupp?.id ?: "" },
            partyName = purchase.supplierName.ifBlank { resolvedSupp?.name ?: "General Supplier" },
            partyContactPerson = purchase.supplierContactPerson.ifBlank { resolvedSupp?.contactPerson ?: "" },
            partyAddress = purchase.supplierAddress.ifBlank { resolvedSupp?.address ?: "" },
            partyPhone = purchase.supplierPhone.ifBlank { resolvedSupp?.phone ?: "" },
            partyGstin = purchase.supplierGstin.ifBlank { resolvedSupp?.gstin ?: "" },
            partyDlNo = purchase.supplierDlNo.ifBlank { resolvedSupp?.drugLicenseNumber ?: "" },
            placeOfSupply = purchase.placeOfSupply.ifBlank { resolvedSupp?.placeOfSupply ?: settings.placeOfSupply },
            taxType = taxType,
            items = items,
            hsnRows = buildInvoiceHsnRows(items, taxType),
            totalQty = items.sumOf { it.quantity },
            totalDiscount = totalDiscount,
            taxableAmount = taxableAmt,
            cgstAmount = cgstAmt,
            sgstAmount = sgstAmt,
            igstAmount = igstAmt,
            totalTax = totalTax,
            totalAmount = totalAmount,
            amountPaid = amountPaid,
            outstanding = outstanding,
            paymentStatus = paymentStatus,
            paymentMethod = purchase.paymentMethod.ifBlank { if (paymentStatus == "UNPAID") "Credit (Udhar)" else "Bank Transfer" },
            bankName = settings.bankName,
            bankBranch = settings.bankBranch,
            bankAccountNumber = settings.bankAccountNumber,
            bankIfsc = settings.bankIfsc,
            upiId = settings.upiId,
            invoiceTerms = settings.invoiceTerms.ifBlank {
                "Verified against supplier tax invoice.\nRetained for GSTR-2B Input Tax Credit & drug compliance."
            },
            upiPayableAmount = if (outstanding > 0.0) outstanding else totalAmount
        )
    }

    private fun wrapText(text: String, paint: Paint, maxWidth: Float): List<String> {
        val clean = text.trim()
        if (clean.isEmpty()) return listOf("")
        val result = mutableListOf<String>()
        for (paragraph in clean.split("\n")) {
            val words = paragraph.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (words.isEmpty()) {
                result.add("")
                continue
            }
            var current = StringBuilder()
            for (w in words) {
                val candidate = if (current.isEmpty()) w else "$current $w"
                if (paint.measureText(candidate) <= maxWidth) {
                    current = StringBuilder(candidate)
                } else {
                    if (current.isNotEmpty()) result.add(current.toString())
                    if (paint.measureText(w) <= maxWidth) {
                        current = StringBuilder(w)
                    } else {
                        var chunk = StringBuilder()
                        for (ch in w) {
                            if (paint.measureText(chunk.toString() + ch) > maxWidth && chunk.isNotEmpty()) {
                                result.add(chunk.toString())
                                chunk = StringBuilder(ch.toString())
                            } else {
                                chunk.append(ch)
                            }
                        }
                        current = chunk
                    }
                }
            }
            if (current.isNotEmpty()) result.add(current.toString())
        }
        return if (result.isEmpty()) listOf("") else result
    }

    suspend fun generateTaxInvoicePdfFile(context: Context, inv: NormalizedInvoice): Result<File> =
        withContext(Dispatchers.IO) {
            try {
                val exportsDir = File(context.filesDir, EXPORTS_DIR_NAME).apply { mkdirs() }
                val safeNo = inv.invoiceNumber.replace(Regex("[^a-zA-Z0-9_-]+"), "_")
                val prefix = if (inv.kind == InvoiceKind.PURCHASE) "Purchase" else "Invoice"
                val file = File(exportsDir, "$prefix-$safeNo.pdf")

                val greenColor = Color.rgb(45, 106, 46)
                val lightGreenColor = Color.rgb(240, 247, 241)
                val inkColor = Color.rgb(18, 28, 20)
                val mutedColor = Color.rgb(80, 95, 84)

                val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
                val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    color = greenColor
                    strokeWidth = 0.9f
                }
                val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = greenColor
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    textSize = 16f
                }
                val boldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = inkColor
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    textSize = 8f
                }
                val regularPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = inkColor
                    typeface = Typeface.DEFAULT
                    textSize = 7.6f
                }
                val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = mutedColor
                    typeface = Typeface.DEFAULT
                    textSize = 7.4f
                }

                val upiUri = buildUpiPaymentUri(inv.upiId, inv.storeName, inv.upiPayableAmount, inv.invoiceNumber)
                val qrBmp = if (upiUri.isNotBlank()) generateQrBitmap(upiUri, 200) else null

                val pdf = PdfDocument()
                var pageIndex = 1
                var page = pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageIndex).create())
                var canvas: Canvas = page.canvas
                var y = 28f

                fun newPage() {
                    pdf.finishPage(page)
                    pageIndex++
                    page = pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageIndex).create())
                    canvas = page.canvas
                    y = 28f
                }

                // Store badge
                fillPaint.color = greenColor
                canvas.drawRoundRect(RectF(MARGIN_X, y, MARGIN_X + 34f, y + 34f), 6f, 6f, fillPaint)
                fillPaint.color = Color.WHITE
                canvas.drawRect(MARGIN_X + 13.5f, y + 6f, MARGIN_X + 20.5f, y + 28f, fillPaint)
                canvas.drawRect(MARGIN_X + 6f, y + 13.5f, MARGIN_X + 28f, y + 20.5f, fillPaint)

                canvas.drawText(inv.storeName, MARGIN_X + 42f, y + 14f, titlePaint)
                val contactLine = listOfNotNull(
                    inv.storeAddress.takeIf { it.isNotBlank() },
                    inv.storePhone.takeIf { it.isNotBlank() }?.let { "Ph: $it" }
                ).joinToString("  |  ").ifBlank { inv.storeLegalName }
                val addrLines = wrapText(contactLine, mutedPaint, CONTENT_WIDTH - 46f)
                var addrY = y + 26f
                for (ln in addrLines) {
                    canvas.drawText(ln, MARGIN_X + 42f, addrY, mutedPaint)
                    addrY += 10f
                }
                y = max(y + 38f, addrY + 2f)

                // Tagline strip
                strokePaint.strokeWidth = 1.2f
                canvas.drawLine(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y, strokePaint)
                val tagPaint = Paint(regularPaint).apply {
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.ITALIC)
                    textAlign = Paint.Align.CENTER
                    textSize = 8.2f
                }
                canvas.drawText(inv.storeTagline, PAGE_WIDTH / 2f, y + 11.5f, tagPaint)
                y += 16f
                canvas.drawLine(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y, strokePaint)
                y += 4f

                // Banner Box
                strokePaint.strokeWidth = 0.9f
                fillPaint.color = lightGreenColor
                canvas.drawRect(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + 30f, fillPaint)
                canvas.drawRect(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + 30f, strokePaint)

                boldPaint.textSize = 8f
                boldPaint.color = inkColor
                canvas.drawText("GSTIN: ${inv.storeGstin.ifBlank { "—" }}", MARGIN_X + 7f, y + 12f, boldPaint)
                if (inv.storeDlNo.isNotBlank()) {
                    regularPaint.textSize = 7.4f
                    canvas.drawText("DL No: ${inv.storeDlNo}", MARGIN_X + 7f, y + 23f, regularPaint)
                }

                val badgePaint = Paint(titlePaint).apply {
                    textSize = 11.5f
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText(inv.titleBadge, PAGE_WIDTH / 2f, y + 18.5f, badgePaint)

                val rightHdrPaint = Paint(boldPaint).apply {
                    textSize = 7.4f
                    textAlign = Paint.Align.RIGHT
                }
                canvas.drawText(inv.copyLabel, MARGIN_X + CONTENT_WIDTH - 7f, y + 17.5f, rightHdrPaint)
                y += 30f

                // Party & Invoice meta
                val splitX = MARGIN_X + CONTENT_WIDTH * 0.54f
                fillPaint.color = lightGreenColor
                canvas.drawRect(MARGIN_X, y, splitX, y + 15f, fillPaint)
                canvas.drawRect(splitX, y, MARGIN_X + CONTENT_WIDTH, y + 15f, fillPaint)
                canvas.drawRect(MARGIN_X, y, splitX, y + 15f, strokePaint)
                canvas.drawRect(splitX, y, MARGIN_X + CONTENT_WIDTH, y + 15f, strokePaint)

                val subHdrPaint = Paint(boldPaint).apply { textAlign = Paint.Align.CENTER; textSize = 7.8f }
                canvas.drawText(inv.partyHeading, MARGIN_X + (splitX - MARGIN_X) / 2f, y + 10.5f, subHdrPaint)
                canvas.drawText("Invoice Details", splitX + (MARGIN_X + CONTENT_WIDTH - splitX) / 2f, y + 10.5f, subHdrPaint)
                y += 15f

                val leftFields = buildList {
                    add("M/S" to inv.partyName)
                    if (inv.partyContactPerson.isNotBlank()) add("C.Person" to inv.partyContactPerson)
                    if (inv.partyAddress.isNotBlank()) add("Address" to inv.partyAddress)
                    if (inv.partyPhone.isNotBlank()) add("Phone" to inv.partyPhone)
                    if (inv.partyGstin.isNotBlank()) add("GSTIN" to inv.partyGstin)
                    if (inv.partyDlNo.isNotBlank()) add("DL No." to inv.partyDlNo)
                    if (inv.placeOfSupply.isNotBlank()) add("Place" to inv.placeOfSupply)
                }
                val metaContentY = y
                var ly = metaContentY + 12f
                boldPaint.textSize = 7.4f
                regularPaint.textSize = 7.4f
                for ((k, v) in leftFields) {
                    canvas.drawText(k, MARGIN_X + 6f, ly, mutedPaint)
                    val wrapped = wrapText(v, regularPaint, splitX - MARGIN_X - 66f)
                    for (ln in wrapped) {
                        canvas.drawText(ln, MARGIN_X + 58f, ly, regularPaint)
                        ly += 10f
                    }
                    ly += 1.5f
                }

                var ry = metaContentY + 12f
                val dueSuffix = if (inv.outstanding > 0.0) " (Due Rs. ${formatMoney(inv.outstanding)})" else ""
                val rightFields = listOf(
                    "Invoice No." to inv.invoiceNumber,
                    "Date" to formatDate(inv.invoiceDateMs),
                    "Pay Mode" to inv.paymentMethod,
                    "Status" to "${inv.paymentStatus}$dueSuffix",
                    "Paid Amt" to "Rs. ${formatMoney(inv.amountPaid)}"
                )
                for ((k, v) in rightFields) {
                    canvas.drawText(k, splitX + 7f, ry, mutedPaint)
                    val wrapped = wrapText(v, boldPaint, MARGIN_X + CONTENT_WIDTH - splitX - 70f)
                    for (ln in wrapped) {
                        canvas.drawText(ln, splitX + 62f, ry, boldPaint)
                        ry += 10f
                    }
                    ry += 2f
                }

                val metaBottom = max(max(ly + 4f, ry + 4f), metaContentY + 72f)
                canvas.drawRect(MARGIN_X, metaContentY, splitX, metaBottom, strokePaint)
                canvas.drawRect(splitX, metaContentY, MARGIN_X + CONTENT_WIDTH, metaBottom, strokePaint)
                y = metaBottom + 6f

                // Itemized Table
                data class ColDef(val title: String, val w: Float, val align: Paint.Align)
                val cols = listOf(
                    ColDef("Sr", 22f, Paint.Align.CENTER),
                    ColDef("Name of Product", 118f, Paint.Align.LEFT),
                    ColDef("Batch", 50f, Paint.Align.CENTER),
                    ColDef("MFG", 42f, Paint.Align.CENTER),
                    ColDef("Exp", 42f, Paint.Align.CENTER),
                    ColDef("HSN", 40f, Paint.Align.CENTER),
                    ColDef("Qty", 46f, Paint.Align.CENTER),
                    ColDef("MRP", 42f, Paint.Align.RIGHT),
                    ColDef("Rate", 42f, Paint.Align.RIGHT),
                    ColDef("Disc%", 35f, Paint.Align.RIGHT),
                    ColDef("Taxable", 60f, Paint.Align.RIGHT)
                )

                fun drawTableHeader() {
                    fillPaint.color = lightGreenColor
                    canvas.drawRect(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + 19f, fillPaint)
                    canvas.drawRect(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + 19f, strokePaint)
                    val hdrP = Paint(boldPaint).apply { color = greenColor; textSize = 7.1f }
                    var cx = MARGIN_X
                    for (c in cols) {
                        canvas.drawLine(cx, y, cx, y + 19f, strokePaint)
                        hdrP.textAlign = c.align
                        val tx = when (c.align) {
                            Paint.Align.CENTER -> cx + c.w / 2f
                            Paint.Align.RIGHT -> cx + c.w - 3.5f
                            else -> cx + 3.5f
                        }
                        canvas.drawText(c.title, tx, y + 12.5f, hdrP)
                        cx += c.w
                    }
                    y += 19f
                }

                drawTableHeader()

                val cellP = Paint(regularPaint).apply { textSize = 7.1f }
                for (it in inv.items) {
                    val nameLines = wrapText(it.productName, cellP, cols[1].w - 7f)
                    val rowH = max(16f, nameLines.size * 9.5f + 6f)
                    if (y + rowH > 720f) {
                        newPage()
                        drawTableHeader()
                    }
                    canvas.drawRect(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + rowH, strokePaint)
                    val cellVals = listOf(
                        it.srNo.toString(),
                        "",
                        it.batchNumber,
                        formatMonthYear(it.mfgDate),
                        formatMonthYear(it.expiryDate),
                        it.hsnCode,
                        "${it.quantity} ${it.unit.take(4)}",
                        formatMoney(it.mrp),
                        formatMoney(it.rate),
                        if (it.discountPercent > 0.0) String.format(Locale.US, "%.1f", it.discountPercent) else "—",
                        formatMoney(it.taxableAmount)
                    )
                    var cx = MARGIN_X
                    cols.forEachIndexed { idx, col ->
                        if (idx > 0) canvas.drawLine(cx, y, cx, y + rowH, strokePaint)
                        cellP.textAlign = col.align
                        val tx = when (col.align) {
                            Paint.Align.CENTER -> cx + col.w / 2f
                            Paint.Align.RIGHT -> cx + col.w - 3.5f
                            else -> cx + 3.5f
                        }
                        if (idx == 1) {
                            var ny = y + 11f
                            for (ln in nameLines) {
                                canvas.drawText(ln, tx, ny, cellP)
                                ny += 9.5f
                            }
                        } else {
                            canvas.drawText(cellVals[idx], tx, y + 11f, cellP)
                        }
                        cx += col.w
                    }
                    y += rowH
                }

                // GST summary line inside table
                if (inv.taxType != GstTaxType.NO_GST && inv.totalTax > 0.0) {
                    if (y + 18f > 740f) newPage()
                    canvas.drawRect(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + 16f, strokePaint)
                    val taxLabel = if (inv.taxType == GstTaxType.INTER_STATE) "IGST Total" else "CGST + SGST"
                    val taxVal = if (inv.taxType == GstTaxType.INTER_STATE) {
                        formatMoney(inv.igstAmount)
                    } else {
                        "${formatMoney(inv.cgstAmount)} + ${formatMoney(inv.sgstAmount)} = ${formatMoney(inv.totalTax)}"
                    }
                    canvas.drawText(taxLabel, MARGIN_X + 75f, y + 11f, boldPaint)
                    val rBold = Paint(boldPaint).apply { textAlign = Paint.Align.RIGHT }
                    canvas.drawText(taxVal, MARGIN_X + CONTENT_WIDTH - 4f, y + 11f, rBold)
                    y += 16f
                }

                // Total Row
                fillPaint.color = lightGreenColor
                canvas.drawRect(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + 19f, fillPaint)
                canvas.drawRect(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + 19f, strokePaint)
                boldPaint.textSize = 8f
                canvas.drawText("Total", MARGIN_X + 220f, y + 13f, boldPaint)
                val qtyCenterX = MARGIN_X + cols.take(6).sumOf { it.w.toDouble() }.toFloat() + cols[6].w / 2f
                val qtyP = Paint(boldPaint).apply { textAlign = Paint.Align.CENTER }
                canvas.drawText(inv.totalQty.toString(), qtyCenterX, y + 13f, qtyP)
                if (inv.totalDiscount > 0.0) {
                    val discRightX = MARGIN_X + cols.take(10).sumOf { it.w.toDouble() }.toFloat() - 3.5f
                    val discP = Paint(boldPaint).apply { textAlign = Paint.Align.RIGHT }
                    canvas.drawText(formatMoney(inv.totalDiscount), discRightX, y + 13f, discP)
                }
                val totP = Paint(boldPaint).apply {
                    textAlign = Paint.Align.RIGHT
                    color = greenColor
                    textSize = 8.4f
                }
                canvas.drawText("Rs. ${formatMoney(inv.totalAmount)}", MARGIN_X + CONTENT_WIDTH - 4f, y + 13f, totP)
                y += 19f

                // Total in words
                val wordsText = numberToIndianWords(inv.totalAmount)
                val wordLines = wrapText(wordsText, boldPaint, CONTENT_WIDTH - 20f)
                val wordsH = max(26f, 16f + wordLines.size * 10f)
                canvas.drawRect(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + wordsH, strokePaint)
                canvas.drawText("Total in words", MARGIN_X + 6f, y + 10.5f, mutedPaint)
                val eoeP = Paint(mutedPaint).apply { textAlign = Paint.Align.RIGHT }
                canvas.drawText("(E & O.E.)", MARGIN_X + CONTENT_WIDTH - 6f, y + 10.5f, eoeP)
                var wy = y + 21f
                for (ln in wordLines) {
                    canvas.drawText(ln, MARGIN_X + 6f, wy, boldPaint)
                    wy += 10f
                }
                y += wordsH + 5f

                // HSN Tax Summary Table
                if (inv.hsnRows.isNotEmpty()) {
                    if (y + 70f > 780f) newPage()
                    val hCols = if (inv.taxType == GstTaxType.INTER_STATE) {
                        listOf(
                            ColDef("HSN / SAC", 190f, Paint.Align.LEFT),
                            ColDef("Taxable Value", 100f, Paint.Align.RIGHT),
                            ColDef("IGST %", 69f, Paint.Align.RIGHT),
                            ColDef("IGST Amt", 90f, Paint.Align.RIGHT),
                            ColDef("Total Tax", 90f, Paint.Align.RIGHT)
                        )
                    } else {
                        listOf(
                            ColDef("HSN / SAC", 150f, Paint.Align.LEFT),
                            ColDef("Taxable Value", 89f, Paint.Align.RIGHT),
                            ColDef("CGST", 102f, Paint.Align.RIGHT),
                            ColDef("SGST", 102f, Paint.Align.RIGHT),
                            ColDef("Total Tax", 96f, Paint.Align.RIGHT)
                        )
                    }

                    fillPaint.color = lightGreenColor
                    canvas.drawRect(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + 18f, fillPaint)
                    canvas.drawRect(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + 18f, strokePaint)
                    val hHdrP = Paint(boldPaint).apply { color = greenColor; textSize = 7.3f }
                    var hx = MARGIN_X
                    for (hc in hCols) {
                        hHdrP.textAlign = hc.align
                        val tx = if (hc.align == Paint.Align.RIGHT) hx + hc.w - 5f else hx + 5f
                        canvas.drawText(hc.title, tx, y + 12f, hHdrP)
                        hx += hc.w
                    }
                    y += 18f

                    val hCellP = Paint(regularPaint).apply { textSize = 7.3f }
                    for (hr in inv.hsnRows.take(6)) {
                        canvas.drawRect(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + 15.5f, strokePaint)
                        val vals = if (inv.taxType == GstTaxType.INTER_STATE) {
                            listOf(hr.hsnCode, formatMoney(hr.taxableAmount), "${hr.gstRate}%", formatMoney(hr.igstAmount), formatMoney(hr.taxAmount))
                        } else {
                            listOf(
                                hr.hsnCode,
                                formatMoney(hr.taxableAmount),
                                "${String.format(Locale.US, "%.1f", hr.gstRate / 2.0)}% (${formatMoney(hr.cgstAmount)})",
                                "${String.format(Locale.US, "%.1f", hr.gstRate / 2.0)}% (${formatMoney(hr.sgstAmount)})",
                                formatMoney(hr.taxAmount)
                            )
                        }
                        var cx = MARGIN_X
                        hCols.forEachIndexed { idx, hc ->
                            if (idx > 0) canvas.drawLine(cx, y, cx, y + 15.5f, strokePaint)
                            hCellP.textAlign = hc.align
                            val tx = if (hc.align == Paint.Align.RIGHT) cx + hc.w - 5f else cx + 5f
                            canvas.drawText(vals[idx], tx, y + 10.8f, hCellP)
                            cx += hc.w
                        }
                        y += 15.5f
                    }

                    canvas.drawRect(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + 16f, strokePaint)
                    val taxWordLines = wrapText("Total Tax in words: ${numberToIndianWords(inv.totalTax)}", boldPaint, CONTENT_WIDTH - 12f)
                    canvas.drawText(taxWordLines.firstOrNull() ?: "", MARGIN_X + 5f, y + 11f, boldPaint)
                    y += 22f
                }

                // Footer: Bank + QR + Signatory
                if (y + 155f > PAGE_HEIGHT - 20f) newPage()
                val leftBoxW = CONTENT_WIDTH * 0.62f
                val rightBoxW = CONTENT_WIDTH - leftBoxW

                fillPaint.color = lightGreenColor
                canvas.drawRect(MARGIN_X, y, MARGIN_X + leftBoxW, y + 16f, fillPaint)
                canvas.drawRect(MARGIN_X + leftBoxW, y, MARGIN_X + CONTENT_WIDTH, y + 16f, fillPaint)
                canvas.drawRect(MARGIN_X, y, MARGIN_X + leftBoxW, y + 16f, strokePaint)
                canvas.drawRect(MARGIN_X + leftBoxW, y, MARGIN_X + CONTENT_WIDTH, y + 16f, strokePaint)

                val fHdrP = Paint(boldPaint).apply { textAlign = Paint.Align.CENTER; textSize = 7.4f }
                canvas.drawText("Bank & UPI Payment Details", MARGIN_X + leftBoxW / 2f, y + 11f, fHdrP)
                fHdrP.textSize = 6.8f
                canvas.drawText("Certified particulars are true & correct", MARGIN_X + leftBoxW + rightBoxW / 2f, y + 11f, fHdrP)
                y += 16f

                val bankBodyH = 82f
                canvas.drawRect(MARGIN_X, y, MARGIN_X + leftBoxW, y + bankBodyH, strokePaint)
                canvas.drawRect(MARGIN_X + leftBoxW, y, MARGIN_X + CONTENT_WIDTH, y + bankBodyH, strokePaint)

                var by = y + 14f
                val bankPairs = listOf(
                    "Bank" to inv.bankName.ifBlank { "—" },
                    "Branch" to inv.bankBranch.ifBlank { "—" },
                    "Acc. No" to inv.bankAccountNumber.ifBlank { "—" },
                    "IFSC" to inv.bankIfsc.ifBlank { "—" },
                    "UPI ID" to inv.upiId.ifBlank { "—" }
                )
                for ((k, v) in bankPairs) {
                    canvas.drawText(k, MARGIN_X + 6f, by, mutedPaint)
                    canvas.drawText(v.take(30), MARGIN_X + 52f, by, regularPaint)
                    by += 13f
                }

                if (qrBmp != null) {
                    val qrSize = 56
                    val qrLeft = (MARGIN_X + leftBoxW - qrSize - 10f).toInt()
                    val qrTop = (y + 6f).toInt()
                    canvas.drawBitmap(qrBmp, null, Rect(qrLeft, qrTop, qrLeft + qrSize, qrTop + qrSize), null)
                    val qrCapP = Paint(boldPaint).apply { textAlign = Paint.Align.CENTER; textSize = 6.8f }
                    canvas.drawText("Pay using UPI", qrLeft + qrSize / 2f, qrTop + qrSize + 10f, qrCapP)
                }

                val forStoreP = Paint(boldPaint).apply { textAlign = Paint.Align.CENTER; textSize = 8.2f }
                canvas.drawText("For ${inv.storeName}", MARGIN_X + leftBoxW + rightBoxW / 2f, y + 18f, forStoreP)
                y += bankBodyH

                // Terms & Signature
                val termLines = wrapText(inv.invoiceTerms, regularPaint, leftBoxW - 14f)
                val termsBodyH = max(44f, 14f + termLines.size * 10f)
                fillPaint.color = lightGreenColor
                canvas.drawRect(MARGIN_X, y, MARGIN_X + leftBoxW, y + 15f, fillPaint)
                canvas.drawRect(MARGIN_X, y, MARGIN_X + leftBoxW, y + 15f, strokePaint)
                val tHdrP = Paint(boldPaint).apply { textAlign = Paint.Align.CENTER; textSize = 7.3f }
                canvas.drawText("Terms and Conditions", MARGIN_X + leftBoxW / 2f, y + 10.5f, tHdrP)
                canvas.drawRect(MARGIN_X, y + 15f, MARGIN_X + leftBoxW, y + 15f + termsBodyH, strokePaint)

                var ty = y + 26f
                for (ln in termLines) {
                    canvas.drawText(ln, MARGIN_X + 6f, ty, regularPaint)
                    ty += 10f
                }

                canvas.drawRect(MARGIN_X + leftBoxW, y, MARGIN_X + CONTENT_WIDTH, y + 15f + termsBodyH, strokePaint)
                canvas.drawText("Authorised Signatory", MARGIN_X + leftBoxW + rightBoxW / 2f, y + 15f + termsBodyH - 7f, tHdrP)
                y += 15f + termsBodyH

                canvas.drawRect(MARGIN_X, y, MARGIN_X + leftBoxW, y + 19f, strokePaint)
                canvas.drawText("Customer / Receiver Signature", MARGIN_X + 6f, y + 12.5f, boldPaint)
                canvas.drawRect(MARGIN_X + leftBoxW, y, MARGIN_X + CONTENT_WIDTH, y + 19f, strokePaint)
                val genP = Paint(mutedPaint).apply { textAlign = Paint.Align.CENTER; textSize = 7f }
                canvas.drawText("Generated via PharmacyOS", MARGIN_X + leftBoxW + rightBoxW / 2f, y + 12.5f, genP)
                y += 30f

                canvas.drawText("Thanks for your business! We look forward to serving you again soon.", MARGIN_X, y, mutedPaint)

                pdf.finishPage(page)
                FileOutputStream(file).use { out -> pdf.writeTo(out) }
                pdf.close()

                Result.success(file)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun saveInvoiceToDownloads(context: Context, file: File): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, file.name)
                        put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                        put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/PharmacyOS")
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                    val resolver = context.contentResolver
                    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: return@withContext Result.failure(IllegalStateException("Unable to access Downloads folder"))
                    resolver.openOutputStream(uri)?.use { out ->
                        FileInputStream(file).use { input -> input.copyTo(out) }
                    }
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                }
                Result.success(file.name)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    fun getShareUri(context: Context, file: File): Uri {
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    suspend fun shareTaxInvoicePdf(context: Context, inv: NormalizedInvoice): Result<Unit> {
        val fileResult = generateTaxInvoicePdfFile(context, inv)
        val file = fileResult.getOrElse { return Result.failure(it) }
        return try {
            val uri = getShareUri(context, file)
            val summary = "${inv.storeName} — ${inv.titleBadge}\n" +
                "Invoice No: ${inv.invoiceNumber} | Date: ${formatDate(inv.invoiceDateMs)}\n" +
                "Party: ${inv.partyName}\n" +
                "Total: Rs. ${formatMoney(inv.totalAmount)} | Paid: Rs. ${formatMoney(inv.amountPaid)}" +
                if (inv.outstanding > 0.0) " | Due: Rs. ${formatMoney(inv.outstanding)}" else ""
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "${inv.storeName} ${inv.invoiceNumber}")
                putExtra(Intent.EXTRA_TEXT, summary)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, "Share ${inv.invoiceNumber} PDF").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun printTaxInvoice(context: Context, inv: NormalizedInvoice): Result<Unit> {
        val fileResult = generateTaxInvoicePdfFile(context, inv)
        val file = fileResult.getOrElse { return Result.failure(it) }
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
            ?: return Result.failure(IllegalStateException("Print service unavailable on this device"))
        return try {
            val jobName = "${inv.storeName} - ${inv.invoiceNumber}"
            val adapter = object : PrintDocumentAdapter() {
                override fun onLayout(
                    oldAttributes: PrintAttributes?,
                    newAttributes: PrintAttributes,
                    cancellationSignal: CancellationSignal?,
                    callback: LayoutResultCallback,
                    extras: Bundle?
                ) {
                    if (cancellationSignal?.isCanceled == true) {
                        callback.onLayoutCancelled()
                        return
                    }
                    val info = PrintDocumentInfo.Builder(file.name)
                        .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                        .build()
                    callback.onLayoutFinished(info, true)
                }

                override fun onWrite(
                    pages: Array<out PageRange>?,
                    destination: ParcelFileDescriptor,
                    cancellationSignal: CancellationSignal?,
                    callback: WriteResultCallback
                ) {
                    if (cancellationSignal?.isCanceled == true) {
                        callback.onWriteCancelled()
                        return
                    }
                    try {
                        FileInputStream(file).use { input ->
                            FileOutputStream(destination.fileDescriptor).use { output ->
                                input.copyTo(output)
                            }
                        }
                        callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                    } catch (e: Exception) {
                        callback.onWriteFailed(e.message ?: "Failed to stream invoice PDF to printer")
                    }
                }
            }
            val attrs = PrintAttributes.Builder()
                .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                .build()
            printManager.print(jobName, adapter, attrs)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
