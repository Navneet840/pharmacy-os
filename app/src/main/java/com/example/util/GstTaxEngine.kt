package com.example.util

import com.example.domain.models.Product
import com.example.domain.models.Purchase
import com.example.domain.models.Sale
import kotlin.math.abs
import kotlin.math.round

enum class GstTaxType(val code: String, val label: String) {
    INTRA_STATE("INTRA_STATE", "CGST + SGST"),
    INTER_STATE("INTER_STATE", "IGST"),
    NO_GST("NO_GST", "GST Off");

    companion object {
        fun fromCode(raw: String?): GstTaxType {
            return when {
                raw.equals("INTER_STATE", ignoreCase = true) -> INTER_STATE
                raw.equals("NO_GST", ignoreCase = true) -> NO_GST
                else -> INTRA_STATE
            }
        }
    }
}

data class PharmaHsnPreset(
    val hsnCode: String,
    val label: String,
    val gstRate: Double,
    val description: String
)

data class GstLineBreakdown(
    val hsnCode: String,
    val gstRate: Double,
    val quantity: Int,
    val grossAmount: Double,
    val taxableAmount: Double,
    val cgstAmount: Double,
    val sgstAmount: Double,
    val igstAmount: Double,
    val taxAmount: Double
)

data class GstTotalsSummary(
    val taxType: GstTaxType,
    val grossTotal: Double,
    val taxableTotal: Double,
    val cgstTotal: Double,
    val sgstTotal: Double,
    val igstTotal: Double,
    val taxTotal: Double
)

data class HsnSummaryRow(
    val hsnCode: String,
    val description: String,
    val gstRate: Double,
    val quantity: Int,
    val billCount: Int,
    val taxableAmount: Double,
    val cgstAmount: Double,
    val sgstAmount: Double,
    val igstAmount: Double,
    val taxAmount: Double,
    val grossAmount: Double
)

object GstTaxEngine {

    val GST_SLABS: List<Double> = listOf(0.0, 5.0, 12.0, 18.0, 28.0)

    val PHARMA_HSN_PRESETS: List<PharmaHsnPreset> = listOf(
        PharmaHsnPreset("3004", "Medicines 12%", 12.0, "Tablets, Capsules, Syrups & Formulations"),
        PharmaHsnPreset("3004", "Life-Saving 5%", 5.0, "Insulin, Essential & Life-Saving Drugs"),
        PharmaHsnPreset("3002", "Vaccines 5%", 5.0, "Vaccines, Serums & Immunologicals"),
        PharmaHsnPreset("3005", "Surgical 12%", 12.0, "Bandages, Gauze, Plasters & Dressings"),
        PharmaHsnPreset("3006", "First-Aid 12%", 12.0, "Sterile Sutures, Reagents & First-Aid Kits"),
        PharmaHsnPreset("3304", "Derma 18%", 18.0, "Medicated Creams, Skin & Personal Care"),
        PharmaHsnPreset("2106", "Supplements 18%", 18.0, "Protein Powders & Nutraceuticals"),
        PharmaHsnPreset("9018", "Devices 12%", 12.0, "Glucometers, BP Monitors & Syringes"),
        PharmaHsnPreset("3004", "Exempt 0%", 0.0, "Exempt Blood Products & Contraceptives")
    )

    fun cleanMoney(value: Double): Double {
        val rounded = round(value * 100.0) / 100.0
        return if (abs(rounded) < 0.005) 0.0 else rounded
    }

    fun formatRate(rate: Double): String {
        val clean = rate.coerceIn(0.0, 100.0)
        return if (clean % 1.0 == 0.0) "${clean.toInt()}%" else "${"%.1f".format(clean)}%"
    }

    fun sanitizeHsn(hsn: String): String {
        return hsn.trim().uppercase().replace(Regex("[^A-Z0-9]"), "").take(16)
    }

