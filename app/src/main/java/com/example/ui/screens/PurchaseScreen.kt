package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.models.Product
import com.example.domain.models.Purchase
import com.example.domain.models.PurchaseItem
import com.example.domain.models.StoreSettings
import com.example.domain.models.Supplier
import com.example.ui.components.MedicineDictionaryPopup
import com.example.ui.components.MinimalActionRow
import com.example.ui.components.MinimalBottomSheet
import com.example.ui.components.MinimalDialog
import com.example.ui.components.PharmacyBadgePill
import com.example.ui.components.PharmacyCard
import com.example.ui.components.PharmacyEmptyStateCard
import com.example.ui.components.PharmacySegmentedTabs
import com.example.ui.components.PharmacyStickyBottomBar
import com.example.ui.components.PharmacyWellCard
import com.example.ui.components.pharmacyTextFieldColors
import com.example.ui.theme.*
import com.example.util.FeedbackEngine
import com.example.util.GstTaxEngine
import com.example.util.GstTaxType
import com.example.util.InvoiceDocumentManager
import com.example.util.MedicineDictionary
import com.example.util.MedicineSearchHit
import com.example.viewmodel.MutationState
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.abs

enum class PurchasePaymentMode { PAID, PARTIAL, UDHAR }

data class PurchaseCartItem(
    val product: Product,
    val batchNumber: String,
    val mfgDate: Long = 0L,
    val expiryDate: Long,
    val quantity: Int,
    val purchasePrice: Double,
    val sellingPrice: Double,
    val discountPercent: Double = 0.0,
    val hsnCode: String = product.hsnCode.ifBlank { "3004" },
    val gstRate: Double = product.taxRate
) {
    val grossBeforeDiscount: Double get() = GstTaxEngine.cleanMoney(quantity * purchasePrice)
    val discountAmount: Double get() = GstTaxEngine.cleanMoney(grossBeforeDiscount * discountPercent.coerceIn(0.0, 100.0) / 100.0)
    val subtotal: Double get() = GstTaxEngine.cleanMoney((grossBeforeDiscount - discountAmount).coerceAtLeast(0.0))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PurchaseScreen(
    purchases: List<Purchase>,
    products: List<Product>,
    suppliers: List<Supplier>,
    storeSettings: StoreSettings = StoreSettings(),
    mutationState: MutationState,
    onSubmitPurchase: (supplierId: String?, supplierName: String, invoiceNumber: String, purchaseDate: Long, items: List<Map<String, Any>>, amountPaid: Double, paymentMethod: String, taxType: String, placeOfSupply: String, onSuccess: (String) -> Unit) -> Unit,
    onAddSupplier: (name: String, phone: String, email: String, address: String, gstin: String, contactPerson: String, drugLicenseNumber: String, placeOfSupply: String, onSuccess: () -> Unit) -> Unit,
    onQuickCreateDictionaryProduct: ((
        name: String,
        genericName: String,
        category: String,
        manufacturer: String,
        unit: String,
        hsnCode: String,
        gstRate: Double,
        purchasePrice: Double,
        sellingPrice: Double,
        onSuccess: (Product) -> Unit
    ) -> Unit)? = null,
    onNavigateBack: () -> Unit,
    onClearMutationState: () -> Unit,
    onOpenPurchaseInvoice: (Purchase) -> Unit = {},
    onPayPurchase: (Purchase) -> Unit = {}
) {
    val context = LocalContext.current
    val dictionaryEntries = remember(context) { MedicineDictionary.ensureLoaded(context) }

    var selectedTab by remember { mutableStateOf(0) } // 0 = New Entry, 1 = History

    var selectedSupplier by remember { mutableStateOf<Supplier?>(null) }
    var invoiceNumber by remember { mutableStateOf("") }
    var placeOfSupplyText by remember(storeSettings.placeOfSupply) { mutableStateOf(storeSettings.placeOfSupply) }
    var showAddSupplierDialog by remember { mutableStateOf(false) }

    var selectedProduct by remember { mutableStateOf<Product?>(null) }
    var medicineSearch by remember { mutableStateOf("") }
    var batchNumber by remember { mutableStateOf("") }
    var mfgDateText by remember { mutableStateOf("") }
    var expiryMonthsAhead by remember { mutableStateOf("12") }
    var quantityText by remember { mutableStateOf("10") }
    var purchasePriceText by remember { mutableStateOf("") }
    var sellingPriceText by remember { mutableStateOf("") }
    var itemDiscountText by remember { mutableStateOf("0") }
    var itemHsnCode by remember { mutableStateOf("3004") }
    var itemGstRate by remember { mutableDoubleStateOf(storeSettings.taxRate) }

    val cart = remember { mutableStateListOf<PurchaseCartItem>() }
    var gstApplied by remember(storeSettings.gstEnabled) { mutableStateOf(storeSettings.gstEnabled) }
    var selectedTaxType by remember { mutableStateOf(GstTaxType.INTRA_STATE) }
    val effectiveTaxType = if (gstApplied) selectedTaxType else GstTaxType.NO_GST
    var purchasePayMode by remember { mutableStateOf(PurchasePaymentMode.PAID) }
    var paymentMethod by remember { mutableStateOf("Bank Transfer") }
    var amountPaidText by remember { mutableStateOf("") }
    var completedPurchaseId by remember { mutableStateOf<String?>(null) }
    var completedPurchaseSnapshot by remember { mutableStateOf<Purchase?>(null) }

    val gstSummary = remember(cart.toList(), effectiveTaxType) {
        val lines = cart.map { item ->
            GstTaxEngine.calculateInclusiveLine(
                grossAmount = item.subtotal,
                gstRate = item.gstRate,
                quantity = item.quantity,
                hsnCode = item.hsnCode,
                taxType = effectiveTaxType
            )
        }
        GstTaxEngine.summarizeLines(lines, effectiveTaxType)
    }
    val totalPurchaseAmount = gstSummary.grossTotal
    val effectiveAmountPaid = when (purchasePayMode) {
        PurchasePaymentMode.PAID -> totalPurchaseAmount
        PurchasePaymentMode.UDHAR -> 0.0
        PurchasePaymentMode.PARTIAL -> (amountPaidText.toDoubleOrNull() ?: 0.0).coerceIn(0.0, totalPurchaseAmount)
    }
    val effectivePaymentMethod = if (purchasePayMode == PurchasePaymentMode.UDHAR) "Credit (Udhar)" else paymentMethod

    val dictionaryHits = remember(medicineSearch, products, dictionaryEntries) {
        if (medicineSearch.isBlank()) {
            products.take(5).map {
                MedicineSearchHit.StoreMatch(product = it, score = 0, matchHint = "In Store")
            }
        } else {
            MedicineDictionary.searchForCounter(
                entries = dictionaryEntries,
                storeProducts = products,
                batches = emptyList(),
                query = medicineSearch,
                maxResults = 10
            )
        }
    }

    Scaffold(
        containerColor = Background,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Inward Purchases", style = MaterialTheme.typography.titleLarge, color = OnBackground)
                        Text(
                            if (selectedTab == 0) "Receive supplier stock & batches" else "${purchases.size} recorded bills",
                            style = MaterialTheme.typography.bodySmall,
                            color = OnSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            FeedbackEngine.tap()
                            onNavigateBack()
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = OnBackground)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Background)
            )
        },
        bottomBar = {
            if (selectedTab == 0) {
                PharmacyStickyBottomBar {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (cart.isEmpty() || !gstApplied) "Purchase Total" else "Total (Incl. GST ₹${"%,.2f".format(gstSummary.taxTotal)})",
                                style = MaterialTheme.typography.labelSmall,
                                color = OnSurfaceVariant
                            )
                            Text(
                                "₹${"%,.2f".format(totalPurchaseAmount)}",
                                style = MaterialTheme.typography.titleLarge,
                                color = OnBackground
                            )
                        }

                        Button(
                            onClick = {
                                if (cart.isNotEmpty()) {
                                    val resolvedInvoiceNo = invoiceNumber.ifBlank { "PUR-${System.currentTimeMillis().toString().takeLast(6)}" }
                                    val nowMs = System.currentTimeMillis()
                                    val itemsPayload = cart.map {
                                        mapOf(
                                            "productId" to it.product.id,
                                            "productName" to it.product.name,
                                            "batchNumber" to it.batchNumber,
                                            "mfgDate" to it.mfgDate,
                                            "expiryDate" to it.expiryDate,
                                            "hsnCode" to it.hsnCode,
                                            "unit" to it.product.unit.ifBlank { "PCS" },
                                            "gstRate" to if (gstApplied) it.gstRate else 0.0,
                                            "quantity" to it.quantity,
                                            "mrp" to it.sellingPrice,
                                            "discountPercent" to it.discountPercent,
                                            "discountAmount" to it.discountAmount,
                                            "purchasePrice" to it.purchasePrice,
                                            "sellingPrice" to it.sellingPrice
                                        )
                                    }
                                    val suppName = selectedSupplier?.name ?: "General Supplier"
                                    val snapItems = cart.map { item ->
                                        val rateUsed = if (gstApplied) item.gstRate else 0.0
                                        val computed = GstTaxEngine.calculateInclusiveLine(
                                            grossAmount = item.subtotal,
                                            gstRate = rateUsed,
                                            quantity = item.quantity,
                                            hsnCode = item.hsnCode,
                                            taxType = effectiveTaxType
                                        )
                                        PurchaseItem(
                                            productId = item.product.id,
                                            productName = item.product.name,
                                            hsnCode = item.hsnCode,
                                            unit = item.product.unit.ifBlank { "PCS" },
                                            gstRate = rateUsed,
                                            batchNumber = item.batchNumber,
                                            mfgDate = item.mfgDate,
                                            expiryDate = item.expiryDate,
                                            quantity = item.quantity,
                                            mrp = item.sellingPrice,
                                            discountPercent = item.discountPercent,
                                            discountAmount = item.discountAmount,
                                            purchasePrice = item.purchasePrice,
                                            sellingPrice = item.sellingPrice,
                                            taxableAmount = computed.taxableAmount,
                                            cgstAmount = computed.cgstAmount,
                                            sgstAmount = computed.sgstAmount,
                                            igstAmount = computed.igstAmount,
                                            taxAmount = computed.taxAmount,
                                            subtotal = item.subtotal
                                        )
                                    }
                                    val paidSnap = effectiveAmountPaid
                                    val outSnap = GstTaxEngine.cleanMoney((totalPurchaseAmount - paidSnap).coerceAtLeast(0.0))
                                    val payStatusSnap = when {
                                        outSnap <= 0.0 -> "PAID"
                                        paidSnap > 0.0 -> "PARTIAL"
                                        else -> "UNPAID"
                                    }
                                    val snapPurchase = Purchase(
                                        invoiceNumber = resolvedInvoiceNo,
                                        supplierId = selectedSupplier?.id ?: "",
                                        supplierName = suppName,
                                        supplierContactPerson = selectedSupplier?.contactPerson ?: "",
                                        supplierPhone = selectedSupplier?.phone ?: "",
                                        supplierAddress = selectedSupplier?.address ?: "",
                                        supplierGstin = selectedSupplier?.gstin ?: "",
                                        supplierDlNo = selectedSupplier?.drugLicenseNumber ?: "",
                                        placeOfSupply = placeOfSupplyText.trim(),
                                        purchaseDate = nowMs,
                                        items = snapItems,
                                        taxType = effectiveTaxType.code,
                                        taxableAmount = gstSummary.taxableTotal,
                                        totalDiscount = cart.sumOf { it.discountAmount },
                                        cgstAmount = gstSummary.cgstTotal,
                                        sgstAmount = gstSummary.sgstTotal,
                                        igstAmount = gstSummary.igstTotal,
                                        totalTax = gstSummary.taxTotal,
                                        totalAmount = totalPurchaseAmount,
                                        amountPaid = paidSnap,
                                        outstanding = outSnap,
                                        paymentStatus = payStatusSnap,
                                        paymentMethod = effectivePaymentMethod,
                                        timestamp = nowMs
                                    )
                                    onSubmitPurchase(
                                        selectedSupplier?.id,
                                        suppName,
                                        resolvedInvoiceNo,
                                        nowMs,
                                        itemsPayload,
                                        paidSnap,
                                        effectivePaymentMethod,
                                        effectiveTaxType.code,
                                        placeOfSupplyText.trim()
                                    ) { id ->
                                        FeedbackEngine.paymentSuccess()
                                        completedPurchaseSnapshot = snapPurchase.copy(id = id)
                                        completedPurchaseId = id
                                    }
                                }
                            },
                            enabled = cart.isNotEmpty() && !mutationState.isLoading,
                            modifier = Modifier
                                .height(50.dp)
                                .testTag("save_purchase_button"),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Primary, contentColor = OnPrimary)
                        ) {
                            if (mutationState.isLoading) {
                                CircularProgressIndicator(color = OnPrimary, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Save Purchase", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Background)
                .padding(padding)
        ) {
            HorizontalDivider(color = OutlineSubtle, thickness = 1.dp)
            PharmacySegmentedTabs(
                options = listOf("New Entry", "History (${purchases.size})"),
                selectedIndex = selectedTab,
                onSelect = { selectedTab = it },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            )

            if (selectedTab == 0) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Supplier & Invoice Card
                    item {
                        PharmacyCard {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Supplier & Bill", style = MaterialTheme.typography.titleMedium, color = OnBackground)
                                    TextButton(onClick = {
                                        FeedbackEngine.tap()
                                        showAddSupplierDialog = true
                                    }) {
                                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("New Supplier", style = MaterialTheme.typography.labelMedium)
                                    }
                                }

                                if (suppliers.isEmpty()) {
                                    Text(
                                        "No saved suppliers yet. Leave unselected for General Supplier (auto-Khata on Udhar) or tap New Supplier.",
                                        color = OnSurfaceVariant,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                } else {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        suppliers.forEach { s ->
                                            val isSelected = selectedSupplier?.id == s.id
                                            FilterChip(
                                                selected = isSelected,
                                                onClick = {
                                                    FeedbackEngine.tick()
                                                    if (isSelected) {
                                                        selectedSupplier = null
                                                    } else {
                                                        selectedSupplier = s
                                                        if (s.placeOfSupply.isNotBlank()) {
                                                            placeOfSupplyText = s.placeOfSupply
                                                        }
                                                    }
                                                },
                                                label = { Text(s.name) }
                                            )
                                        }
                                    }
                                    if (selectedSupplier == null) {
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            "No supplier selected — Udhar bills auto-link to General Supplier Khata.",
                                            color = OnSurfaceVariant,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = invoiceNumber,
                                        onValueChange = { invoiceNumber = it },
                                        label = { Text("Supplier Invoice No.") },
                                        placeholder = { Text("e.g. SUP-9982") },
                                        singleLine = true,
                                        colors = pharmacyTextFieldColors(),
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    OutlinedTextField(
                                        value = placeOfSupplyText,
                                        onValueChange = { placeOfSupplyText = it },
                                        label = { Text("Place of Supply") },
                                        placeholder = { Text("Maharashtra (27)") },
                                        singleLine = true,
                                        colors = pharmacyTextFieldColors(),
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Add Medicine Batch Card
                    item {
                        PharmacyCard {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text("Add Medicine Batch", style = MaterialTheme.typography.titleMedium, color = OnBackground)
                                Spacer(modifier = Modifier.height(10.dp))

                                OutlinedTextField(
                                    value = medicineSearch,
                                    onValueChange = {
                                        medicineSearch = it
                                        selectedProduct = null
                                    },
                                    placeholder = {
                                        Text(
                                            "Type medicine name or salt (dictionary)...",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = OnSurfaceVariant) },
                                    trailingIcon = {
                                        if (medicineSearch.isNotEmpty()) {
                                            IconButton(
                                                onClick = {
                                                    medicineSearch = ""
                                                    selectedProduct = null
                                                },
                                                modifier = Modifier.size(48.dp)
                                            ) {
                                                Icon(Icons.Filled.Close, contentDescription = "Clear", tint = OnSurfaceVariant)
                                            }
                                        }
                                    },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    colors = pharmacyTextFieldColors(),
                                    modifier = Modifier.fillMaxWidth().testTag("purchase_medicine_search_input")
                                )

                                if (selectedProduct == null && dictionaryHits.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    MedicineDictionaryPopup(
                                        visible = true,
                                        query = medicineSearch,
                                        hits = dictionaryHits,
                                        dictionaryActionLabel = "Add & Select",
                                        onSelectStoreProduct = { p ->
                                            selectedProduct = p
                                            medicineSearch = p.name
                                            purchasePriceText = if (p.purchasePrice > 0) p.purchasePrice.toString() else ""
                                            sellingPriceText = if (p.sellingPrice > 0) p.sellingPrice.toString() else ""
                                            itemHsnCode = p.hsnCode.ifBlank { "3004" }
                                            itemGstRate = p.taxRate
                                        },
                                        onSelectDictionaryEntry = { entry ->
                                            val estCost = if (entry.indicativeMrp > 0) (entry.indicativeMrp * 0.75) else 0.0
                                            onQuickCreateDictionaryProduct?.invoke(
                                                entry.brandName,
                                                entry.genericSalt,
                                                entry.category,
                                                entry.manufacturer,
                                                entry.packUnit,
                                                entry.hsnCode,
                                                entry.gstRate,
                                                estCost,
                                                entry.indicativeMrp
                                            ) { created ->
                                                selectedProduct = created
                                                medicineSearch = created.name
                                                purchasePriceText = if (created.purchasePrice > 0) "%.2f".format(Locale.US, created.purchasePrice) else ""
                                                sellingPriceText = if (created.sellingPrice > 0) created.sellingPrice.toString() else ""
                                                itemHsnCode = created.hsnCode.ifBlank { "3004" }
                                                itemGstRate = created.taxRate
                                            }
                                        }
                                    )
                                }

                                if (selectedProduct != null) {
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedTextField(
                                            value = batchNumber,
                                            onValueChange = { batchNumber = it },
                                            label = { Text("Batch No.") },
                                            placeholder = { Text("B-101") },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(12.dp)
                                        )
                                        OutlinedTextField(
                                            value = mfgDateText,
                                            onValueChange = { mfgDateText = it },
                                            label = { Text("MFG (MM/yyyy)") },
                                            placeholder = { Text("07/2024") },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(12.dp)
                                        )
                                        OutlinedTextField(
                                            value = expiryMonthsAhead,
                                            onValueChange = { expiryMonthsAhead = it },
                                            label = { Text("Exp (Mo)") },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            singleLine = true,
                                            modifier = Modifier.weight(0.8f),
                                            shape = RoundedCornerShape(12.dp)
                                        )
                                    }

                                    Spacer(modifier = Modifier.height(8.dp))

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedTextField(
                                            value = quantityText,
                                            onValueChange = { quantityText = it },
                                            label = { Text("Qty") },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            singleLine = true,
                                            modifier = Modifier.weight(0.8f),
                                            shape = RoundedCornerShape(12.dp)
                                        )
                                        OutlinedTextField(
                                            value = purchasePriceText,
                                            onValueChange = { purchasePriceText = it },
                                            label = { Text("Cost (₹)") },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            singleLine = true,
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(12.dp)
                                        )
                                        OutlinedTextField(
                                            value = sellingPriceText,
                                            onValueChange = { sellingPriceText = it },
                                            label = { Text("MRP (₹)") },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            singleLine = true,
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(12.dp)
                                        )
                                        OutlinedTextField(
                                            value = itemDiscountText,
                                            onValueChange = { itemDiscountText = it },
                                            label = { Text("Disc %") },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            singleLine = true,
                                            modifier = Modifier.weight(0.8f),
                                            shape = RoundedCornerShape(12.dp)
                                        )
                                    }

                                    if (gstApplied) {
                                        Spacer(modifier = Modifier.height(8.dp))

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            OutlinedTextField(
                                                value = itemHsnCode,
                                                onValueChange = { itemHsnCode = GstTaxEngine.sanitizeHsn(it) },
                                                label = { Text("HSN Code") },
                                                singleLine = true,
                                                modifier = Modifier.weight(1f).testTag("purchase_hsn_input"),
                                                shape = RoundedCornerShape(12.dp)
                                            )
                                            Row(
                                                modifier = Modifier
                                                    .weight(1.6f)
                                                    .horizontalScroll(rememberScrollState()),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                GstTaxEngine.GST_SLABS.forEach { slab ->
                                                    FilterChip(
                                                        selected = abs(itemGstRate - slab) < 0.01,
                                                        onClick = {
                                                            FeedbackEngine.tick()
                                                            itemGstRate = slab
                                                        },
                                                        label = { Text(GstTaxEngine.formatRate(slab)) },
                                                        shape = RoundedCornerShape(10.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(12.dp))

                                    FilledTonalButton(
                                        onClick = {
                                            val q = quantityText.toIntOrNull() ?: 1
                                            val cost = purchasePriceText.toDoubleOrNull() ?: 0.0
                                            val mrp = sellingPriceText.toDoubleOrNull() ?: cost * 1.2
                                            val discPct = (itemDiscountText.toDoubleOrNull() ?: 0.0).coerceIn(0.0, 100.0)
                                            val months = expiryMonthsAhead.toIntOrNull() ?: 12
                                            val expDate = System.currentTimeMillis() + (months.toLong() * 30 * 24 * 60 * 60 * 1000)
                                            val mfgMs = InvoiceDocumentManager.parseMonthYearToMillis(mfgDateText)

                                            if (batchNumber.isNotBlank() && q > 0 && cost > 0) {
                                                cart.add(
                                                    PurchaseCartItem(
                                                        product = selectedProduct!!,
                                                        batchNumber = batchNumber.trim(),
                                                        mfgDate = mfgMs,
                                                        expiryDate = expDate,
                                                        quantity = q,
                                                        purchasePrice = cost,
                                                        sellingPrice = mrp,
                                                        discountPercent = discPct,
                                                        hsnCode = GstTaxEngine.sanitizeHsn(itemHsnCode).ifBlank { "3004" },
                                                        gstRate = itemGstRate
                                                    )
                                                )
                                                FeedbackEngine.itemAdded()
                                                selectedProduct = null
                                                medicineSearch = ""
                                                batchNumber = ""
                                                mfgDateText = ""
                                                itemDiscountText = "0"
                                            } else {
                                                FeedbackEngine.error()
                                            }
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp),
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.filledTonalButtonColors(
                                            containerColor = PrimaryContainer,
                                            contentColor = OnPrimaryContainer
                                        )
                                    ) {
                                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Add to Order", style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                        }
                    }

                    // Order Items Summary
                    item {
                        PharmacyCard {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Order Items", style = MaterialTheme.typography.titleMedium, color = OnBackground)
                                    PharmacyBadgePill(
                                        text = "${cart.size} batches",
                                        containerColor = SurfaceVariant,
                                        contentColor = OnSurfaceVariant,
                                        borderColor = Outline
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))

                                if (cart.isEmpty()) {
                                    PharmacyWellCard {
                                        Text(
                                            "No medicine batches added yet. Search a medicine above to add.",
                                            color = OnSurfaceVariant,
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.padding(12.dp)
                                        )
                                    }
                                } else {
                                    cart.forEachIndexed { idx, item ->
                                        val itemTax = remember(item.subtotal, item.gstRate, item.hsnCode, effectiveTaxType) {
                                            GstTaxEngine.calculateInclusiveLine(
                                                grossAmount = item.subtotal,
                                                gstRate = item.gstRate,
                                                quantity = item.quantity,
                                                hsnCode = item.hsnCode,
                                                taxType = effectiveTaxType
                                            )
                                        }
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 8.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(item.product.name, style = MaterialTheme.typography.titleSmall, color = OnBackground)
                                                val discSuffix = if (item.discountPercent > 0.0) " · Disc ${"%.1f".format(item.discountPercent)}%" else ""
                                                Text(
                                                    "Batch ${item.batchNumber} • ${item.quantity} units @ ₹${item.purchasePrice}$discSuffix",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = OnSurfaceVariant
                                                )
                                                if (gstApplied) {
                                                    Text(
                                                        "HSN ${item.hsnCode} · GST ${GstTaxEngine.formatRate(item.gstRate)} (Tax ₹${"%,.2f".format(itemTax.taxAmount)})",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = Primary
                                                    )
                                                }
                                            }
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text("₹${"%,.2f".format(item.subtotal)}", style = MaterialTheme.typography.titleSmall, color = OnBackground)
                                                IconButton(
                                                    onClick = {
                                                        FeedbackEngine.removeItem()
                                                        cart.removeAt(idx)
                                                    },
                                                    modifier = Modifier.size(48.dp)
                                                ) {
                                                    Icon(Icons.Outlined.Delete, contentDescription = "Remove item", tint = Error)
                                                }
                                            }
                                        }
                                        if (idx < cart.lastIndex) {
                                            HorizontalDivider(color = OutlineSubtle)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // GST & Payment Mode
                    item {
                        PharmacyCard {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Input GST & Payment", style = MaterialTheme.typography.titleMedium, color = OnBackground)
                                        Text(
                                            if (gstApplied) "GST inclusive in purchase cost" else "Turned off (Non-GST purchase)",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = OnSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = gstApplied,
                                        onCheckedChange = { enabled ->
                                            FeedbackEngine.tick()
                                            gstApplied = enabled
                                        },
                                        modifier = Modifier.testTag("purchase_gst_toggle_switch")
                                    )
                                }

                                if (gstApplied) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        listOf(GstTaxType.INTRA_STATE, GstTaxType.INTER_STATE).forEach { mode ->
                                            FilterChip(
                                                selected = selectedTaxType == mode,
                                                onClick = {
                                                    FeedbackEngine.tick()
                                                    selectedTaxType = mode
                                                },
                                                label = {
                                                    Text(
                                                        if (mode == GstTaxType.INTRA_STATE) "CGST + SGST"
                                                        else "IGST (Inter-State)"
                                                    )
                                                },
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.testTag("purchase_gst_mode_${mode.name.lowercase()}")
                                            )
                                        }
                                    }

                                    if (cart.isNotEmpty()) {
                                        Spacer(modifier = Modifier.height(10.dp))
                                        PharmacyWellCard {
                                            Column(
                                                modifier = Modifier.padding(12.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                PurchaseTaxRow("Taxable Value", gstSummary.taxableTotal)
                                                if (selectedTaxType == GstTaxType.INTER_STATE) {
                                                    PurchaseTaxRow("Input IGST", gstSummary.igstTotal)
                                                } else {
                                                    PurchaseTaxRow("Input CGST", gstSummary.cgstTotal)
                                                    PurchaseTaxRow("Input SGST", gstSummary.sgstTotal)
                                                }
                                                HorizontalDivider(color = OutlineSubtle, modifier = Modifier.padding(vertical = 2.dp))
                                                PurchaseTaxRow("Total Input GST", gstSummary.taxTotal, highlight = true)
                                            }
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(12.dp))
                                Text("Settlement & Udhar (Credit)", style = MaterialTheme.typography.labelMedium, color = OnSurfaceVariant)
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    FilterChip(
                                        selected = purchasePayMode == PurchasePaymentMode.PAID,
                                        onClick = {
                                            FeedbackEngine.tick()
                                            purchasePayMode = PurchasePaymentMode.PAID
                                        },
                                        label = { Text("Paid Full") },
                                        modifier = Modifier.testTag("purchase_mode_paid")
                                    )
                                    FilterChip(
                                        selected = purchasePayMode == PurchasePaymentMode.PARTIAL,
                                        onClick = {
                                            FeedbackEngine.tick()
                                            purchasePayMode = PurchasePaymentMode.PARTIAL
                                            if (amountPaidText.isBlank()) amountPaidText = "0"
                                        },
                                        label = { Text("Partial Pay") },
                                        modifier = Modifier.testTag("purchase_mode_partial")
                                    )
                                    FilterChip(
                                        selected = purchasePayMode == PurchasePaymentMode.UDHAR,
                                        onClick = {
                                            FeedbackEngine.tick()
                                            purchasePayMode = PurchasePaymentMode.UDHAR
                                        },
                                        label = { Text("Full Udhar (Credit)") },
                                        modifier = Modifier.testTag("purchase_mode_udhar")
                                    )
                                }

                                if (purchasePayMode != PurchasePaymentMode.UDHAR) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        listOf("Bank Transfer", "Cash", "UPI", "Cheque").forEach { mode ->
                                            FilterChip(
                                                selected = paymentMethod == mode,
                                                onClick = {
                                                    FeedbackEngine.tick()
                                                    paymentMethod = mode
                                                },
                                                label = { Text(mode) }
                                            )
                                        }
                                    }
                                }

                                if (purchasePayMode == PurchasePaymentMode.PARTIAL) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    OutlinedTextField(
                                        value = amountPaidText,
                                        onValueChange = { amountPaidText = it },
                                        label = { Text("Amount Paid Now (₹)") },
                                        placeholder = { Text("0.00") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        singleLine = true,
                                        colors = pharmacyTextFieldColors(),
                                        modifier = Modifier.fillMaxWidth().testTag("purchase_partial_amount_input"),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                }

                                if (effectiveAmountPaid < totalPurchaseAmount) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    PharmacyWellCard(
                                        containerColor = WarningBg,
                                        borderColor = Warning.copy(alpha = 0.35f)
                                    ) {
                                        Text(
                                            text = if (purchasePayMode == PurchasePaymentMode.UDHAR) {
                                                "Full Udhar added to Supplier Payable: ₹${"%,.2f".format(totalPurchaseAmount)}"
                                            } else {
                                                "Udhar (Payable to Supplier): ₹${"%,.2f".format(totalPurchaseAmount - effectiveAmountPaid)}"
                                            },
                                            color = Warning,
                                            style = MaterialTheme.typography.labelMedium,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                if (purchases.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        PharmacyEmptyStateCard(
                            icon = Icons.Outlined.ReceiptLong,
                            title = "No purchases recorded yet",
                            subtitle = "Inward supplier invoices and stock batches you save will appear here.",
                            iconTint = PurchaseContent,
                            iconBackground = PurchaseBg,
                            actionLabel = "Create First Purchase",
                            onAction = { selectedTab = 0 }
                        )
                    }
                } else {
                    val sdf = remember { SimpleDateFormat("dd MMM yyyy", Locale.getDefault()) }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(purchases, key = { it.id }) { pur ->
                            val dateStr = sdf.format(Date(pur.purchaseDate))
                            val isPaid = pur.paymentStatus == "PAID"
                            PharmacyCard(
                                borderColor = if (isPaid) Outline else Warning.copy(alpha = 0.45f),
                                onClick = {
                                    FeedbackEngine.tap()
                                    onOpenPurchaseInvoice(pur)
                                }
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(pur.invoiceNumber, style = MaterialTheme.typography.titleMedium, color = OnBackground)
                                            Text("${pur.supplierName} • $dateStr • ${pur.paymentMethod}", style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                                        }
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            PharmacyBadgePill(
                                                text = if (isPaid) "PAID" else "UDHAR",
                                                containerColor = if (isPaid) SuccessBg else WarningBg,
                                                contentColor = if (isPaid) Success else Warning
                                            )
                                        }
                                    }

                                    if (pur.taxType != GstTaxType.NO_GST.code && pur.totalTax > 0.0) {
                                        Spacer(modifier = Modifier.height(8.dp))
                                        val taxLabel = if (pur.taxType == GstTaxType.INTER_STATE.code) {
                                            "IGST ₹${"%,.2f".format(pur.igstAmount)}"
                                        } else {
                                            "CGST ₹${"%,.2f".format(pur.cgstAmount)} + SGST ₹${"%,.2f".format(pur.sgstAmount)}"
                                        }
                                        Text(
                                            text = "Taxable ₹${"%,.2f".format(pur.taxableAmount)} • $taxLabel",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Primary
                                        )
                                    }

                                    Spacer(modifier = Modifier.height(10.dp))
                                    HorizontalDivider(color = OutlineSubtle)
                                    Spacer(modifier = Modifier.height(10.dp))

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column {
                                            Text("Total ₹${"%,.2f".format(pur.totalAmount)}", style = MaterialTheme.typography.titleSmall, color = OnBackground)
                                            Text("Paid ₹${"%,.2f".format(pur.amountPaid)}", style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                                            if (pur.outstanding > 0) {
                                                Text("Udhar ₹${"%,.2f".format(pur.outstanding)}", style = MaterialTheme.typography.titleSmall, color = Error)
                                            }
                                        }
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            if (pur.outstanding > 0.01) {
                                                FilledTonalButton(
                                                    onClick = {
                                                        FeedbackEngine.tap()
                                                        onPayPurchase(pur)
                                                    },
                                                    shape = RoundedCornerShape(10.dp),
                                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                                    colors = ButtonDefaults.filledTonalButtonColors(
                                                        containerColor = WarningBg,
                                                        contentColor = Warning
                                                    ),
                                                    modifier = Modifier
                                                        .defaultMinSize(minHeight = 48.dp)
                                                        .testTag("purchase_history_pay_btn_${pur.id}")
                                                ) {
                                                    Icon(Icons.Filled.Payments, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Text("Pay Udhar", style = MaterialTheme.typography.labelMedium)
                                                }
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    FeedbackEngine.tap()
                                                    onOpenPurchaseInvoice(pur)
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                                modifier = Modifier
                                                    .defaultMinSize(minHeight = 48.dp)
                                                    .testTag("purchase_history_invoice_btn_${pur.id}")
                                            ) {
                                                Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Invoice", style = MaterialTheme.typography.labelMedium)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddSupplierDialog) {
        var sName by remember { mutableStateOf("") }
        var sContact by remember { mutableStateOf("") }
        var sPhone by remember { mutableStateOf("") }
        var sEmail by remember { mutableStateOf("") }
        var sAddress by remember { mutableStateOf("") }
        var sGstin by remember { mutableStateOf("") }
        var sDlNo by remember { mutableStateOf("") }
        var sPlace by remember { mutableStateOf("") }

        MinimalBottomSheet(
            title = "Add Supplier",
            onDismiss = { showAddSupplierDialog = false },
            footer = {
                MinimalActionRow(
                    primaryLabel = "Save",
                    primaryEnabled = sName.isNotBlank(),
                    onPrimary = {
                        if (sName.isNotBlank()) {
                            onAddSupplier(
                                sName.trim(), sPhone.trim(), sEmail.trim(), sAddress.trim(),
                                sGstin.trim(), sContact.trim(), sDlNo.trim(), sPlace.trim()
                            ) {
                                FeedbackEngine.itemAdded()
                                showAddSupplierDialog = false
                            }
                        } else {
                            FeedbackEngine.error()
                        }
                    },
                    onSecondary = { showAddSupplierDialog = false }
                )
            }
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(value = sName, onValueChange = { sName = it }, label = { Text("Supplier Name *") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = sContact, onValueChange = { sContact = it }, label = { Text("Contact Person") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f))
                    OutlinedTextField(value = sPhone, onValueChange = { sPhone = it }, label = { Text("Phone Number") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = sAddress, onValueChange = { sAddress = it }, label = { Text("City / Address") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = sGstin, onValueChange = { sGstin = it }, label = { Text("GSTIN") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f))
                    OutlinedTextField(value = sDlNo, onValueChange = { sDlNo = it }, label = { Text("Drug Licence No.") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = sPlace, onValueChange = { sPlace = it }, label = { Text("Place of Supply") }, placeholder = { Text("Maharashtra (27)") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
            }
        }
    }

    if (completedPurchaseId != null) {
        val finishPurchase: () -> Unit = {
            completedPurchaseId = null
            completedPurchaseSnapshot = null
            onClearMutationState()
            cart.clear()
            selectedTab = 1
        }
        MinimalDialog(
            title = "Purchase Saved",
            subtitle = "Stock quantities, batches, and supplier Udhar balance updated.",
            icon = Icons.Filled.CheckCircle,
            iconTint = Success,
            iconBackground = SuccessBg,
            onDismiss = finishPurchase,
            actions = {
                MinimalActionRow(
                    primaryLabel = "View Invoice",
                    onPrimary = {
                        val target = purchases.find { it.id == completedPurchaseId } ?: completedPurchaseSnapshot
                        finishPurchase()
                        if (target != null) {
                            onOpenPurchaseInvoice(target)
                        }
                    },
                    secondaryLabel = "History",
                    onSecondary = finishPurchase,
                    primaryTestTag = "purchase_completed_invoice_btn"
                )
            }
        )
    }
}

@Composable
private fun PurchaseTaxRow(label: String, amount: Double, highlight: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = if (highlight) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodySmall,
            color = if (highlight) OnBackground else OnSurfaceVariant
        )
        Text(
            text = "₹${"%,.2f".format(amount)}",
            style = if (highlight) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodySmall,
            color = if (highlight) Primary else OnBackground
        )
    }
}
