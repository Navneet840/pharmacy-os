package com.example

import com.example.domain.models.Batch
import com.example.domain.models.Customer
import com.example.domain.models.Product
import com.example.domain.models.Purchase
import com.example.domain.models.PurchaseItem
import com.example.domain.models.Sale
import com.example.domain.models.SaleItem
import com.example.domain.models.StoreSettings
import com.example.domain.models.Supplier
import com.example.util.GstTaxType
import com.example.util.InvoiceDocumentManager
import com.example.util.InvoiceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InvoiceDocumentManagerTest {

    @Test
    fun numberToIndianWords_handlesRupeesAndPaisa() {
        assertEquals(
            "TWO THOUSAND FOUR HUNDRED AND SIXTY-NINE RUPEES AND SIXTY PAISA ONLY",
            InvoiceDocumentManager.numberToIndianWords(2469.60)
        )
        assertEquals(
            "ONE LAKH TWENTY-FIVE THOUSAND RUPEES ONLY",
            InvoiceDocumentManager.numberToIndianWords(125000.00)
        )
        assertEquals("ZERO RUPEES ONLY", InvoiceDocumentManager.numberToIndianWords(0.0))
    }

    @Test
    fun buildUpiPaymentUri_formatsPayeeAndAmount() {
        val uri = InvoiceDocumentManager.buildUpiPaymentUri(
            upiId = "ifox@icici",
            payeeName = "MediCare Pharmacy",
            amount = 2469.6,
            invoiceNumber = "INV-27"
        )
        assertTrue(uri.startsWith("upi://pay?"))
        assertTrue(uri.contains("pa=ifox%40icici"))
        assertTrue(uri.contains("am=2469.60"))
        assertTrue(uri.contains("cu=INR"))
        assertEquals("", InvoiceDocumentManager.buildUpiPaymentUri("", "MediCare", 100.0, "INV-1"))
    }

    @Test
    fun parseMonthYearToMillis_roundTripsFormats() {
        val ms = InvoiceDocumentManager.parseMonthYearToMillis("07/2024")
        assertTrue(ms > 0L)
        assertEquals("Jul 2024", InvoiceDocumentManager.formatMonthYear(ms))
        assertEquals(0L, InvoiceDocumentManager.parseMonthYearToMillis(""))
        assertEquals(0L, InvoiceDocumentManager.parseMonthYearToMillis("15/2024"))
    }

    @Test
    fun normalizeSaleToInvoice_mergesStoreCustomerAndBatchDetails() {
        val settings = StoreSettings(
            storeName = "MediCare Wholesale",
            gstin = "26CORPP3939N1ZA",
            drugLicenseNumber = "DL-20B-8812",
            placeOfSupply = "Maharashtra (27)",
            upiId = "medicare@icici"
        )
        val customer = Customer(
            id = "c1",
            name = "HealthPro Pharmacy",
            contactPerson = "Gaurav Sharma",
            phone = "09345678811",
            address = "Pune, MH",
            gstin = "27ABCDE1234F1Z2",
            drugLicenseNumber = "DL-MH-4421"
        )
        val product = Product(id = "p1", name = "Paracetamol 500mg", hsnCode = "3004", unit = "TBS", sellingPrice = 50.0, taxRate = 12.0)
        val batch = Batch(id = "b1", productId = "p1", batchNumber = "A1", mfgDate = 1719792000000L, expiryDate = 1782864000000L, sellingPrice = 50.0)
        val sale = Sale(
            id = "s1",
            invoiceNumber = "INV-27",
            customerId = "c1",
            customerName = "HealthPro Pharmacy",
            taxType = GstTaxType.INTER_STATE.code,
            totalAmount = 360.0,
            amountPaid = 200.0,
            paymentMethod = "Dues",
            items = listOf(
                SaleItem(
                    productId = "p1",
                    productName = "Paracetamol 500mg",
                    batchId = "b1",
                    batchNumber = "A1",
                    quantity = 10,
                    price = 40.0,
                    discountPercent = 10.0,
                    discountAmount = 40.0,
                    gstRate = 12.0,
                    subtotal = 360.0
                )
            )
        )

        val inv = InvoiceDocumentManager.normalizeSaleToInvoice(
            sale = sale,
            settings = settings,
            customers = listOf(customer),
            products = listOf(product),
            batches = listOf(batch)
        )

        assertEquals(InvoiceKind.SALE, inv.kind)
        assertEquals("TAX INVOICE", inv.titleBadge)
        assertEquals("DL-20B-8812", inv.storeDlNo)
        assertEquals("DL-MH-4421", inv.partyDlNo)
        assertEquals("Gaurav Sharma", inv.partyContactPerson)
        assertEquals(160.0, inv.outstanding, 0.01)
        assertEquals(160.0, inv.upiPayableAmount, 0.01)
        assertEquals(1, inv.items.size)
        assertEquals("TBS", inv.items[0].unit)
        assertTrue(inv.items[0].mfgDate > 0L)
    }

    @Test
    fun normalizePurchaseToInvoice_handlesUdharAndSupplierSnapshot() {
        val settings = StoreSettings(storeName = "City Meds", drugLicenseNumber = "DL-CITY-1")
        val supplier = Supplier(
            id = "sup1",
            name = "Apex Pharma Distributors",
            contactPerson = "Ramesh Patel",
            gstin = "27APEX0011A1Z5",
            drugLicenseNumber = "DL-20B-9901",
            placeOfSupply = "Gujarat (24)"
        )
        val purchase = Purchase(
            id = "pur1",
            invoiceNumber = "PUR-105",
            supplierId = "sup1",
            supplierName = "Apex Pharma Distributors",
            taxType = GstTaxType.INTRA_STATE.code,
            totalAmount = 1440.0,
            amountPaid = 0.0,
            outstanding = 1440.0,
            paymentStatus = "UNPAID",
            paymentMethod = "Credit (Udhar)",
            items = listOf(
                PurchaseItem(
                    productId = "p2",
                    productName = "Cough Syrup 200ml",
                    batchNumber = "30045031",
                    hsnCode = "30045031",
                    unit = "BTL",
                    quantity = 20,
                    mrp = 90.0,
                    purchasePrice = 80.0,
                    discountPercent = 10.0,
                    discountAmount = 160.0,
                    gstRate = 12.0,
                    subtotal = 1440.0
                )
            )
        )

        val inv = InvoiceDocumentManager.normalizePurchaseToInvoice(
            purchase = purchase,
            settings = settings,
            suppliers = listOf(supplier),
            products = emptyList(),
            batches = emptyList()
        )

        assertEquals(InvoiceKind.PURCHASE, inv.kind)
        assertEquals("PURCHASE TAX INVOICE", inv.titleBadge)
        assertEquals("DL-20B-9901", inv.partyDlNo)
        assertEquals("UNPAID", inv.paymentStatus)
        assertEquals("Credit (Udhar)", inv.paymentMethod)
        assertEquals(1440.0, inv.outstanding, 0.01)
    }

    @Test
    fun normalizeInvoices_resolvesPartyIdByNameFallbackWhenBlankOnLegacyBills() {
        val settings = StoreSettings(storeName = "City Meds")
        val cust = Customer(id = "cust_walkin", name = "Walk-in Customer", phone = "9999999999")
        val supp = Supplier(id = "supp_gen", name = "General Supplier", phone = "8888888888")

        val unlinkedSale = Sale(
            id = "s_legacy",
            invoiceNumber = "INV-900",
            customerId = "",
            customerName = "walk-in customer",
            totalAmount = 500.0,
            amountPaid = 0.0,
            paymentMethod = "Dues"
        )
        val unlinkedPur = Purchase(
            id = "p_legacy",
            invoiceNumber = "PUR-900",
            supplierId = "",
            supplierName = "general supplier",
            totalAmount = 1000.0,
            amountPaid = 200.0,
            outstanding = 800.0,
            paymentStatus = "PARTIAL",
            paymentMethod = "Cash"
        )

        val saleInv = InvoiceDocumentManager.normalizeSaleToInvoice(unlinkedSale, settings, listOf(cust), emptyList(), emptyList())
        val purInv = InvoiceDocumentManager.normalizePurchaseToInvoice(unlinkedPur, settings, listOf(supp), emptyList(), emptyList())

        assertEquals("cust_walkin", saleInv.partyId)
        assertEquals("9999999999", saleInv.partyPhone)
        assertEquals(500.0, saleInv.outstanding, 0.01)

        assertEquals("supp_gen", purInv.partyId)
        assertEquals("8888888888", purInv.partyPhone)
        assertEquals(800.0, purInv.outstanding, 0.01)
    }
}