    fun calculateInclusiveLine(
        grossAmount: Double,
        gstRate: Double,
        quantity: Int = 1,
        hsnCode: String = "",
        taxType: GstTaxType = GstTaxType.INTRA_STATE
    ): GstLineBreakdown {
        val cleanGross = cleanMoney(grossAmount.coerceAtLeast(0.0))
        val cleanRate = gstRate.coerceIn(0.0, 100.0)
        val cleanHsn = sanitizeHsn(hsnCode)

        if (taxType == GstTaxType.NO_GST || cleanRate <= 0.0 || cleanGross <= 0.0) {
            return GstLineBreakdown(
                hsnCode = cleanHsn,
                gstRate = if (taxType == GstTaxType.NO_GST) 0.0 else cleanRate,
                quantity = quantity.coerceAtLeast(0),
                grossAmount = cleanGross,
                taxableAmount = cleanGross,
                cgstAmount = 0.0,
                sgstAmount = 0.0,
                igstAmount = 0.0,
                taxAmount = 0.0
            )
        }

        val taxable = cleanMoney(cleanGross / (1.0 + (cleanRate / 100.0)))
        val tax = cleanMoney((cleanGross - taxable).coerceAtLeast(0.0))
        val cgst: Double
        val sgst: Double
        val igst: Double
        if (taxType == GstTaxType.INTER_STATE) {
            cgst = 0.0
            sgst = 0.0
            igst = tax
        } else {
            cgst = cleanMoney(tax / 2.0)
            sgst = cleanMoney((tax - cgst).coerceAtLeast(0.0))
            igst = 0.0
        }

        return GstLineBreakdown(
            hsnCode = cleanHsn,
            gstRate = cleanRate,
            quantity = quantity.coerceAtLeast(0),
            grossAmount = cleanGross,
            taxableAmount = taxable,
            cgstAmount = cgst,
            sgstAmount = sgst,
            igstAmount = igst,
            taxAmount = tax
        )
    }

    fun summarizeLines(
        lines: List<GstLineBreakdown>,
        taxType: GstTaxType
    ): GstTotalsSummary {
        return GstTotalsSummary(
            taxType = taxType,
            grossTotal = cleanMoney(lines.sumOf { it.grossAmount }),
            taxableTotal = cleanMoney(lines.sumOf { it.taxableAmount }),
            cgstTotal = cleanMoney(lines.sumOf { it.cgstAmount }),
            sgstTotal = cleanMoney(lines.sumOf { it.sgstAmount }),
            igstTotal = cleanMoney(lines.sumOf { it.igstAmount }),
            taxTotal = cleanMoney(lines.sumOf { it.taxAmount })
        )
    }

    fun inferDescriptionForHsn(hsnCode: String, gstRate: Double): String {
        val clean = sanitizeHsn(hsnCode)
        val exact = PHARMA_HSN_PRESETS.firstOrNull {
            it.hsnCode == clean && abs(it.gstRate - gstRate) < 0.01
        }
        if (exact != null) return exact.description
        val byCode = PHARMA_HSN_PRESETS.firstOrNull { it.hsnCode == clean }
        if (byCode != null) return byCode.description
        return when {
            clean == "UNSPECIFIED" || clean.isBlank() -> "General Pharmacy Items"
            else -> "HSN $clean Goods"
        }
    }

