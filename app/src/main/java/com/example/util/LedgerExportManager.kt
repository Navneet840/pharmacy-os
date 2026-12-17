package com.example.util

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
import com.example.domain.models.AdminPharmacySummary
import com.example.domain.models.AdminStats
import com.example.domain.models.Customer
import com.example.domain.models.CustomerPayment
import com.example.domain.models.ExportFileRecord
import com.example.domain.models.ExportFormat
import com.example.domain.models.ExportFormatChoice
import com.example.domain.models.ExportRow
import com.example.domain.models.ExportScope
import com.example.domain.models.ExportSnapshot
import com.example.domain.models.ExportStatusFilter
import com.example.domain.models.PlanRevenueBreakdown
import com.example.domain.models.Product
import com.example.domain.models.Purchase
import com.example.domain.models.Sale
import com.example.domain.models.StoreSettings
import com.example.domain.models.SubscriptionPayment
import com.example.domain.models.Supplier
import com.example.domain.models.SupplierPayment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

object LedgerExportManager {
    private const val TAG = "LedgerExportManager"
    private const val EXPORTS_DIR_NAME = "exports"
    private const val INDEX_FILE_NAME = "exports_index.json"

    // A4 dimensions at 72 DPI
    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN_X = 30f
    private const val CONTENT_WIDTH = PAGE_WIDTH - (MARGIN_X * 2f)