    fun buildSalesHsnSummary(
        sales: List<Sale>,
        products: List<Product>,
        defaultTaxRate: Double = 12.0
    ): List<HsnSummaryRow> {
        val productMap = products.associateBy { it.id }
        val buckets = linkedMapOf<Pair<String, Double>, MutableHsnAccumulator>()

        for (sale in sales) {
            if (sale.status == "CANCELLED") continue
            val taxType = GstTaxType.fromCode(sale.taxType)
            if (taxType == GstTaxType.NO_GST) continue
            val seenKeysInSale = mutableSetOf<Pair<String, Double>>()

            if (sale.items.isNotEmpty()) {
                for (item in sale.items) {
                    val prod = productMap[item.productId]
                    val resolvedHsn = sanitizeHsn(item.hsnCode.ifBlank { prod?.hsnCode ?: "" })
                        .ifBlank { "3004" }
                    val resolvedRate = when {
                        item.gstRate > 0.0 -> item.gstRate
                        item.taxAmount == 0.0 && item.taxableAmount > 0.0 -> 0.0
                        prod != null -> prod.taxRate
                        else -> defaultTaxRate
                    }
                    val gross = cleanMoney(
                        if (item.subtotal > 0.0) item.subtotal else item.price * item.quantity
                    )
                    val breakdown = if (item.taxableAmount > 0.0 || item.taxAmount > 0.0) {
                        GstLineBreakdown(
                            hsnCode = resolvedHsn,
                            gstRate = resolvedRate,
                            quantity = item.quantity,
                            grossAmount = gross,
                            taxableAmount = cleanMoney(item.taxableAmount),
                            cgstAmount = cleanMoney(item.cgstAmount),
                            sgstAmount = cleanMoney(item.sgstAmount),
                            igstAmount = cleanMoney(item.igstAmount),
                            taxAmount = cleanMoney(item.taxAmount)
                        )
                    } else {
                        calculateInclusiveLine(
                            grossAmount = gross,
                            gstRate = resolvedRate,
                            quantity = item.quantity,
                            hsnCode = resolvedHsn,
                            taxType = taxType
                        )
                    }

                    val key = resolvedHsn to resolvedRate
                    val acc = buckets.getOrPut(key) { MutableHsnAccumulator(resolvedHsn, resolvedRate) }
                    acc.add(breakdown, incrementBill = seenKeysInSale.add(key))
                }
            } else if (sale.totalAmount > 0.0) {
                val breakdown = if (sale.taxableAmount > 0.0 || sale.totalTax > 0.0) {
                    val impliedRate = if (sale.taxableAmount > 0.0) {
                        round((sale.totalTax / sale.taxableAmount) * 1000.0) / 10.0
                    } else defaultTaxRate
                    GstLineBreakdown(
                        hsnCode = "3004",
                        gstRate = impliedRate,
                        quantity = 1,
                        grossAmount = cleanMoney(sale.totalAmount),
                        taxableAmount = cleanMoney(sale.taxableAmount),
                        cgstAmount = cleanMoney(sale.cgstAmount),
                        sgstAmount = cleanMoney(sale.sgstAmount),
                        igstAmount = cleanMoney(sale.igstAmount),
                        taxAmount = cleanMoney(sale.totalTax)
                    )
                } else {
                    calculateInclusiveLine(
                        grossAmount = sale.totalAmount,
                        gstRate = defaultTaxRate,
                        quantity = 1,
                        hsnCode = "3004",
                        taxType = taxType
                    )
                }
                val key = breakdown.hsnCode to breakdown.gstRate
                val acc = buckets.getOrPut(key) { MutableHsnAccumulator(breakdown.hsnCode, breakdown.gstRate) }
                acc.add(breakdown, incrementBill = true)
            }
        }

        return buckets.values
            .map { it.toSummaryRow() }
            .sortedWith(compareByDescending<HsnSummaryRow> { it.grossAmount }.thenBy { it.hsnCode })
    }