    fun buildExportSnapshot(
        scope: ExportScope,
        statusFilter: ExportStatusFilter,
        customers: List<Customer>,
        customerPayments: List<CustomerPayment>,
        suppliers: List<Supplier>,
        supplierPayments: List<SupplierPayment>,
        sales: List<Sale>,
        purchases: List<Purchase>,
        targetId: String? = null,
        targetName: String? = null,
        products: List<Product> = emptyList(),
        defaultTaxRate: Double = 12.0
    ): ExportSnapshot {
        val rawRows = mutableListOf<ExportRow>()
        val cleanTargetId = targetId?.takeIf { it.isNotBlank() }

        when (scope) {
            ExportScope.CUSTOMERS -> {
                if (cleanTargetId != null) {
                    val cust = customers.find { it.id == cleanTargetId }
                    val custSales = sales.filter { it.customerId == cleanTargetId }.sortedByDescending { it.timestamp }
                    val custPayments = customerPayments.filter { it.customerId == cleanTargetId }.sortedByDescending { it.timestamp }

                    var salesPendingTotal = 0.0
                    custSales.forEach { sale ->
                        val pending = cleanMoney((sale.totalAmount - sale.amountPaid).coerceAtLeast(0.0))
                        val isPaid = pending < 0.01
                        salesPendingTotal += pending
                        rawRows.add(
                            ExportRow(
                                section = "Customer Bills",
                                timestamp = sale.timestamp,
                                title = sale.invoiceNumber.ifBlank { "Invoice" },
                                subtitle = "${sale.paymentMethod} • Bill ₹${"%,.2f".format(sale.totalAmount)}",
                                totalAmount = cleanMoney(sale.totalAmount),
                                paidAmount = cleanMoney(sale.amountPaid),
                                pendingAmount = pending,
                                isPaid = isPaid,
                                statusText = if (isPaid) "PAID" else "PENDING",
                                reference = cust?.phone ?: ""
                            )
                        )
                    }

                    // Reconcile any opening/unbilled Khata balance not represented on invoices
                    val currentBalance = cleanMoney((cust?.balance ?: 0.0).coerceAtLeast(0.0))
                    val unbilledPending = cleanMoney((currentBalance - salesPendingTotal).coerceAtLeast(0.0))
                    if (unbilledPending >= 0.01) {
                        rawRows.add(
                            ExportRow(
                                section = "Customer Khata Balance",
                                timestamp = cust?.createdAt ?: System.currentTimeMillis(),
                                title = "Opening / Khata Due",
                                subtitle = cust?.phone?.ifBlank { "Account balance" } ?: "Account balance",
                                totalAmount = unbilledPending,
                                paidAmount = 0.0,
                                pendingAmount = unbilledPending,
                                isPaid = false,
                                statusText = "PENDING",
                                reference = cust?.address ?: ""
                            )
                        )
                    }

                    custPayments.forEach { pay ->
                        rawRows.add(
                            ExportRow(
                                section = "Customer Receipts",
                                timestamp = pay.timestamp,
                                title = "Receipt (${pay.paymentMethod})",
                                subtitle = pay.customerName.ifBlank { cust?.name ?: "Customer" },
                                totalAmount = cleanMoney(pay.amount),
                                paidAmount = cleanMoney(pay.amount),
                                pendingAmount = 0.0,
                                isPaid = true,
                                statusText = "PAID",
                                reference = pay.reference
                            )
                        )
                    }
                } else {
                    val paidByCust = customerPayments.groupBy { it.customerId }
                        .mapValues { (_, list) -> cleanMoney(list.sumOf { it.amount }) }

                    customers.sortedByDescending { it.balance }.forEach { cust ->
                        val pending = cleanMoney(cust.balance.coerceAtLeast(0.0))
                        val receiptsTotal = paidByCust[cust.id] ?: 0.0
                        val isPaid = pending < 0.01
                        rawRows.add(
                            ExportRow(
                                section = "Customer Accounts",
                                timestamp = cust.createdAt,
                                title = cust.name,
                                subtitle = cust.phone.ifBlank { cust.address.ifBlank { "No phone" } },
                                totalAmount = cleanMoney(receiptsTotal + pending),
                                paidAmount = receiptsTotal,
                                pendingAmount = pending,
                                isPaid = isPaid,
                                statusText = if (isPaid) "PAID" else "PENDING",
                                reference = cust.address
                            )
                        )
                    }

                    customerPayments.sortedByDescending { it.timestamp }.forEach { pay ->
                        rawRows.add(
                            ExportRow(
                                section = "Customer Receipts",
                                timestamp = pay.timestamp,
                                title = pay.customerName.ifBlank { "Customer Receipt" },
                                subtitle = pay.paymentMethod,
                                totalAmount = cleanMoney(pay.amount),
                                paidAmount = cleanMoney(pay.amount),
                                pendingAmount = 0.0,
                                isPaid = true,
                                statusText = "PAID",
                                reference = pay.reference
                            )
                        )
                    }
                }
            }

            ExportScope.SUPPLIERS -> {
                if (cleanTargetId != null) {
                    val supp = suppliers.find { it.id == cleanTargetId }
                    val suppPurchases = purchases.filter { it.supplierId == cleanTargetId }.sortedByDescending { it.purchaseDate }
                    val suppPayments = supplierPayments.filter { it.supplierId == cleanTargetId }.sortedByDescending { it.timestamp }

                    var purchasePendingTotal = 0.0
                    suppPurchases.forEach { pur ->
                        val pending = cleanMoney(pur.outstanding.coerceAtLeast(0.0))
                        val isPaid = pending < 0.01 || pur.paymentStatus == "PAID"
                        purchasePendingTotal += if (isPaid) 0.0 else pending
                        rawRows.add(
                            ExportRow(
                                section = "Supplier Purchase Bills",
                                timestamp = pur.purchaseDate,
                                title = pur.invoiceNumber.ifBlank { "Purchase Bill" },
                                subtitle = "${pur.paymentMethod} • Total ₹${"%,.2f".format(pur.totalAmount)}",
                                totalAmount = cleanMoney(pur.totalAmount),
                                paidAmount = cleanMoney(pur.amountPaid),
                                pendingAmount = if (isPaid) 0.0 else pending,
                                isPaid = isPaid,
                                statusText = if (isPaid) "PAID" else "PENDING",
                                reference = supp?.gstin ?: ""
                            )
                        )
                    }

                    val currentBalance = cleanMoney((supp?.balance ?: 0.0).coerceAtLeast(0.0))
                    val unbilledPending = cleanMoney((currentBalance - purchasePendingTotal).coerceAtLeast(0.0))
                    if (unbilledPending >= 0.01) {
                        rawRows.add(
                            ExportRow(
                                section = "Supplier Payable Balance",
                                timestamp = supp?.createdAt ?: System.currentTimeMillis(),
                                title = "Opening / Unbilled Payable",
                                subtitle = supp?.phone?.ifBlank { "Distributor balance" } ?: "Distributor balance",
                                totalAmount = unbilledPending,
                                paidAmount = 0.0,
                                pendingAmount = unbilledPending,
                                isPaid = false,
                                statusText = "PENDING",
                                reference = supp?.gstin ?: ""
                            )
                        )
                    }

                    suppPayments.forEach { pay ->
                        rawRows.add(
                            ExportRow(
                                section = "Supplier Payouts",
                                timestamp = pay.timestamp,
                                title = "Payout (${pay.paymentMethod})",
                                subtitle = pay.supplierName.ifBlank { supp?.name ?: "Supplier" },
                                totalAmount = cleanMoney(pay.amount),
                                paidAmount = cleanMoney(pay.amount),
                                pendingAmount = 0.0,
                                isPaid = true,
                                statusText = "PAID",
                                reference = pay.reference
                            )
                        )
                    }
                } else {
                    val paidBySupp = supplierPayments.groupBy { it.supplierId }
                        .mapValues { (_, list) -> cleanMoney(list.sumOf { it.amount }) }

                    suppliers.sortedByDescending { it.balance }.forEach { supp ->
                        val pending = cleanMoney(supp.balance.coerceAtLeast(0.0))
                        val payoutsTotal = paidBySupp[supp.id] ?: 0.0
                        val isPaid = pending < 0.01
                        rawRows.add(
                            ExportRow(
                                section = "Supplier Accounts",
                                timestamp = supp.createdAt,
                                title = supp.name,
                                subtitle = supp.phone.ifBlank { supp.gstin.ifBlank { "Distributor" } },
                                totalAmount = cleanMoney(payoutsTotal + pending),
                                paidAmount = payoutsTotal,
                                pendingAmount = pending,
                                isPaid = isPaid,
                                statusText = if (isPaid) "PAID" else "PENDING",
                                reference = supp.gstin
                            )
                        )
                    }

                    supplierPayments.sortedByDescending { it.timestamp }.forEach { pay ->
                        rawRows.add(
                            ExportRow(
                                section = "Supplier Payouts",
                                timestamp = pay.timestamp,
                                title = pay.supplierName.ifBlank { "Supplier Payout" },
                                subtitle = pay.paymentMethod,
                                totalAmount = cleanMoney(pay.amount),
                                paidAmount = cleanMoney(pay.amount),
                                pendingAmount = 0.0,
                                isPaid = true,
                                statusText = "PAID",
                                reference = pay.reference
                            )
                        )
                    }
                }
            }

            ExportScope.ALL_BILLS -> {
                val filteredSales = if (cleanTargetId != null) {
                    sales.filter { it.id == cleanTargetId || it.customerId == cleanTargetId }
                } else {
                    sales
                }
                val filteredPurchases = if (cleanTargetId != null) {
                    purchases.filter { it.id == cleanTargetId || it.supplierId == cleanTargetId }
                } else {
                    purchases
                }

                filteredSales.sortedByDescending { it.timestamp }.forEach { sale ->
                    val pending = cleanMoney((sale.totalAmount - sale.amountPaid).coerceAtLeast(0.0))
                    val isPaid = pending < 0.01
                    val saleGst = resolveSaleGst(sale, products, defaultTaxRate)
                    val saleGstSubtitle = if (saleGst.taxType == GstTaxType.NO_GST) {
                        "${sale.paymentMethod} • Non-GST"
                    } else {
                        "${sale.paymentMethod} • ${saleGst.taxType.label} ₹${"%,.2f".format(saleGst.taxTotal)}"
                    }
                    rawRows.add(
                        ExportRow(
                            section = "Sales Bills",
                            timestamp = sale.timestamp,
                            title = "${sale.invoiceNumber} • ${sale.customerName}",
                            subtitle = saleGstSubtitle,
                            totalAmount = cleanMoney(sale.totalAmount),
                            paidAmount = cleanMoney(sale.amountPaid),
                            pendingAmount = pending,
                            isPaid = isPaid,
                            statusText = if (isPaid) "PAID" else "PENDING",
                            reference = "Sale",
                            taxableAmount = saleGst.taxableTotal,
                            cgstAmount = saleGst.cgstTotal,
                            sgstAmount = saleGst.sgstTotal,
                            igstAmount = saleGst.igstTotal,
                            taxAmount = saleGst.taxTotal
                        )
                    )
                }

                filteredPurchases.sortedByDescending { it.purchaseDate }.forEach { pur ->
                    val pending = cleanMoney(pur.outstanding.coerceAtLeast(0.0))
                    val isPaid = pending < 0.01 || pur.paymentStatus == "PAID"
                    val purGst = resolvePurchaseGst(pur, products, defaultTaxRate)
                    val purGstSubtitle = if (purGst.taxType == GstTaxType.NO_GST) {
                        "${pur.paymentMethod} • Non-GST"
                    } else {
                        "${pur.paymentMethod} • ${purGst.taxType.label} ₹${"%,.2f".format(purGst.taxTotal)}"
                    }
                    rawRows.add(
                        ExportRow(
                            section = "Purchase Bills",
                            timestamp = pur.purchaseDate,
                            title = "${pur.invoiceNumber} • ${pur.supplierName}",
                            subtitle = purGstSubtitle,
                            totalAmount = cleanMoney(pur.totalAmount),
                            paidAmount = cleanMoney(pur.amountPaid),
                            pendingAmount = if (isPaid) 0.0 else pending,
                            isPaid = isPaid,
                            statusText = if (isPaid) "PAID" else "PENDING",
                            reference = "Purchase",
                            taxableAmount = purGst.taxableTotal,
                            cgstAmount = purGst.cgstTotal,
                            sgstAmount = purGst.sgstTotal,
                            igstAmount = purGst.igstTotal,
                            taxAmount = purGst.taxTotal
                        )
                    )
                }
            }

            ExportScope.ALL_LEDGERS -> {
                // Combine Khata accounts, Supplier accounts, Sales bills, Purchase bills
                val paidByCust = customerPayments.groupBy { it.customerId }
                    .mapValues { (_, list) -> cleanMoney(list.sumOf { it.amount }) }
                customers.sortedByDescending { it.balance }.forEach { cust ->
                    val pending = cleanMoney(cust.balance.coerceAtLeast(0.0))
                    val receipts = paidByCust[cust.id] ?: 0.0
                    val isPaid = pending < 0.01
                    rawRows.add(
                        ExportRow(
                            section = "Customer Khata",
                            timestamp = cust.createdAt,
                            title = cust.name,
                            subtitle = cust.phone.ifBlank { "Customer" },
                            totalAmount = cleanMoney(receipts + pending),
                            paidAmount = receipts,
                            pendingAmount = pending,
                            isPaid = isPaid,
                            statusText = if (isPaid) "PAID" else "PENDING",
                            reference = cust.address
                        )
                    )
                }

                val paidBySupp = supplierPayments.groupBy { it.supplierId }
                    .mapValues { (_, list) -> cleanMoney(list.sumOf { it.amount }) }
                suppliers.sortedByDescending { it.balance }.forEach { supp ->
                    val pending = cleanMoney(supp.balance.coerceAtLeast(0.0))
                    val payouts = paidBySupp[supp.id] ?: 0.0
                    val isPaid = pending < 0.01
                    rawRows.add(
                        ExportRow(
                            section = "Suppliers",
                            timestamp = supp.createdAt,
                            title = supp.name,
                            subtitle = supp.phone.ifBlank { "Distributor" },
                            totalAmount = cleanMoney(payouts + pending),
                            paidAmount = payouts,
                            pendingAmount = pending,
                            isPaid = isPaid,
                            statusText = if (isPaid) "PAID" else "PENDING",
                            reference = supp.gstin
                        )
                    )
                }

                sales.sortedByDescending { it.timestamp }.forEach { sale ->
                    val pending = cleanMoney((sale.totalAmount - sale.amountPaid).coerceAtLeast(0.0))
                    val isPaid = pending < 0.01
                    val saleGst = resolveSaleGst(sale, products, defaultTaxRate)
                    rawRows.add(
                        ExportRow(
                            section = "Sales Bills",
                            timestamp = sale.timestamp,
                            title = "${sale.invoiceNumber} • ${sale.customerName}",
                            subtitle = "${sale.paymentMethod} • Tax ₹${"%,.2f".format(saleGst.taxTotal)}",
                            totalAmount = cleanMoney(sale.totalAmount),
                            paidAmount = cleanMoney(sale.amountPaid),
                            pendingAmount = pending,
                            isPaid = isPaid,
                            statusText = if (isPaid) "PAID" else "PENDING",
                            reference = "Sale",
                            taxableAmount = saleGst.taxableTotal,
                            cgstAmount = saleGst.cgstTotal,
                            sgstAmount = saleGst.sgstTotal,
                            igstAmount = saleGst.igstTotal,
                            taxAmount = saleGst.taxTotal
                        )
                    )
                }

                purchases.sortedByDescending { it.purchaseDate }.forEach { pur ->
                    val pending = cleanMoney(pur.outstanding.coerceAtLeast(0.0))
                    val isPaid = pending < 0.01 || pur.paymentStatus == "PAID"
                    val purGst = resolvePurchaseGst(pur, products, defaultTaxRate)
                    rawRows.add(
                        ExportRow(
                            section = "Purchase Bills",
                            timestamp = pur.purchaseDate,
                            title = "${pur.invoiceNumber} • ${pur.supplierName}",
                            subtitle = "${pur.paymentMethod} • Tax ₹${"%,.2f".format(purGst.taxTotal)}",
                            totalAmount = cleanMoney(pur.totalAmount),
                            paidAmount = cleanMoney(pur.amountPaid),
                            pendingAmount = if (isPaid) 0.0 else pending,
                            isPaid = isPaid,
                            statusText = if (isPaid) "PAID" else "PENDING",
                            reference = "Purchase",
                            taxableAmount = purGst.taxableTotal,
                            cgstAmount = purGst.cgstTotal,
                            sgstAmount = purGst.sgstTotal,
                            igstAmount = purGst.igstTotal,
                            taxAmount = purGst.taxTotal
                        )
                    )
                }
            }

            ExportScope.HSN_GST -> {
                val nowMs = System.currentTimeMillis()
                val salesHsn = GstTaxEngine.buildSalesHsnSummary(sales, products, defaultTaxRate)
                salesHsn.forEach { row ->
                    val splitStr = buildString {
                        if (row.cgstAmount > 0.0 || row.sgstAmount > 0.0) {
                            append("CGST ₹${"%,.2f".format(row.cgstAmount)} + SGST ₹${"%,.2f".format(row.sgstAmount)}")
                        }
                        if (row.igstAmount > 0.01) {
                            if (isNotEmpty()) append(" • ")
                            append("IGST ₹${"%,.2f".format(row.igstAmount)}")
                        }
                        if (isEmpty()) append("0% Exempt")
                    }
                    rawRows.add(
                        ExportRow(
                            section = "Output GST (Sales)",
                            timestamp = nowMs,
                            title = "HSN ${row.hsnCode} (${GstTaxEngine.formatRate(row.gstRate)})",
                            subtitle = "${row.description} • ${row.billCount} bills • ${row.quantity} qty",
                            totalAmount = row.grossAmount,
                            paidAmount = row.taxableAmount,
                            pendingAmount = row.taxAmount,
                            isPaid = true,
                            statusText = "OUTPUT",
                            reference = splitStr,
                            hsnCode = row.hsnCode,
                            gstRate = row.gstRate,
                            taxableAmount = row.taxableAmount,
                            cgstAmount = row.cgstAmount,
                            sgstAmount = row.sgstAmount,
                            igstAmount = row.igstAmount,
                            taxAmount = row.taxAmount
                        )
                    )
                }

                val purchaseHsn = GstTaxEngine.buildPurchasesHsnSummary(purchases, products, defaultTaxRate)
                purchaseHsn.forEach { row ->
                    val splitStr = buildString {
                        if (row.cgstAmount > 0.0 || row.sgstAmount > 0.0) {
                            append("CGST ₹${"%,.2f".format(row.cgstAmount)} + SGST ₹${"%,.2f".format(row.sgstAmount)}")
                        }
                        if (row.igstAmount > 0.01) {
                            if (isNotEmpty()) append(" • ")
                            append("IGST ₹${"%,.2f".format(row.igstAmount)}")
                        }
                        if (isEmpty()) append("0% Exempt")
                    }
                    rawRows.add(
                        ExportRow(
                            section = "Input GST (Purchases)",
                            timestamp = nowMs,
                            title = "HSN ${row.hsnCode} (${GstTaxEngine.formatRate(row.gstRate)})",
                            subtitle = "${row.description} • ${row.billCount} bills • ${row.quantity} qty",
                            totalAmount = row.grossAmount,
                            paidAmount = row.taxableAmount,
                            pendingAmount = row.taxAmount,
                            isPaid = false,
                            statusText = "INPUT",
                            reference = splitStr,
                            hsnCode = row.hsnCode,
                            gstRate = row.gstRate,
                            taxableAmount = row.taxableAmount,
                            cgstAmount = row.cgstAmount,
                            sgstAmount = row.sgstAmount,
                            igstAmount = row.igstAmount,
                            taxAmount = row.taxAmount
                        )
                    )
                }
            }
        }

        val filteredRows = when (statusFilter) {
            ExportStatusFilter.ALL -> rawRows
            ExportStatusFilter.PAID -> rawRows.filter { it.isPaid }
            ExportStatusFilter.PENDING -> rawRows.filter { !it.isPaid }
        }

        val resolvedTargetName = targetName?.takeIf { it.isNotBlank() } ?: when {
            cleanTargetId != null && scope == ExportScope.CUSTOMERS -> customers.find { it.id == cleanTargetId }?.name
            cleanTargetId != null && scope == ExportScope.SUPPLIERS -> suppliers.find { it.id == cleanTargetId }?.name
            else -> null
        }

        val title = buildString {
            if (resolvedTargetName != null) {
                append(resolvedTargetName)
                append(" · ")
                append(scope.shortLabel)
            } else {
                append(scope.label)
            }
        }

        val subtitle = buildString {
            if (scope == ExportScope.HSN_GST) {
                val gstLabel = when (statusFilter) {
                    ExportStatusFilter.ALL -> "Output (Sales) + Input (Purchases)"
                    ExportStatusFilter.PAID -> "Output GST (Sales)"
                    ExportStatusFilter.PENDING -> "Input GST (Purchases)"
                }
                append("GST Scope: $gstLabel")
            } else {
                append("Status: ${statusFilter.label}")
                if (resolvedTargetName != null) {
                    append(" · Individual Statement")
                }
            }
        }

        return ExportSnapshot(
            reportTitle = title,
            subtitle = subtitle,
            scope = scope,
            statusFilter = statusFilter,
            targetId = cleanTargetId,
            targetName = resolvedTargetName,
            generatedAt = System.currentTimeMillis(),
            rows = filteredRows,
            totalVolume = cleanMoney(filteredRows.sumOf { it.totalAmount }),
            totalPaid = cleanMoney(filteredRows.sumOf { it.paidAmount }),
            totalPending = cleanMoney(filteredRows.sumOf { it.pendingAmount }),
            paidCount = filteredRows.count { it.isPaid },
            pendingCount = filteredRows.count { !it.isPaid },
            totalTaxable = cleanMoney(filteredRows.sumOf { it.taxableAmount }),
            totalCgst = cleanMoney(filteredRows.sumOf { it.cgstAmount }),
            totalSgst = cleanMoney(filteredRows.sumOf { it.sgstAmount }),
            totalIgst = cleanMoney(filteredRows.sumOf { it.igstAmount }),
            totalTax = cleanMoney(filteredRows.sumOf { it.taxAmount })
        )
    }

    private fun resolveSaleGst(
        sale: Sale,
        products: List<Product>,
        defaultTaxRate: Double
    ): GstTotalsSummary {
        val taxType = GstTaxType.fromCode(sale.taxType)
        if (taxType == GstTaxType.NO_GST) {
            return GstTotalsSummary(
                taxType = GstTaxType.NO_GST,
                grossTotal = cleanMoney(sale.totalAmount),
                taxableTotal = cleanMoney(sale.totalAmount),
                cgstTotal = 0.0,
                sgstTotal = 0.0,
                igstTotal = 0.0,
                taxTotal = 0.0
            )
        }
        if (sale.taxableAmount > 0.0 || sale.totalTax > 0.0) {
            return GstTotalsSummary(
                taxType = taxType,
                grossTotal = cleanMoney(sale.totalAmount),
                taxableTotal = cleanMoney(sale.taxableAmount),
                cgstTotal = cleanMoney(sale.cgstAmount),
                sgstTotal = cleanMoney(sale.sgstAmount),
                igstTotal = cleanMoney(sale.igstAmount),
                taxTotal = cleanMoney(sale.totalTax)
            )
        }
        val prodMap = products.associateBy { it.id }
        val lines = if (sale.items.isNotEmpty()) {
            sale.items.map { item ->
                val prod = prodMap[item.productId]
                val rate = when {
                    item.gstRate > 0.0 -> item.gstRate
                    prod != null -> prod.taxRate
                    else -> defaultTaxRate
                }
                val hsn = item.hsnCode.ifBlank { prod?.hsnCode ?: "3004" }
                val gross = if (item.subtotal > 0.0) item.subtotal else item.price * item.quantity
                GstTaxEngine.calculateInclusiveLine(gross, rate, item.quantity, hsn, taxType)
            }
        } else {
            listOf(GstTaxEngine.calculateInclusiveLine(sale.totalAmount, defaultTaxRate, 1, "3004", taxType))
        }
        return GstTaxEngine.summarizeLines(lines, taxType)
    }

    private fun resolvePurchaseGst(
        purchase: Purchase,
        products: List<Product>,
        defaultTaxRate: Double
    ): GstTotalsSummary {
        val taxType = GstTaxType.fromCode(purchase.taxType)
        if (taxType == GstTaxType.NO_GST) {
            return GstTotalsSummary(
                taxType = GstTaxType.NO_GST,
                grossTotal = cleanMoney(purchase.totalAmount),
                taxableTotal = cleanMoney(purchase.totalAmount),
                cgstTotal = 0.0,
                sgstTotal = 0.0,
                igstTotal = 0.0,
                taxTotal = 0.0
            )
        }
        if (purchase.taxableAmount > 0.0 || purchase.totalTax > 0.0) {
            return GstTotalsSummary(
                taxType = taxType,
                grossTotal = cleanMoney(purchase.totalAmount),
                taxableTotal = cleanMoney(purchase.taxableAmount),
                cgstTotal = cleanMoney(purchase.cgstAmount),
                sgstTotal = cleanMoney(purchase.sgstAmount),
                igstTotal = cleanMoney(purchase.igstAmount),
                taxTotal = cleanMoney(purchase.totalTax)
            )
        }
        val prodMap = products.associateBy { it.id }
        val lines = if (purchase.items.isNotEmpty()) {
            purchase.items.map { item ->
                val prod = prodMap[item.productId]
                val rate = when {
                    item.gstRate > 0.0 -> item.gstRate
                    prod != null -> prod.taxRate
                    else -> defaultTaxRate
                }
                val hsn = item.hsnCode.ifBlank { prod?.hsnCode ?: "3004" }
                val gross = if (item.subtotal > 0.0) item.subtotal else item.purchasePrice * item.quantity
                GstTaxEngine.calculateInclusiveLine(gross, rate, item.quantity, hsn, taxType)
            }
        } else {
            listOf(GstTaxEngine.calculateInclusiveLine(purchase.totalAmount, defaultTaxRate, 1, "3004", taxType))
        }
        return GstTaxEngine.summarizeLines(lines, taxType)
    }

    suspend fun exportSnapshot(
        context: Context,
        snapshot: ExportSnapshot,
        formatChoice: ExportFormatChoice,
        storeSettings: StoreSettings
    ): Result<List<ExportFileRecord>> = withContext(Dispatchers.IO) {
        if (snapshot.rows.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException("No ${snapshot.statusFilter.label.lowercase()} records match this selection.")
            )
        }