    fun buildPurchasesHsnSummary(
        purchases: List<Purchase>,
        products: List<Product>,
        defaultTaxRate: Double = 12.0
    ): List<HsnSummaryRow> {
        val productMap = products.associateBy { it.id }
        val buckets = linkedMapOf<Pair<String, Double>, MutableHsnAccumulator>()

        for (purchase in purchases) {
            val taxType = GstTaxType.fromCode(purchase.taxType)
            if (taxType == GstTaxType.NO_GST) continue
            val seenKeysInPurchase = mutableSetOf<Pair<String, Double>>()

            if (purchase.items.isNotEmpty()) {
                for (item in purchase.items) {
                    val prod = productMap[item.productId]
                    val resolvedHsn = sanitizeHsn(item.hsnCode.ifBlank { prod?.hsnCode ?: "" })
                        .ifBlank { "3004" }
                    val resolvedRate = when {
                        item.gstRate > 0.0 -> item.gstRate
                        item.taxAmount == 0.0 && item.taxableAmount > 0.0 -> 0.0
                        prod != null -> prod.taxRate
                        else -> defaultTaxRate
                    }
                    val gross = cleanMoney(
                        if (item.subtotal > 0.0) item.subtotal else item.purchasePrice * item.quantity
                    )
                    val breakdown = if (item.taxableAmount > 0.0 || item.taxAmount > 0.0) {
                        GstLineBreakdown(
                            hsnCode = resolvedHsn,
                            gstRate = resolvedRate,
                            quantity = item.quantity,
                            grossAmount = gross,
                            taxableAmount = cleanMoney(item.taxableAmount),
                            cgstAmount = cleanMoney(item.cgstAmount),
                            sgstAmount = cleanMoney(item.sgstAmount),
                            igstAmount = cleanMoney(item.igstAmount),
                            taxAmount = cleanMoney(item.taxAmount)
                        )
                    } else {
                        calculateInclusiveLine(
                            grossAmount = gross,
                            gstRate = resolvedRate,
                            quantity = item.quantity,
                            hsnCode = resolvedHsn,
                            taxType = taxType
                        )
                    }

                    val key = resolvedHsn to resolvedRate
                    val acc = buckets.getOrPut(key) { MutableHsnAccumulator(resolvedHsn, resolvedRate) }
                    acc.add(breakdown, incrementBill = seenKeysInPurchase.add(key))
                }
            } else if (purchase.totalAmount > 0.0) {
                val breakdown = if (purchase.taxableAmount > 0.0 || purchase.totalTax > 0.0) {
                    val impliedRate = if (purchase.taxableAmount > 0.0) {
                        round((purchase.totalTax / purchase.taxableAmount) * 1000.0) / 10.0
                    } else defaultTaxRate
                    GstLineBreakdown(
                        hsnCode = "3004",
                        gstRate = impliedRate,
                        quantity = 1,
                        grossAmount = cleanMoney(purchase.totalAmount),
                        taxableAmount = cleanMoney(purchase.taxableAmount),
                        cgstAmount = cleanMoney(purchase.cgstAmount),
                        sgstAmount = cleanMoney(purchase.sgstAmount),
                        igstAmount = cleanMoney(purchase.igstAmount),
                        taxAmount = cleanMoney(purchase.totalTax)
                    )
                } else {
                    calculateInclusiveLine(
                        grossAmount = purchase.totalAmount,
                        gstRate = defaultTaxRate,
                        quantity = 1,
                        hsnCode = "3004",
                        taxType = taxType
                    )
                }
                val key = breakdown.hsnCode to breakdown.gstRate
                val acc = buckets.getOrPut(key) { MutableHsnAccumulator(breakdown.hsnCode, breakdown.gstRate) }
                acc.add(breakdown, incrementBill = true)
            }
        }

        return buckets.values
            .map { it.toSummaryRow() }
            .sortedWith(compareByDescending<HsnSummaryRow> { it.grossAmount }.thenBy { it.hsnCode })
    }

    private class MutableHsnAccumulator(
        val hsnCode: String,
        val gstRate: Double
    ) {
        var quantity = 0
        var billCount = 0
        var taxableAmount = 0.0
        var cgstAmount = 0.0
        var sgstAmount = 0.0
        var igstAmount = 0.0
        var taxAmount = 0.0
        var grossAmount = 0.0

        fun add(line: GstLineBreakdown, incrementBill: Boolean) {
            quantity += line.quantity
            if (incrementBill) billCount++
            taxableAmount += line.taxableAmount
            cgstAmount += line.cgstAmount
            sgstAmount += line.sgstAmount
            igstAmount += line.igstAmount
            taxAmount += line.taxAmount
            grossAmount += line.grossAmount
        }

        fun toSummaryRow() = HsnSummaryRow(
            hsnCode = hsnCode,
            description = inferDescriptionForHsn(hsnCode, gstRate),
            gstRate = gstRate,
            quantity = quantity,
            billCount = billCount,
            taxableAmount = cleanMoney(taxableAmount),
            cgstAmount = cleanMoney(cgstAmount),
            sgstAmount = cleanMoney(sgstAmount),
            igstAmount = cleanMoney(igstAmount),
            taxAmount = cleanMoney(taxAmount),
            grossAmount = cleanMoney(grossAmount)
        )
    }
}