        try {
            val formats = when (formatChoice) {
                ExportFormatChoice.BOTH -> listOf(ExportFormat.PDF, ExportFormat.CSV)
                ExportFormatChoice.PDF_ONLY -> listOf(ExportFormat.PDF)
                ExportFormatChoice.CSV_ONLY -> listOf(ExportFormat.CSV)
            }

            val exportsDir = getExportsDir(context)
            val createdRecords = mutableListOf<ExportFileRecord>()
            val existing = loadArchiveSync(context).toMutableList()

            for (format in formats) {
                val fileName = buildFileName(snapshot, format)
                val targetFile = File(exportsDir, fileName)

                when (format) {
                    ExportFormat.PDF -> writePdfReport(snapshot, storeSettings, targetFile)
                    ExportFormat.CSV -> writeCsvReport(snapshot, storeSettings, targetFile)
                }

                val savedToDownloads = saveCopyToDownloads(context, targetFile, fileName, format.mimeType)

                val record = ExportFileRecord(
                    id = UUID.randomUUID().toString(),
                    fileName = fileName,
                    title = snapshot.reportTitle,
                    format = format,
                    scope = snapshot.scope,
                    statusFilter = snapshot.statusFilter,
                    targetName = snapshot.targetName,
                    recordCount = snapshot.rows.size,
                    paidTotal = snapshot.totalPaid,
                    pendingTotal = snapshot.totalPending,
                    sizeBytes = targetFile.length(),
                    createdAt = snapshot.generatedAt,
                    savedToDownloads = savedToDownloads,
                    filePath = targetFile.absolutePath
                )
                createdRecords.add(record)
                existing.add(0, record)
            }

            saveArchiveIndexSync(context, existing)
            Result.success(createdRecords)
        } catch (e: Exception) {
            Log.e(TAG, "Export failed", e)
            Result.failure(e)
        }
    }

    suspend fun exportAdminSummaryReport(
        context: Context,
        pharmacies: List<AdminPharmacySummary>,
        stats: AdminStats,
        filterLabel: String,
        formatChoice: ExportFormatChoice
    ): Result<List<ExportFileRecord>> = withContext(Dispatchers.IO) {
        if (pharmacies.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException("No medical stores match '$filterLabel' for export.")
            )
        }
        try {
            val formats = when (formatChoice) {
                ExportFormatChoice.BOTH -> listOf(ExportFormat.PDF, ExportFormat.CSV)
                ExportFormatChoice.PDF_ONLY -> listOf(ExportFormat.PDF)
                ExportFormatChoice.CSV_ONLY -> listOf(ExportFormat.CSV)
            }
            val exportsDir = getExportsDir(context)
            val createdRecords = mutableListOf<ExportFileRecord>()
            val existing = loadArchiveSync(context).toMutableList()
            val generatedAt = System.currentTimeMillis()
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(generatedAt))
            val filterSlug = slugify(filterLabel)

            for (format in formats) {
                val fileName = "PharmacyOS_PlatformAdmin_${filterSlug}_$stamp.${format.extension}"
                val targetFile = File(exportsDir, fileName)
                when (format) {
                    ExportFormat.PDF -> writeAdminPdfReport(pharmacies, stats, filterLabel, generatedAt, targetFile)
                    ExportFormat.CSV -> writeAdminCsvReport(pharmacies, stats, filterLabel, generatedAt, targetFile)
                }
                val savedToDownloads = saveCopyToDownloads(context, targetFile, fileName, format.mimeType)
                val record = ExportFileRecord(
                    id = UUID.randomUUID().toString(),
                    fileName = fileName,
                    title = "Platform Admin · $filterLabel",
                    format = format,
                    scope = ExportScope.ALL_LEDGERS,
                    statusFilter = ExportStatusFilter.ALL,
                    targetName = "Platform Admin",
                    recordCount = pharmacies.size,
                    paidTotal = cleanMoney(stats.monthlySubscriptionRevenue),
                    pendingTotal = cleanMoney(pharmacies.sumOf { it.todaySalesTotal }),
                    sizeBytes = targetFile.length(),
                    createdAt = generatedAt,
                    savedToDownloads = savedToDownloads,
                    filePath = targetFile.absolutePath
                )
                createdRecords.add(record)
                existing.add(0, record)
            }
            saveArchiveIndexSync(context, existing)
            Result.success(createdRecords)
        } catch (e: Exception) {
            Log.e(TAG, "Admin report export failed", e)
            Result.failure(e)
        }
    }

    private fun writeAdminPdfReport(
        pharmacies: List<AdminPharmacySummary>,
        stats: AdminStats,
        filterLabel: String,
        generatedAt: Long,
        outputFile: File
    ) {
        val doc = PdfDocument()
        val sdfDateTime = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault())
        val sdfShort = SimpleDateFormat("dd MMM yy", Locale.getDefault())

        val emerald = Color.parseColor("#0E6B50")
        val emeraldDark = Color.parseColor("#083D2D")
        val emeraldSoft = Color.parseColor("#DCEEE7")
        val slateInk = Color.parseColor("#141C18")
        val mutedInk = Color.parseColor("#55625C")
        val surfaceBg = Color.parseColor("#F5F7F6")
        val outlineColor = Color.parseColor("#E1E7E4")
        val successColor = Color.parseColor("#15803D")
        val successBgColor = Color.parseColor("#DCFCE7")
        val warningColor = Color.parseColor("#B45309")
        val warningBgColor = Color.parseColor("#FEF3C7")
        val errorColor = Color.parseColor("#B91C1C")
        val errorBgColor = Color.parseColor("#FEE2E2")

        val headerBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = emerald }
        val cardFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = surfaceBg }
        val altRowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FAFBFB") }
        val tableHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = emeraldSoft }
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = outlineColor; strokeWidth = 0.8f }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textSize = 15f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val whiteSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(220, 255, 255, 255); textSize = 9.5f }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = mutedInk; textSize = 8.2f }
        val kpiValuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = slateInk; textSize = 12f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val colHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = emeraldDark; textSize = 8.2f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val cellTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = slateInk; textSize = 8.6f }
        val cellSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = mutedInk; textSize = 7.4f }
        val amountRightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = slateInk; textSize = 8.6f; textAlign = Paint.Align.RIGHT
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 7.2f; textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = mutedInk; textSize = 8f }

        val colStoreX = MARGIN_X + 6f
        val colPlanX = MARGIN_X + 205f
        val colSalesX = MARGIN_X + 340f
        val colActivityX = MARGIN_X + 356f
        val colStatusCenterX = MARGIN_X + 502f

        var pageNumber = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
        var canvas = page.canvas

        fun drawFooter(c: Canvas, pNum: Int) {
            c.drawLine(MARGIN_X, PAGE_HEIGHT - 36f, MARGIN_X + CONTENT_WIDTH, PAGE_HEIGHT - 36f, linePaint)
            c.drawText("PharmacyOS Platform Admin • ${sdfDateTime.format(Date(generatedAt))}", MARGIN_X, PAGE_HEIGHT - 22f, footerPaint)
            footerPaint.textAlign = Paint.Align.RIGHT
            c.drawText("Page $pNum", MARGIN_X + CONTENT_WIDTH, PAGE_HEIGHT - 22f, footerPaint)
            footerPaint.textAlign = Paint.Align.LEFT
        }

        fun drawTableHeader(c: Canvas, yTop: Float): Float {
            c.drawRoundRect(RectF(MARGIN_X, yTop, MARGIN_X + CONTENT_WIDTH, yTop + 22f), 5f, 5f, tableHeaderPaint)
            val textY = yTop + 14.5f
            c.drawText("STORE / OWNER", colStoreX, textY, colHeaderPaint)
            c.drawText("SUBSCRIPTION", colPlanX, textY, colHeaderPaint)
            colHeaderPaint.textAlign = Paint.Align.RIGHT
            c.drawText("TODAY SALES", colSalesX, textY, colHeaderPaint)
            colHeaderPaint.textAlign = Paint.Align.LEFT
            c.drawText("LAST ACTIVITY", colActivityX, textY, colHeaderPaint)
            colHeaderPaint.textAlign = Paint.Align.CENTER
            c.drawText("ACCOUNT", colStatusCenterX, textY, colHeaderPaint)
            colHeaderPaint.textAlign = Paint.Align.LEFT
            return yTop + 26f
        }

        canvas.drawRoundRect(RectF(MARGIN_X, 26f, MARGIN_X + CONTENT_WIDTH, 96f), 10f, 10f, headerBgPaint)
        canvas.drawText("PharmacyOS Platform Admin Report", MARGIN_X + 14f, 48f, titlePaint)
        canvas.drawText("Filter: $filterLabel  •  ${pharmacies.size} stores included", MARGIN_X + 14f, 66f, whiteSubPaint)
        canvas.drawText("Generated ${sdfDateTime.format(Date(generatedAt))}", MARGIN_X + 14f, 82f, whiteSubPaint)

        val kpiY = 108f
        val kpiGap = 10f
        val kpiWidth = (CONTENT_WIDTH - kpiGap * 2f) / 3f

        canvas.drawRoundRect(RectF(MARGIN_X, kpiY, MARGIN_X + kpiWidth, kpiY + 46f), 8f, 8f, cardFillPaint)
        canvas.drawText("TODAY'S SELLING (${stats.platformTodayBills} bills)", MARGIN_X + 10f, kpiY + 17f, labelPaint)
        kpiValuePaint.color = emerald
        canvas.drawText("₹${"%,.2f".format(stats.platformTodaySales)}", MARGIN_X + 10f, kpiY + 35f, kpiValuePaint)

        val card2X = MARGIN_X + kpiWidth + kpiGap
        canvas.drawRoundRect(RectF(card2X, kpiY, card2X + kpiWidth, kpiY + 46f), 8f, 8f, cardFillPaint)
        canvas.drawText("ACTIVE / TRIAL / DUE", card2X + 10f, kpiY + 17f, labelPaint)
        kpiValuePaint.color = slateInk
        canvas.drawText("${stats.activePharmacies} / ${stats.trialPharmacies} / ${stats.feeDuePharmacies}", card2X + 10f, kpiY + 35f, kpiValuePaint)

        val card3X = card2X + kpiWidth + kpiGap
        canvas.drawRoundRect(RectF(card3X, kpiY, card3X + kpiWidth, kpiY + 46f), 8f, 8f, cardFillPaint)
        canvas.drawText("PAID FEES COLLECTED", card3X + 10f, kpiY + 17f, labelPaint)
        kpiValuePaint.color = successColor
        canvas.drawText("₹${"%,.2f".format(stats.monthlySubscriptionRevenue)}", card3X + 10f, kpiY + 35f, kpiValuePaint)

        var y = drawTableHeader(canvas, 168f)

        pharmacies.forEachIndexed { idx, store ->
            val rowHeight = 30f
            if (y + rowHeight > PAGE_HEIGHT - 54f) {
                drawFooter(canvas, pageNumber)
                doc.finishPage(page)
                pageNumber++
                page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
                canvas = page.canvas
                canvas.drawRoundRect(RectF(MARGIN_X, 24f, MARGIN_X + CONTENT_WIDTH, 52f), 8f, 8f, headerBgPaint)
                titlePaint.textSize = 11.5f
                canvas.drawText("Platform Admin Report ($filterLabel)", MARGIN_X + 12f, 42f, titlePaint)
                titlePaint.textSize = 15f
                y = drawTableHeader(canvas, 64f)
            }

            if (idx % 2 == 1) {
                canvas.drawRect(RectF(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + rowHeight), altRowPaint)
            }

            canvas.drawText(truncateText(cellTextPaint, store.name, 185f), colStoreX, y + 12.5f, cellTextPaint)
            val contact = listOfNotNull(store.ownerEmail.takeIf { it.isNotBlank() }, store.phone.takeIf { it.isNotBlank() }).joinToString(" • ")
            canvas.drawText(truncateText(cellSubPaint, contact.ifBlank { store.tenantId }, 185f), colStoreX, y + 23f, cellSubPaint)

            val days = store.daysRemaining()
            val planText = when {
                store.isFeeDue() -> "${store.subscriptionPlan} (DUE)"
                store.subscriptionStatus == "TRIAL" -> "Trial (${days.coerceAtLeast(0)}d left)"
                else -> "${store.subscriptionPlan} (${days.coerceAtLeast(0)}d)"
            }
            canvas.drawText(truncateText(cellTextPaint, planText, 85f), colPlanX, y + 12.5f, cellTextPaint)
            val feeSub = if (store.subscriptionFee > 0.0) "₹${"%,.0f".format(store.subscriptionFee)} • exp ${sdfShort.format(Date(store.effectiveExpiryAt))}" else "Exp ${sdfShort.format(Date(store.effectiveExpiryAt))}"
            canvas.drawText(truncateText(cellSubPaint, feeSub, 85f), colPlanX, y + 23f, cellSubPaint)

            amountRightPaint.color = if (store.todaySalesTotal > 0.0) emeraldDark else mutedInk
            canvas.drawText("₹${"%,.0f".format(store.todaySalesTotal)}", colSalesX, y + 12.5f, amountRightPaint)
            canvas.drawText("${store.todaySalesCount} bills", colSalesX, y + 23f, cellSubPaint.apply { textAlign = Paint.Align.RIGHT })
            cellSubPaint.textAlign = Paint.Align.LEFT

            canvas.drawText(truncateText(cellTextPaint, store.lastActivityType, 105f), colActivityX, y + 12.5f, cellTextPaint)
            val actTime = if (store.lastActivityAt > 0L) sdfShort.format(Date(store.lastActivityAt)) else "-"
            canvas.drawText(truncateText(cellSubPaint, actTime, 105f), colActivityX, y + 23f, cellSubPaint)

            val (badgeBg, badgeFg, statusLbl) = when (store.status) {
                "SUSPENDED" -> Triple(warningBgColor, warningColor, "PAUSED")
                "ARCHIVED" -> Triple(errorBgColor, errorColor, "ARCHIVED")
                else -> Triple(successBgColor, successColor, "ACTIVE")
            }
            badgeBgPaint.color = badgeBg
            badgeTextPaint.color = badgeFg
            canvas.drawRoundRect(RectF(colStatusCenterX - 24f, y + 8f, colStatusCenterX + 24f, y + 22f), 4f, 4f, badgeBgPaint)
            canvas.drawText(statusLbl, colStatusCenterX, y + 17.5f, badgeTextPaint)

            canvas.drawLine(MARGIN_X, y + rowHeight, MARGIN_X + CONTENT_WIDTH, y + rowHeight, linePaint)
            y += rowHeight
        }

        drawFooter(canvas, pageNumber)
        doc.finishPage(page)
        FileOutputStream(outputFile).use { out -> doc.writeTo(out) }
        doc.close()
    }

    private fun writeAdminCsvReport(
        pharmacies: List<AdminPharmacySummary>,
        stats: AdminStats,
        filterLabel: String,
        generatedAt: Long,
        outputFile: File
    ) {
        val sdfDate = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        val sb = StringBuilder()
        sb.append('\uFEFF')
        sb.appendLine(
            listOf(
                "Filter",
                "Store Name",
                "Owner / Contact",
                "Phone",
                "Account Status",
                "Subscription Status",
                "Plan",
                "Days Remaining",
                "Last Paid Fee (INR)",
                "Today's Sales (INR)",
                "Today's Bills",
                "Total Bills",
                "Staff Count",
                "Last Activity Type",
                "Last Activity Details",
                "Last Active Time",
                "Expiry / Trial End"
            ).joinToString(",") { escapeCsv(it) }
        )

        for (s in pharmacies) {
            sb.appendLine(
                listOf(
                    filterLabel,
                    s.name,
                    s.ownerEmail,
                    s.phone,
                    s.status,
                    if (s.isFeeDue()) "FEE_DUE" else s.subscriptionStatus,
                    s.subscriptionPlan,
                    s.daysRemaining().toString(),
                    "%.2f".format(Locale.US, s.subscriptionFee),
                    "%.2f".format(Locale.US, s.todaySalesTotal),
                    s.todaySalesCount.toString(),
                    s.salesCount.toString(),
                    s.userCount.toString(),
                    s.lastActivityType,
                    s.lastActivityDetails,
                    if (s.lastActivityAt > 0L) sdfDate.format(Date(s.lastActivityAt)) else "",
                    sdfDate.format(Date(s.effectiveExpiryAt))
                ).joinToString(",") { escapeCsv(it) }
            )
        }

        sb.appendLine(
            listOf(
                filterLabel,
                "PLATFORM SUMMARY",
                "${pharmacies.size} stores",
                "",
                "Active: ${stats.activePharmacies}, Paused: ${stats.suspendedPharmacies}, Archived: ${stats.archivedPharmacies}",
                "Due: ${stats.feeDuePharmacies}",
                "Trial: ${stats.trialPharmacies}, Paid: ${stats.paidPharmacies}",
                "",
                "%.2f".format(Locale.US, stats.monthlySubscriptionRevenue),
                "%.2f".format(Locale.US, stats.platformTodaySales),
                stats.platformTodayBills.toString(),
                "",
                stats.totalUsers.toString(),
                "REPORT_GENERATED",
                "Exported by Platform Admin",
                sdfDate.format(Date(generatedAt)),
                ""
            ).joinToString(",") { escapeCsv(it) }
        )
        outputFile.writeText(sb.toString(), Charsets.UTF_8)
    }

    suspend fun exportAdminRevenueReport(
        context: Context,
        payments: List<SubscriptionPayment>,
        periodLabel: String,
        totalRevenue: Double,
        breakdown: PlanRevenueBreakdown,
        formatChoice: ExportFormatChoice
    ): Result<List<ExportFileRecord>> = withContext(Dispatchers.IO) {
        if (payments.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException("No received subscription payments found for $periodLabel.")
            )
        }
        try {
            val formats = when (formatChoice) {
                ExportFormatChoice.BOTH -> listOf(ExportFormat.PDF, ExportFormat.CSV)
                ExportFormatChoice.PDF_ONLY -> listOf(ExportFormat.PDF)
                ExportFormatChoice.CSV_ONLY -> listOf(ExportFormat.CSV)
            }
            val exportsDir = getExportsDir(context)
            val createdRecords = mutableListOf<ExportFileRecord>()
            val existing = loadArchiveSync(context).toMutableList()
            val generatedAt = System.currentTimeMillis()
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(generatedAt))
            val periodSlug = slugify(periodLabel)

            for (format in formats) {
                val fileName = "PharmacyOS_Revenue_${periodSlug}_$stamp.${format.extension}"
                val targetFile = File(exportsDir, fileName)
                when (format) {
                    ExportFormat.PDF -> writeAdminRevenuePdfReport(
                        payments = payments,
                        periodLabel = periodLabel,
                        totalRevenue = totalRevenue,
                        breakdown = breakdown,
                        generatedAt = generatedAt,
                        outputFile = targetFile
                    )
                    ExportFormat.CSV -> writeAdminRevenueCsvReport(
                        payments = payments,
                        periodLabel = periodLabel,
                        totalRevenue = totalRevenue,
                        breakdown = breakdown,
                        generatedAt = generatedAt,
                        outputFile = targetFile
                    )
                }
                val savedToDownloads = saveCopyToDownloads(context, targetFile, fileName, format.mimeType)
                val record = ExportFileRecord(
                    id = UUID.randomUUID().toString(),
                    fileName = fileName,
                    title = "Platform Revenue · $periodLabel",
                    format = format,
                    scope = ExportScope.ALL_LEDGERS,
                    statusFilter = ExportStatusFilter.ALL,
                    targetName = "Platform Revenue",
                    recordCount = payments.size,
                    paidTotal = cleanMoney(totalRevenue),
                    pendingTotal = 0.0,
                    sizeBytes = targetFile.length(),
                    createdAt = generatedAt,
                    savedToDownloads = savedToDownloads,
                    filePath = targetFile.absolutePath
                )
                createdRecords.add(record)
                existing.add(0, record)
            }
            saveArchiveIndexSync(context, existing)
            Result.success(createdRecords)
        } catch (e: Exception) {
            Log.e(TAG, "Admin revenue report export failed", e)
            Result.failure(e)
        }
    }

    private fun writeAdminRevenuePdfReport(
        payments: List<SubscriptionPayment>,
        periodLabel: String,
        totalRevenue: Double,
        breakdown: PlanRevenueBreakdown,
        generatedAt: Long,
        outputFile: File
    ) {
        val doc = PdfDocument()
        val sdfDateTime = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault())
        val sdfShort = SimpleDateFormat("dd MMM yy", Locale.getDefault())

        val emerald = Color.parseColor("#0E6B50")
        val emeraldDark = Color.parseColor("#083D2D")
        val emeraldSoft = Color.parseColor("#DCEEE7")
        val slateInk = Color.parseColor("#141C18")
        val mutedInk = Color.parseColor("#55625C")
        val surfaceBg = Color.parseColor("#F5F7F6")
        val outlineColor = Color.parseColor("#E1E7E4")
        val successColor = Color.parseColor("#15803D")

        val headerBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = emerald }
        val cardFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = surfaceBg }
        val altRowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FAFBFB") }
        val tableHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = emeraldSoft }
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = outlineColor; strokeWidth = 0.8f }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textSize = 15f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val whiteSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(220, 255, 255, 255); textSize = 9.5f }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = mutedInk; textSize = 8.2f }
        val kpiValuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = slateInk; textSize = 12f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val colHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = emeraldDark; textSize = 8.2f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val cellTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = slateInk; textSize = 8.6f }
        val cellSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = mutedInk; textSize = 7.4f }
        val amountRightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = emeraldDark; textSize = 8.8f; textAlign = Paint.Align.RIGHT
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = mutedInk; textSize = 8f }

        val colStoreX = MARGIN_X + 6f
        val colPlanX = MARGIN_X + 185f
        val colRefX = MARGIN_X + 290f
        val colDateX = MARGIN_X + 400f
        val colAmtRightX = MARGIN_X + CONTENT_WIDTH - 6f

        var pageNumber = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
        var canvas = page.canvas

        fun drawFooter(c: Canvas, pNum: Int) {
            c.drawLine(MARGIN_X, PAGE_HEIGHT - 36f, MARGIN_X + CONTENT_WIDTH, PAGE_HEIGHT - 36f, linePaint)
            c.drawText("PharmacyOS Revenue Ledger • ${sdfDateTime.format(Date(generatedAt))}", MARGIN_X, PAGE_HEIGHT - 22f, footerPaint)
            footerPaint.textAlign = Paint.Align.RIGHT
            c.drawText("Page $pNum", MARGIN_X + CONTENT_WIDTH, PAGE_HEIGHT - 22f, footerPaint)
            footerPaint.textAlign = Paint.Align.LEFT
        }

        fun drawTableHeader(c: Canvas, yTop: Float): Float {
            c.drawRoundRect(RectF(MARGIN_X, yTop, MARGIN_X + CONTENT_WIDTH, yTop + 22f), 5f, 5f, tableHeaderPaint)
            val textY = yTop + 14.5f
            c.drawText("STORE / METHOD", colStoreX, textY, colHeaderPaint)
            c.drawText("PLAN & VALIDITY", colPlanX, textY, colHeaderPaint)
            c.drawText("UTR / REFERENCE", colRefX, textY, colHeaderPaint)
            c.drawText("RECEIVED ON", colDateX, textY, colHeaderPaint)
            colHeaderPaint.textAlign = Paint.Align.RIGHT
            c.drawText("AMOUNT", colAmtRightX, textY, colHeaderPaint)
            colHeaderPaint.textAlign = Paint.Align.LEFT
            return yTop + 26f
        }

        canvas.drawRoundRect(RectF(MARGIN_X, 26f, MARGIN_X + CONTENT_WIDTH, 96f), 10f, 10f, headerBgPaint)
        canvas.drawText("PharmacyOS Subscription Revenue Report", MARGIN_X + 14f, 48f, titlePaint)
        canvas.drawText("Period: $periodLabel  •  ${payments.size} received payments", MARGIN_X + 14f, 66f, whiteSubPaint)
        canvas.drawText("Generated ${sdfDateTime.format(Date(generatedAt))}", MARGIN_X + 14f, 82f, whiteSubPaint)

        val kpiY = 108f
        val kpiGap = 10f
        val kpiWidth = (CONTENT_WIDTH - kpiGap * 2f) / 3f

        canvas.drawRoundRect(RectF(MARGIN_X, kpiY, MARGIN_X + kpiWidth, kpiY + 46f), 8f, 8f, cardFillPaint)
        canvas.drawText("COLLECTED ($periodLabel)", MARGIN_X + 10f, kpiY + 17f, labelPaint)
        kpiValuePaint.color = emerald
        canvas.drawText("₹${"%,.2f".format(totalRevenue)}", MARGIN_X + 10f, kpiY + 35f, kpiValuePaint)

        val card2X = MARGIN_X + kpiWidth + kpiGap
        canvas.drawRoundRect(RectF(card2X, kpiY, card2X + kpiWidth, kpiY + 46f), 8f, 8f, cardFillPaint)
        canvas.drawText("MONTHLY PLAN (${breakdown.monthlyCount})", card2X + 10f, kpiY + 17f, labelPaint)
        kpiValuePaint.color = slateInk
        canvas.drawText("₹${"%,.2f".format(breakdown.monthlyTotal)}", card2X + 10f, kpiY + 35f, kpiValuePaint)

        val card3X = card2X + kpiWidth + kpiGap
        canvas.drawRoundRect(RectF(card3X, kpiY, card3X + kpiWidth, kpiY + 46f), 8f, 8f, cardFillPaint)
        canvas.drawText("YEARLY PLAN (${breakdown.yearlyCount})", card3X + 10f, kpiY + 17f, labelPaint)
        kpiValuePaint.color = successColor
        canvas.drawText("₹${"%,.2f".format(breakdown.yearlyTotal)}", card3X + 10f, kpiY + 35f, kpiValuePaint)

        var y = drawTableHeader(canvas, 168f)

        payments.forEachIndexed { idx, pay ->
            val rowHeight = 30f
            if (y + rowHeight > PAGE_HEIGHT - 54f) {
                drawFooter(canvas, pageNumber)
                doc.finishPage(page)
                pageNumber++
                page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
                canvas = page.canvas
                canvas.drawRoundRect(RectF(MARGIN_X, 24f, MARGIN_X + CONTENT_WIDTH, 52f), 8f, 8f, headerBgPaint)
                titlePaint.textSize = 11.5f
                canvas.drawText("Subscription Revenue ($periodLabel)", MARGIN_X + 12f, 42f, titlePaint)
                titlePaint.textSize = 15f
                y = drawTableHeader(canvas, 64f)
            }

            if (idx % 2 == 1) {
                canvas.drawRect(RectF(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + rowHeight), altRowPaint)
            }

            canvas.drawText(truncateText(cellTextPaint, pay.storeName.ifBlank { pay.tenantId }, 170f), colStoreX, y + 12.5f, cellTextPaint)
            canvas.drawText(truncateText(cellSubPaint, "${pay.paymentMethod} • ${pay.recordedBy}", 170f), colStoreX, y + 23f, cellSubPaint)

            canvas.drawText("${pay.plan} (${pay.periodDays}d)", colPlanX, y + 12.5f, cellTextPaint)
            val expText = if (pay.newExpiresAt > 0L) "Valid till ${sdfShort.format(Date(pay.newExpiresAt))}" else "-"
            canvas.drawText(truncateText(cellSubPaint, expText, 98f), colPlanX, y + 23f, cellSubPaint)

            canvas.drawText(truncateText(cellTextPaint, pay.reference.ifBlank { "-" }, 102f), colRefX, y + 12.5f, cellTextPaint)
            if (pay.notes.isNotBlank()) {
                canvas.drawText(truncateText(cellSubPaint, pay.notes, 102f), colRefX, y + 23f, cellSubPaint)
            }

            val recDate = if (pay.timestamp > 0L) sdfShort.format(Date(pay.timestamp)) else "-"
            canvas.drawText(recDate, colDateX, y + 12.5f, cellTextPaint)
            val recTime = if (pay.timestamp > 0L) SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(pay.timestamp)) else ""
            canvas.drawText(recTime, colDateX, y + 23f, cellSubPaint)

            canvas.drawText("₹${"%,.2f".format(pay.amount)}", colAmtRightX, y + 16f, amountRightPaint)
            canvas.drawLine(MARGIN_X, y + rowHeight, MARGIN_X + CONTENT_WIDTH, y + rowHeight, linePaint)
            y += rowHeight
        }

        drawFooter(canvas, pageNumber)
        doc.finishPage(page)
        FileOutputStream(outputFile).use { out -> doc.writeTo(out) }
        doc.close()
    }

    private fun writeAdminRevenueCsvReport(
        payments: List<SubscriptionPayment>,
        periodLabel: String,
        totalRevenue: Double,
        breakdown: PlanRevenueBreakdown,
        generatedAt: Long,
        outputFile: File
    ) {
        val sdfDate = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        val sb = StringBuilder()
        sb.append('\uFEFF')
        sb.appendLine(
            listOf(
                "Period",
                "Store Name",
                "Plan",
                "Amount (INR)",
                "Payment Method",
                "UTR / Reference",
                "Period Days",
                "Valid Until",
                "Approved / Recorded By",
                "Notes",
                "Received At"
            ).joinToString(",") { escapeCsv(it) }
        )

        for (p in payments) {
            sb.appendLine(
                listOf(
                    periodLabel,
                    p.storeName.ifBlank { p.tenantId },
                    p.plan,
                    "%.2f".format(Locale.US, p.amount),
                    p.paymentMethod,
                    p.reference,
                    p.periodDays.toString(),
                    if (p.newExpiresAt > 0L) sdfDate.format(Date(p.newExpiresAt)) else "",
                    p.recordedBy,
                    p.notes,
                    if (p.timestamp > 0L) sdfDate.format(Date(p.timestamp)) else ""
                ).joinToString(",") { escapeCsv(it) }
            )
        }

        sb.appendLine(
            listOf(
                periodLabel,
                "REVENUE SUMMARY (${payments.size} payments)",
                "Monthly: ${breakdown.monthlyCount} (₹${"%.2f".format(Locale.US, breakdown.monthlyTotal)}) | Yearly: ${breakdown.yearlyCount} (₹${"%.2f".format(Locale.US, breakdown.yearlyTotal)})",
                "%.2f".format(Locale.US, totalRevenue),
                "",
                "",
                "",
                "",
                "Platform Admin",
                "Exported by PharmacyOS",
                sdfDate.format(Date(generatedAt))
            ).joinToString(",") { escapeCsv(it) }
        )
        outputFile.writeText(sb.toString(), Charsets.UTF_8)
    }

    suspend fun loadArchive(context: Context): List<ExportFileRecord> = withContext(Dispatchers.IO) {
        loadArchiveSync(context)
    }

    suspend fun deleteExportRecord(context: Context, record: ExportFileRecord): List<ExportFileRecord> =
        withContext(Dispatchers.IO) {
            try {
                val f = File(record.filePath)
                if (f.exists()) f.delete()
            } catch (e: Exception) {
                Log.w(TAG, "Failed to delete file ${record.filePath}: ${e.message}")
            }
            val updated = loadArchiveSync(context).filterNot { it.id == record.id }
            saveArchiveIndexSync(context, updated)
            updated
        }

    suspend fun copyExportToUri(context: Context, record: ExportFileRecord, destUri: Uri): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val src = File(record.filePath)
                if (!src.exists()) {
                    return@withContext Result.failure(IllegalStateException("Exported file no longer exists"))
                }
                context.contentResolver.openOutputStream(destUri)?.use { out ->
                    src.inputStream().use { input ->
                        input.copyTo(out)
                    }
                } ?: return@withContext Result.failure(IllegalStateException("Unable to open destination file"))
                Result.success(Unit)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    fun getShareUri(context: Context, record: ExportFileRecord): Uri? {
        val file = File(record.filePath)
        if (!file.exists()) return null
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    fun buildOpenIntent(context: Context, record: ExportFileRecord): Intent? {
        val uri = getShareUri(context, record) ?: return null
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, record.format.mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return intent
    }

    fun buildShareIntent(context: Context, record: ExportFileRecord): Intent? {
        val uri = getShareUri(context, record) ?: return null
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = record.format.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "${record.title} (${record.statusFilter.label})")
            putExtra(
                Intent.EXTRA_TEXT,
                "${record.title} • Paid: ₹${"%,.2f".format(record.paidTotal)} | Pending: ₹${"%,.2f".format(record.pendingTotal)}"
            )
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(shareIntent, "Share ${record.format.label}").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun writePdfReport(snapshot: ExportSnapshot, storeSettings: StoreSettings, outputFile: File) {
        val doc = PdfDocument()
        val sdfDateTime = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault())
        val sdfShort = SimpleDateFormat("dd MMM yy", Locale.getDefault())

        // Color Palette matching Calm Clinical Craft
        val emerald = Color.parseColor("#0E6B50")
        val emeraldDark = Color.parseColor("#083D2D")
        val emeraldSoft = Color.parseColor("#DCEEE7")
        val slateInk = Color.parseColor("#141C18")
        val mutedInk = Color.parseColor("#55625C")
        val surfaceBg = Color.parseColor("#F5F7F6")
        val outlineColor = Color.parseColor("#E1E7E4")
        val successColor = Color.parseColor("#15803D")
        val successBgColor = Color.parseColor("#DCFCE7")
        val errorColor = Color.parseColor("#B91C1C")
        val errorBgColor = Color.parseColor("#FEE2E2")

        val headerBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = emerald }
        val cardFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = surfaceBg }
        val altRowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FAFBFB") }
        val tableHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = emeraldSoft }
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = outlineColor
            strokeWidth = 0.8f
        }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 15f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val whiteSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(220, 255, 255, 255)
            textSize = 9.5f
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = mutedInk
            textSize = 8.5f
        }
        val kpiValuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = slateInk
            textSize = 12.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val sectionTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = emeraldDark
            textSize = 10.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val colHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = emeraldDark
            textSize = 8.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val cellTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = slateInk
            textSize = 8.8f
        }
        val cellSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = mutedInk
            textSize = 7.6f
        }
        val amountRightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = slateInk
            textSize = 8.8f
            textAlign = Paint.Align.RIGHT
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 7.5f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = mutedInk
            textSize = 8f
        }

        // Column X anchors inside MARGIN_X..MARGIN_X+CONTENT_WIDTH (30..565)
        val colDateX = MARGIN_X + 6f
        val colNameX = MARGIN_X + 62f
        val colPaidX = MARGIN_X + 345f
        val colPendingX = MARGIN_X + 445f
        val colStatusCenterX = MARGIN_X + 498f

        var pageNumber = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
        var canvas = page.canvas

        fun drawFooter(c: Canvas, pNum: Int) {
            c.drawLine(MARGIN_X, PAGE_HEIGHT - 36f, MARGIN_X + CONTENT_WIDTH, PAGE_HEIGHT - 36f, linePaint)
            c.drawText(
                "${storeSettings.storeName.ifBlank { "PharmacyOS" }} • Generated ${sdfDateTime.format(Date(snapshot.generatedAt))}",
                MARGIN_X,
                PAGE_HEIGHT - 22f,
                footerPaint
            )
            footerPaint.textAlign = Paint.Align.RIGHT
            c.drawText("Page $pNum", MARGIN_X + CONTENT_WIDTH, PAGE_HEIGHT - 22f, footerPaint)
            footerPaint.textAlign = Paint.Align.LEFT
        }

        fun drawContinuationHeader(c: Canvas): Float {
            c.drawRoundRect(
                RectF(MARGIN_X, 24f, MARGIN_X + CONTENT_WIDTH, 54f),
                8f,
                8f,
                headerBgPaint
            )
            titlePaint.textSize = 11.5f
            c.drawText(truncateText(titlePaint, snapshot.reportTitle, CONTENT_WIDTH - 140f), MARGIN_X + 12f, 43f, titlePaint)
            whiteSubPaint.textAlign = Paint.Align.RIGHT
            c.drawText(snapshot.statusFilter.label.uppercase(Locale.getDefault()), MARGIN_X + CONTENT_WIDTH - 12f, 43f, whiteSubPaint)
            whiteSubPaint.textAlign = Paint.Align.LEFT
            titlePaint.textSize = 15f
            return 68f
        }

        val isHsnScope = snapshot.scope == ExportScope.HSN_GST

        fun drawTableColumnHeader(c: Canvas, yTop: Float): Float {
            c.drawRoundRect(RectF(MARGIN_X, yTop, MARGIN_X + CONTENT_WIDTH, yTop + 22f), 5f, 5f, tableHeaderPaint)
            val textY = yTop + 14.5f
            if (isHsnScope) {
                c.drawText("HSN / SLAB", colDateX, textY, colHeaderPaint)
                c.drawText("DESCRIPTION / TAX SPLIT", colNameX, textY, colHeaderPaint)
                colHeaderPaint.textAlign = Paint.Align.RIGHT
                c.drawText("TAXABLE (₹)", colPaidX, textY, colHeaderPaint)
                c.drawText("GST (₹)", colPendingX, textY, colHeaderPaint)
                colHeaderPaint.textAlign = Paint.Align.CENTER
                c.drawText("TYPE", colStatusCenterX, textY, colHeaderPaint)
                colHeaderPaint.textAlign = Paint.Align.LEFT
            } else {
                c.drawText("DATE", colDateX, textY, colHeaderPaint)
                c.drawText("ACCOUNT / INVOICE", colNameX, textY, colHeaderPaint)
                colHeaderPaint.textAlign = Paint.Align.RIGHT
                c.drawText("PAID (₹)", colPaidX, textY, colHeaderPaint)
                c.drawText("PENDING (₹)", colPendingX, textY, colHeaderPaint)
                colHeaderPaint.textAlign = Paint.Align.CENTER
                c.drawText("STATUS", colStatusCenterX, textY, colHeaderPaint)
                colHeaderPaint.textAlign = Paint.Align.LEFT
            }
            return yTop + 26f
        }

        // Page 1 Hero Header
        canvas.drawRoundRect(RectF(MARGIN_X, 26f, MARGIN_X + CONTENT_WIDTH, 102f), 10f, 10f, headerBgPaint)
        canvas.drawText(
            truncateText(titlePaint, storeSettings.storeName.ifBlank { "PharmacyOS Medicals" }, CONTENT_WIDTH - 150f),
            MARGIN_X + 14f,
            48f,
            titlePaint
        )
        val storeMeta = listOfNotNull(
            storeSettings.phone.takeIf { it.isNotBlank() },
            storeSettings.gstin.takeIf { it.isNotBlank() }?.let { "GSTIN: $it" }
        ).joinToString("  •  ")
        if (storeMeta.isNotBlank()) {
            canvas.drawText(truncateText(whiteSubPaint, storeMeta, CONTENT_WIDTH - 28f), MARGIN_X + 14f, 64f, whiteSubPaint)
        }
        canvas.drawText(
            truncateText(whiteSubPaint, "${snapshot.reportTitle}  (${snapshot.subtitle})", CONTENT_WIDTH - 28f),
            MARGIN_X + 14f,
            84f,
            whiteSubPaint
        )

        // KPI Summary Strip (3 cards)
        val kpiY = 114f
        val kpiGap = 10f
        val kpiWidth = (CONTENT_WIDTH - kpiGap * 2f) / 3f

        if (isHsnScope) {
            // Card 1: Taxable Value
            canvas.drawRoundRect(RectF(MARGIN_X, kpiY, MARGIN_X + kpiWidth, kpiY + 46f), 8f, 8f, cardFillPaint)
            canvas.drawText("TAXABLE VALUE (${snapshot.rows.size} slabs)", MARGIN_X + 10f, kpiY + 17f, labelPaint)
            kpiValuePaint.color = emerald
            canvas.drawText("₹${"%,.2f".format(snapshot.totalTaxable)}", MARGIN_X + 10f, kpiY + 35f, kpiValuePaint)

            // Card 2: Total GST Tax
            val card2X = MARGIN_X + kpiWidth + kpiGap
            canvas.drawRoundRect(RectF(card2X, kpiY, card2X + kpiWidth, kpiY + 46f), 8f, 8f, cardFillPaint)
            canvas.drawText("TOTAL GST TAX", card2X + 10f, kpiY + 17f, labelPaint)
            kpiValuePaint.color = slateInk
            canvas.drawText("₹${"%,.2f".format(snapshot.totalTax)}", card2X + 10f, kpiY + 35f, kpiValuePaint)

            // Card 3: Gross MRP Volume
            val card3X = card2X + kpiWidth + kpiGap
            canvas.drawRoundRect(RectF(card3X, kpiY, card3X + kpiWidth, kpiY + 46f), 8f, 8f, cardFillPaint)
            canvas.drawText("GROSS MRP VALUE", card3X + 10f, kpiY + 17f, labelPaint)
            kpiValuePaint.color = emeraldDark
            canvas.drawText("₹${"%,.2f".format(snapshot.totalVolume)}", card3X + 10f, kpiY + 35f, kpiValuePaint)
        } else {
            // Card 1: Total Paid
            canvas.drawRoundRect(RectF(MARGIN_X, kpiY, MARGIN_X + kpiWidth, kpiY + 46f), 8f, 8f, cardFillPaint)
            canvas.drawText("PAID / COLLECTED (${snapshot.paidCount})", MARGIN_X + 10f, kpiY + 17f, labelPaint)
            kpiValuePaint.color = successColor
            canvas.drawText("₹${"%,.2f".format(snapshot.totalPaid)}", MARGIN_X + 10f, kpiY + 35f, kpiValuePaint)

            // Card 2: Total Pending
            val card2X = MARGIN_X + kpiWidth + kpiGap
            canvas.drawRoundRect(RectF(card2X, kpiY, card2X + kpiWidth, kpiY + 46f), 8f, 8f, cardFillPaint)
            canvas.drawText("PENDING BALANCE (${snapshot.pendingCount})", card2X + 10f, kpiY + 17f, labelPaint)
            kpiValuePaint.color = if (snapshot.totalPending > 0.01) errorColor else slateInk
            canvas.drawText("₹${"%,.2f".format(snapshot.totalPending)}", card2X + 10f, kpiY + 35f, kpiValuePaint)

            // Card 3: Total Entries & Volume
            val card3X = card2X + kpiWidth + kpiGap
            canvas.drawRoundRect(RectF(card3X, kpiY, card3X + kpiWidth, kpiY + 46f), 8f, 8f, cardFillPaint)
            canvas.drawText("RECORDS (${snapshot.rows.size})", card3X + 10f, kpiY + 17f, labelPaint)
            kpiValuePaint.color = slateInk
            canvas.drawText("₹${"%,.2f".format(snapshot.totalVolume)}", card3X + 10f, kpiY + 35f, kpiValuePaint)
        }

        var y = 174f
        if (snapshot.totalTax > 0.01) {
            val taxSummaryStr = "GST Split: Taxable ₹${"%,.2f".format(snapshot.totalTaxable)}  •  CGST ₹${"%,.2f".format(snapshot.totalCgst)}  •  SGST ₹${"%,.2f".format(snapshot.totalSgst)}  •  IGST ₹${"%,.2f".format(snapshot.totalIgst)}  •  Total GST ₹${"%,.2f".format(snapshot.totalTax)}"
            canvas.drawText(truncateText(cellSubPaint, taxSummaryStr, CONTENT_WIDTH - 4f), MARGIN_X + 2f, y - 4f, cellSubPaint)
            y += 14f
        }
        val groupedSections = snapshot.rows.groupBy { it.section }

        for ((sectionName, sectionRows) in groupedSections) {
            if (y > PAGE_HEIGHT - 120f) {
                drawFooter(canvas, pageNumber)
                doc.finishPage(page)
                pageNumber++
                page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
                canvas = page.canvas
                y = drawContinuationHeader(canvas)
            }

            canvas.drawText("$sectionName (${sectionRows.size})", MARGIN_X + 2f, y + 10f, sectionTitlePaint)
            y += 18f
            y = drawTableColumnHeader(canvas, y)

            sectionRows.forEachIndexed { idx, row ->
                val rowHeight = 28f
                if (y + rowHeight > PAGE_HEIGHT - 54f) {
                    drawFooter(canvas, pageNumber)
                    doc.finishPage(page)
                    pageNumber++
                    page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
                    canvas = page.canvas
                    y = drawContinuationHeader(canvas)
                    canvas.drawText("$sectionName (cont.)", MARGIN_X + 2f, y + 10f, sectionTitlePaint)
                    y += 18f
                    y = drawTableColumnHeader(canvas, y)
                }

                if (idx % 2 == 1) {
                    canvas.drawRect(RectF(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + rowHeight), altRowPaint)
                }

                if (isHsnScope) {
                    canvas.drawText(row.hsnCode.ifBlank { "3004" }, colDateX, y + 12.5f, cellTextPaint)
                    canvas.drawText(GstTaxEngine.formatRate(row.gstRate), colDateX, y + 22.5f, cellSubPaint)

                    val mainTitle = truncateText(cellTextPaint, row.subtitle, 200f)
                    canvas.drawText(mainTitle, colNameX, y + 12.5f, cellTextPaint)
                    if (row.reference.isNotBlank()) {
                        canvas.drawText(truncateText(cellSubPaint, row.reference, 200f), colNameX, y + 22.5f, cellSubPaint)
                    }

                    amountRightPaint.color = emeraldDark
                    canvas.drawText("₹${"%,.2f".format(row.taxableAmount)}", colPaidX, y + 16f, amountRightPaint)

                    amountRightPaint.color = slateInk
                    canvas.drawText("₹${"%,.2f".format(row.taxAmount)}", colPendingX, y + 16f, amountRightPaint)

                    badgeBgPaint.color = if (row.isPaid) successBgColor else emeraldSoft
                    badgeTextPaint.color = if (row.isPaid) successColor else emeraldDark
                    val badgeRect = RectF(colStatusCenterX - 24f, y + 7f, colStatusCenterX + 24f, y + 21f)
                    canvas.drawRoundRect(badgeRect, 4f, 4f, badgeBgPaint)
                    canvas.drawText(row.statusText, colStatusCenterX, y + 16.5f, badgeTextPaint)
                } else {
                    val dateLabel = if (row.timestamp > 0L) sdfShort.format(Date(row.timestamp)) else "-"
                    canvas.drawText(dateLabel, colDateX, y + 13f, cellTextPaint)

                    val mainTitle = truncateText(cellTextPaint, row.title, 200f)
                    canvas.drawText(mainTitle, colNameX, y + 12.5f, cellTextPaint)
                    val subText = listOfNotNull(
                        row.subtitle.takeIf { it.isNotBlank() },
                        row.reference.takeIf { it.isNotBlank() }
                    ).joinToString(" • ")
                    if (subText.isNotBlank()) {
                        canvas.drawText(truncateText(cellSubPaint, subText, 200f), colNameX, y + 22.5f, cellSubPaint)
                    }

                    amountRightPaint.color = if (row.paidAmount > 0.01) successColor else mutedInk
                    canvas.drawText("₹${"%,.2f".format(row.paidAmount)}", colPaidX, y + 16f, amountRightPaint)

                    amountRightPaint.color = if (row.pendingAmount > 0.01) errorColor else mutedInk
                    canvas.drawText("₹${"%,.2f".format(row.pendingAmount)}", colPendingX, y + 16f, amountRightPaint)

                    // Status badge pill
                    badgeBgPaint.color = if (row.isPaid) successBgColor else errorBgColor
                    badgeTextPaint.color = if (row.isPaid) successColor else errorColor
                    val badgeRect = RectF(colStatusCenterX - 24f, y + 7f, colStatusCenterX + 24f, y + 21f)
                    canvas.drawRoundRect(badgeRect, 4f, 4f, badgeBgPaint)
                    canvas.drawText(row.statusText, colStatusCenterX, y + 16.5f, badgeTextPaint)
                }

                canvas.drawLine(MARGIN_X, y + rowHeight, MARGIN_X + CONTENT_WIDTH, y + rowHeight, linePaint)
                y += rowHeight
            }
            y += 14f
        }

        drawFooter(canvas, pageNumber)
        doc.finishPage(page)

        FileOutputStream(outputFile).use { out ->
            doc.writeTo(out)
        }
        doc.close()
    }

    private fun writeCsvReport(snapshot: ExportSnapshot, storeSettings: StoreSettings, outputFile: File) {
        val sdfDate = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        val sb = StringBuilder()
        // UTF-8 BOM for clean Excel/Sheets rendering of ₹ symbol
        sb.append('\uFEFF')
        val isHsn = snapshot.scope == ExportScope.HSN_GST
        sb.appendLine(
            listOf(
                "Store",
                "Report",
                "Filter",
                "Section",
                "Date",
                "Account / Invoice",
                "Details / Method",
                if (isHsn) "Gross MRP (INR)" else "Total (INR)",
                if (isHsn) "Taxable Value (INR)" else "Paid (INR)",
                if (isHsn) "Total GST (INR)" else "Pending (INR)",
                "Status",
                "Reference",
                "HSN Code",
                "GST Rate (%)",
                "Taxable (INR)",
                "CGST (INR)",
                "SGST (INR)",
                "IGST (INR)",
                "Total Tax (INR)"
            ).joinToString(",") { escapeCsv(it) }
        )

        val storeName = storeSettings.storeName.ifBlank { "PharmacyOS" }
        for (row in snapshot.rows) {
            val dateStr = if (row.timestamp > 0L) sdfDate.format(Date(row.timestamp)) else ""
            sb.appendLine(
                listOf(
                    storeName,
                    snapshot.reportTitle,
                    snapshot.statusFilter.label,
                    row.section,
                    dateStr,
                    row.title,
                    row.subtitle,
                    "%.2f".format(Locale.US, row.totalAmount),
                    "%.2f".format(Locale.US, row.paidAmount),
                    "%.2f".format(Locale.US, row.pendingAmount),
                    row.statusText,
                    row.reference,
                    row.hsnCode,
                    if (row.gstRate > 0.0) "%.1f".format(Locale.US, row.gstRate) else "0.0",
                    "%.2f".format(Locale.US, row.taxableAmount),
                    "%.2f".format(Locale.US, row.cgstAmount),
                    "%.2f".format(Locale.US, row.sgstAmount),
                    "%.2f".format(Locale.US, row.igstAmount),
                    "%.2f".format(Locale.US, row.taxAmount)
                ).joinToString(",") { escapeCsv(it) }
            )
        }

        // Totals footer row
        sb.appendLine(
            listOf(
                storeName,
                snapshot.reportTitle,
                snapshot.statusFilter.label,
                "SUMMARY TOTAL",
                sdfDate.format(Date(snapshot.generatedAt)),
                "${snapshot.rows.size} entries (${snapshot.paidCount} paid/output, ${snapshot.pendingCount} pending/input)",
                "",
                "%.2f".format(Locale.US, snapshot.totalVolume),
                "%.2f".format(Locale.US, snapshot.totalPaid),
                "%.2f".format(Locale.US, snapshot.totalPending),
                snapshot.statusFilter.label.uppercase(Locale.getDefault()),
                "",
                "",
                "",
                "%.2f".format(Locale.US, snapshot.totalTaxable),
                "%.2f".format(Locale.US, snapshot.totalCgst),
                "%.2f".format(Locale.US, snapshot.totalSgst),
                "%.2f".format(Locale.US, snapshot.totalIgst),
                "%.2f".format(Locale.US, snapshot.totalTax)
            ).joinToString(",") { escapeCsv(it) }
        )

        outputFile.writeText(sb.toString(), Charsets.UTF_8)
    }

    private fun saveCopyToDownloads(
        context: Context,
        sourceFile: File,
        fileName: String,
        mimeType: String
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return false
        }
        return try {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/PharmacyOS")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
            resolver.openOutputStream(uri)?.use { out ->
                sourceFile.inputStream().use { input ->
                    input.copyTo(out)
                }
            }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            true
        } catch (e: Exception) {
            Log.w(TAG, "MediaStore Downloads write failed: ${e.message}")
            false
        }
    }

    private fun getExportsDir(context: Context): File {
        val dir = File(context.filesDir, EXPORTS_DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun loadArchiveSync(context: Context): List<ExportFileRecord> {
        val indexFile = File(getExportsDir(context), INDEX_FILE_NAME)
        if (!indexFile.exists()) return emptyList()
        return try {
            val raw = indexFile.readText(Charsets.UTF_8)
            val arr = JSONArray(raw)
            val list = mutableListOf<ExportFileRecord>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val path = obj.optString("filePath", "")
                if (path.isBlank() || !File(path).exists()) continue
                val format = runCatching { ExportFormat.valueOf(obj.optString("format", "PDF")) }
                    .getOrDefault(ExportFormat.PDF)
                val scope = runCatching { ExportScope.valueOf(obj.optString("scope", "ALL_LEDGERS")) }
                    .getOrDefault(ExportScope.ALL_LEDGERS)
                val statusFilter = runCatching { ExportStatusFilter.valueOf(obj.optString("statusFilter", "ALL")) }
                    .getOrDefault(ExportStatusFilter.ALL)

                list.add(
                    ExportFileRecord(
                        id = obj.optString("id"),
                        fileName = obj.optString("fileName"),
                        title = obj.optString("title"),
                        format = format,
                        scope = scope,
                        statusFilter = statusFilter,
                        targetName = obj.optString("targetName").takeIf { it.isNotBlank() },
                        recordCount = obj.optInt("recordCount", 0),
                        paidTotal = obj.optDouble("paidTotal", 0.0),
                        pendingTotal = obj.optDouble("pendingTotal", 0.0),
                        sizeBytes = obj.optLong("sizeBytes", File(path).length()),
                        createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                        savedToDownloads = obj.optBoolean("savedToDownloads", false),
                        filePath = path
                    )
                )
            }
            list.sortedByDescending { it.createdAt }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse archive index: ${e.message}")
            emptyList()
        }
    }

    private fun saveArchiveIndexSync(context: Context, records: List<ExportFileRecord>) {
        val indexFile = File(getExportsDir(context), INDEX_FILE_NAME)
        val arr = JSONArray()
        records.forEach { rec ->
            val obj = JSONObject().apply {
                put("id", rec.id)
                put("fileName", rec.fileName)
                put("title", rec.title)
                put("format", rec.format.name)
                put("scope", rec.scope.name)
                put("statusFilter", rec.statusFilter.name)
                put("targetName", rec.targetName ?: "")
                put("recordCount", rec.recordCount)
                put("paidTotal", rec.paidTotal)
                put("pendingTotal", rec.pendingTotal)
                put("sizeBytes", rec.sizeBytes)
                put("createdAt", rec.createdAt)
                put("savedToDownloads", rec.savedToDownloads)
                put("filePath", rec.filePath)
            }
            arr.put(obj)
        }
        indexFile.writeText(arr.toString(), Charsets.UTF_8)
    }

    private fun buildFileName(snapshot: ExportSnapshot, format: ExportFormat): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(snapshot.generatedAt))
        val targetSlug = snapshot.targetName?.let { "_${slugify(it)}" } ?: ""
        val scopeSlug = slugify(snapshot.scope.shortLabel)
        val statusSlug = slugify(snapshot.statusFilter.label)
        return "PharmacyOS_${scopeSlug}${targetSlug}_${statusSlug}_$stamp.${format.extension}"
    }

    private fun slugify(value: String): String {
        val cleaned = value.trim().replace(Regex("[^A-Za-z0-9]+"), "_").trim('_')
        return cleaned.take(24).ifBlank { "Report" }
    }

    private fun escapeCsv(value: String): String {
        val needsQuotes = value.contains(',') || value.contains('"') || value.contains('\n') || value.contains('\r')
        val escaped = value.replace("\"", "\"\"")
        return if (needsQuotes) "\"$escaped\"" else escaped
    }

    private fun truncateText(paint: Paint, text: String, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var trimmed = text
        while (trimmed.length > 1 && paint.measureText("$trimmed…") > maxWidth) {
            trimmed = trimmed.dropLast(1)
        }
        return "$trimmed…"
    }

    private fun cleanMoney(value: Double): Double {
        val rounded = kotlin.math.round(value * 100.0) / 100.0
        return if (abs(rounded) < 0.01) 0.0 else rounded
    }
}
