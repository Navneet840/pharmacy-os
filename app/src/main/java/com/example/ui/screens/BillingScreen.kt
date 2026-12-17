package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.models.Batch
import com.example.domain.models.Customer
import com.example.domain.models.Product
import com.example.domain.models.StoreSettings
import com.example.ui.components.MedicineDictionaryPopup
import com.example.ui.components.MinimalActionRow
import com.example.ui.components.MinimalDialog
import com.example.ui.components.PharmacyBadgePill
import com.example.ui.components.PharmacyCard
import com.example.ui.components.PharmacyStickyBottomBar
import com.example.ui.components.PharmacyWellCard
import com.example.ui.components.QuickDictionaryStockSheet
import com.example.ui.components.pharmacyTextFieldColors
import com.example.ui.theme.*
import com.example.util.DictionaryMedicine
import com.example.util.FeedbackEngine
import com.example.util.GstTaxEngine
import com.example.util.GstTaxType
import com.example.util.GstTotalsSummary
import com.example.util.MedicineDictionary
import com.example.viewmodel.MutationState
import java.text.SimpleDateFormat
import java.util.*

data class CartItem(
    val product: Product,
    val batch: Batch,
    var quantity: Int,
    var unitPrice: Double,
    val hsnCode: String = product.hsnCode.ifBlank { "3004" },
    val gstRate: Double = product.taxRate
) {
    val subtotal: Double get() = quantity * unitPrice
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BillingScreen(
    products: List<Product>,
    batches: List<Batch>,
    customers: List<Customer>,
    storeSettings: StoreSettings = StoreSettings(),
    mutationState: MutationState,
    onSubmitSale: (customerId: String?, customerName: String, items: List<Map<String, Any>>, paymentMethod: String, amountPaid: Double, taxType: String, onSuccess: (String) -> Unit) -> Unit,
    onQuickStockDictionaryMedicine: ((
        name: String,
        genericName: String,
        category: String,
        manufacturer: String,
        unit: String,
        hsnCode: String,
        gstRate: Double,
        batchNumber: String,
        expiryDate: Long,
        purchasePrice: Double,
        sellingPrice: Double,
        quantity: Int,
        onSuccess: (Product, Batch) -> Unit
    ) -> Unit)? = null,
    onNavigateBack: (() -> Unit)? = null,
    onClearMutationState: () -> Unit
) {
    val context = LocalContext.current
    val dictionaryEntries = remember(context) { MedicineDictionary.ensureLoaded(context) }

    var searchQuery by remember { mutableStateOf("") }
    var selectedProduct by remember { mutableStateOf<Product?>(null) }
    var selectedBatch by remember { mutableStateOf<Batch?>(null) }
    var itemQuantity by remember { mutableIntStateOf(1) }
    var itemPrice by remember { mutableStateOf("") }
    var quickAddDictionaryEntry by remember { mutableStateOf<DictionaryMedicine?>(null) }

    val cart = remember { mutableStateListOf<CartItem>() }
    var selectedCustomer by remember { mutableStateOf<Customer?>(null) }
    var walkInCustomerName by remember { mutableStateOf("Walk-in Customer") }
    var selectedPaymentMethod by remember { mutableStateOf("Cash") }
    var gstApplied by remember(storeSettings.gstEnabled) { mutableStateOf(storeSettings.gstEnabled) }
    var selectedTaxType by remember { mutableStateOf(GstTaxType.INTRA_STATE) }
    val effectiveTaxType = if (gstApplied) selectedTaxType else GstTaxType.NO_GST
    var amountPaidText by remember { mutableStateOf("") }
    var completedInvoiceNumber by remember { mutableStateOf<String?>(null) }
    var completedGstSummary by remember { mutableStateOf<GstTotalsSummary?>(null) }
    var completedAmountPaid by remember { mutableDoubleStateOf(0.0) }

    val now = remember { System.currentTimeMillis() }

    val quickPickProducts = remember(products) {
        products.filter { it.totalStock > 0 }.take(6)
    }

    val dictionaryHits = remember(searchQuery, products, batches, dictionaryEntries) {
        MedicineDictionary.searchForCounter(
            entries = dictionaryEntries,
            storeProducts = products,
            batches = batches,
            query = searchQuery,
            maxResults = 10
        )
    }

    val productBatches = remember(selectedProduct, batches) {
        if (selectedProduct == null) emptyList()
        else batches.filter { it.productId == selectedProduct?.id && it.quantity > 0 && it.expiryDate > now }
    }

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
    val totalAmount = gstSummary.grossTotal
    val effectiveAmountPaid = amountPaidText.toDoubleOrNull() ?: totalAmount

    LaunchedEffect(mutationState.errorMessage) {
        if (mutationState.errorMessage != null) {
            FeedbackEngine.error()
        }
    }

    fun selectProductForBilling(product: Product) {
        FeedbackEngine.tick()
        selectedProduct = product
        searchQuery = product.name
        val available = batches.filter { it.productId == product.id && it.quantity > 0 && it.expiryDate > now }
        selectedBatch = available.firstOrNull()
        itemPrice = (selectedBatch?.sellingPrice ?: product.sellingPrice).toString()
        itemQuantity = 1
    }

    Scaffold(
        containerColor = Background,
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
        topBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                TopAppBar(
                    title = {
                        Column {
                            Text("New Bill", style = MaterialTheme.typography.titleLarge, color = OnBackground)
                            Text(
                                text = if (cart.isEmpty()) "Select medicines to begin" else "${cart.sumOf { it.quantity }} items in bill",
                                style = MaterialTheme.typography.bodySmall,
                                color = OnSurfaceVariant
                            )
                        }
                    },
                    navigationIcon = {
                        if (onNavigateBack != null) {
                            IconButton(
                                onClick = {
                                    FeedbackEngine.tap()
                                    onNavigateBack()
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = OnBackground)
                            }
                        }
                    },
                    actions = {
                        if (cart.isNotEmpty()) {
                            Box(modifier = Modifier.padding(end = 12.dp)) {
                                PharmacyBadgePill(
                                    text = "${cart.size} line${if (cart.size == 1) "" else "s"}",
                                    containerColor = PrimaryContainer,
                                    contentColor = OnPrimaryContainer
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Background)
                )
                HorizontalDivider(color = OutlineSubtle, thickness = 1.dp)
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (mutationState.errorMessage != null) {
                Surface(
                    color = ErrorBg,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Error.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = Error, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(mutationState.errorMessage, color = Error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 12.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // 1. Search & Quick-Pick Medicine
                item {
                    PharmacyCard {
                        Column(modifier = Modifier.padding(16.dp)) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = {
                                    searchQuery = it
                                    selectedProduct = null
                                    selectedBatch = null
                                },
                                placeholder = { Text("Type medicine name or salt (instant dictionary)...") },
                                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = OnSurfaceVariant) },
                                trailingIcon = {
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(
                                            onClick = {
                                                searchQuery = ""
                                                selectedProduct = null
                                                selectedBatch = null
                                            },
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(Icons.Filled.Close, contentDescription = "Clear", tint = OnSurfaceVariant)
                                        }
                                    }
                                },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("medicine_search_input"),
                                shape = RoundedCornerShape(14.dp),
                                colors = pharmacyTextFieldColors()
                            )

                            // Quick-Pick popular pills when idle
                            if (products.isEmpty() && searchQuery.isBlank()) {
                                Spacer(modifier = Modifier.height(10.dp))
                                PharmacyWellCard {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            Icons.Outlined.Inventory2,
                                            contentDescription = null,
                                            tint = OnSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = "Type any medicine name or salt above to search the instant dictionary and quick-add to billing.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = OnSurfaceVariant
                                        )
                                    }
                                }
                            } else if (searchQuery.isBlank() && selectedProduct == null && quickPickProducts.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(10.dp))
                                Text("Quick add", style = MaterialTheme.typography.labelMedium, color = OnSurfaceVariant)
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    quickPickProducts.forEach { prod ->
                                        SuggestionChip(
                                            onClick = { selectProductForBilling(prod) },
                                            label = { Text(prod.name, style = MaterialTheme.typography.labelMedium) },
                                            shape = RoundedCornerShape(12.dp)
                                        )
                                    }
                                }
                            }

                            // Instant Medicine Dictionary Dropdown (Store Stock + Offline Catalog)
                            if (searchQuery.isNotBlank() && selectedProduct == null) {
                                Spacer(modifier = Modifier.height(10.dp))
                                MedicineDictionaryPopup(
                                    visible = dictionaryHits.isNotEmpty(),
                                    query = searchQuery,
                                    hits = dictionaryHits,
                                    dictionaryActionLabel = "Add & Bill",
                                    onSelectStoreProduct = { product -> selectProductForBilling(product) },
                                    onSelectDictionaryEntry = { entry ->
                                        if (onQuickStockDictionaryMedicine != null) {
                                            quickAddDictionaryEntry = entry
                                        }
                                    }
                                )
                            }

                            // Selected Medicine Action Card
                            if (selectedProduct != null) {
                                Spacer(modifier = Modifier.height(12.dp))
                                if (productBatches.isEmpty()) {
                                    Text(
                                        "No active in-stock batches for this medicine",
                                        color = Error,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                } else {
                                    if (gstApplied) {
                                        PharmacyWellCard(
                                            containerColor = PrimaryContainer.copy(alpha = 0.55f),
                                            borderColor = Primary.copy(alpha = 0.25f)
                                        ) {
                                            Text(
                                                text = "HSN ${selectedProduct!!.hsnCode.ifBlank { "3004" }} · GST ${GstTaxEngine.formatRate(selectedProduct!!.taxRate)} (Inclusive in MRP)",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = OnPrimaryContainer,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(8.dp))
                                    }
                                    if (productBatches.size > 1) {
                                        Text("Select Batch", style = MaterialTheme.typography.labelMedium, color = OnSurfaceVariant)
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            val sdf = remember { SimpleDateFormat("MM/yy", Locale.getDefault()) }
                                            productBatches.forEach { b ->
                                                val isSelected = selectedBatch?.id == b.id
                                                val expStr = if (b.expiryDate > 0) sdf.format(Date(b.expiryDate)) else "N/A"
                                                FilterChip(
                                                    selected = isSelected,
                                                    onClick = {
                                                        FeedbackEngine.tick()
                                                        selectedBatch = b
                                                        itemPrice = b.sellingPrice.toString()
                                                    },
                                                    label = { Text("${b.batchNumber} (${b.quantity}) · $expStr") }
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(10.dp))
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        // Calm tactile stepper
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = SurfaceWell,
                                            border = BorderStroke(1.dp, OutlineStrong)
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                IconButton(
                                                    onClick = {
                                                        if (itemQuantity > 1) {
                                                            FeedbackEngine.tick()
                                                            itemQuantity--
                                                        }
                                                    },
                                                    modifier = Modifier.size(48.dp)
                                                ) {
                                                    Icon(Icons.Filled.Remove, contentDescription = "Decrease quantity")
                                                }
                                                Text(
                                                    text = "$itemQuantity",
                                                    style = MaterialTheme.typography.titleMedium,
                                                    modifier = Modifier.padding(horizontal = 6.dp)
                                                )
                                                IconButton(
                                                    onClick = {
                                                        val maxQty = selectedBatch?.quantity ?: 999
                                                        if (itemQuantity < maxQty) {
                                                            FeedbackEngine.tick()
                                                            itemQuantity++
                                                        }
                                                    },
                                                    modifier = Modifier.size(48.dp)
                                                ) {
                                                    Icon(Icons.Filled.Add, contentDescription = "Increase quantity")
                                                }
                                            }
                                        }

                                        Spacer(modifier = Modifier.width(10.dp))

                                        Button(
                                            onClick = {
                                                val p = itemPrice.toDoubleOrNull() ?: selectedProduct!!.sellingPrice
                                                if (selectedBatch != null && itemQuantity > 0) {
                                                    val existingIdx = cart.indexOfFirst { it.batch.id == selectedBatch!!.id }
                                                    if (existingIdx >= 0) {
                                                        val existing = cart[existingIdx]
                                                        cart[existingIdx] = existing.copy(quantity = existing.quantity + itemQuantity)
                                                    } else {
                                                        val prod = selectedProduct!!
                                                        val resolvedRate = if (prod.taxRate > 0.0 || prod.hsnCode.isNotBlank()) prod.taxRate else storeSettings.taxRate
                                                        cart.add(
                                                            CartItem(
                                                                product = prod,
                                                                batch = selectedBatch!!,
                                                                quantity = itemQuantity,
                                                                unitPrice = p,
                                                                hsnCode = prod.hsnCode.ifBlank { "3004" },
                                                                gstRate = resolvedRate
                                                            )
                                                        )
                                                    }
                                                    FeedbackEngine.itemAdded()
                                                    selectedProduct = null
                                                    selectedBatch = null
                                                    searchQuery = ""
                                                    itemQuantity = 1
                                                } else {
                                                    FeedbackEngine.error()
                                                }
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .testTag("add_item_to_cart_button"),
                                            shape = RoundedCornerShape(12.dp)
                                        ) {
                                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Add · ₹${"%,.0f".format((itemPrice.toDoubleOrNull() ?: 0.0) * itemQuantity)}")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 2. Cart Items
                item {
                    PharmacyCard {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text("Bill Items", style = MaterialTheme.typography.titleSmall, color = OnBackground)
                                    if (cart.isNotEmpty()) {
                                        PharmacyBadgePill(
                                            text = "${cart.sumOf { it.quantity }} qty",
                                            containerColor = PrimaryContainer,
                                            contentColor = OnPrimaryContainer
                                        )
                                    }
                                }
                                if (cart.isNotEmpty()) {
                                    TextButton(
                                        onClick = {
                                            FeedbackEngine.removeItem()
                                            cart.clear()
                                        },
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp)
                                    ) {
                                        Text("Clear", color = Error, style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }

                            if (cart.isEmpty()) {
                                Spacer(modifier = Modifier.height(8.dp))
                                PharmacyWellCard {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 16.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            Icons.Outlined.ReceiptLong,
                                            contentDescription = null,
                                            tint = OnSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            "Tap a medicine above to add it to this bill",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = OnSurfaceVariant
                                        )
                                    }
                                }
                            } else {
                                Spacer(modifier = Modifier.height(6.dp))
                                cart.forEachIndexed { index, item ->
                                    val itemBreakdown = remember(item.subtotal, item.gstRate, item.hsnCode, effectiveTaxType) {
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
                                            Text(item.product.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                "${item.quantity} × ₹${"%,.2f".format(item.unitPrice)} · ${item.batch.batchNumber}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = OnSurfaceVariant
                                            )
                                            if (gstApplied) {
                                                Text(
                                                    "HSN ${item.hsnCode} · GST ${GstTaxEngine.formatRate(item.gstRate)} (Tax ₹${"%,.2f".format(itemBreakdown.taxAmount)})",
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
                                                    cart.removeAt(index)
                                                },
                                                modifier = Modifier.size(48.dp)
                                            ) {
                                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove", tint = Error, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    }
                                    if (index < cart.lastIndex) {
                                        HorizontalDivider(color = OutlineSubtle)
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. Customer, GST Mode & Payment
                item {
                    PharmacyCard {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text("Customer & Payment", style = MaterialTheme.typography.titleSmall, color = OnBackground)
                            Spacer(modifier = Modifier.height(10.dp))

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = selectedCustomer == null,
                                    onClick = {
                                        FeedbackEngine.tick()
                                        selectedCustomer = null
                                    },
                                    label = { Text("Walk-in") },
                                    shape = RoundedCornerShape(12.dp)
                                )
                                customers.forEach { cust ->
                                    FilterChip(
                                        selected = selectedCustomer?.id == cust.id,
                                        onClick = {
                                            FeedbackEngine.tick()
                                            selectedCustomer = cust
                                        },
                                        label = { Text(cust.name) },
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                }
                            }

                            if (selectedCustomer == null) {
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = walkInCustomerName,
                                    onValueChange = { walkInCustomerName = it },
                                    label = { Text("Customer Name") },
                                    singleLine = true,
                                    colors = pharmacyTextFieldColors(),
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                )
                            } else if (selectedCustomer!!.balance > 0) {
                                Spacer(modifier = Modifier.height(8.dp))
                                PharmacyWellCard(
                                    containerColor = ErrorBg,
                                    borderColor = Error.copy(alpha = 0.35f)
                                ) {
                                    Text(
                                        "Existing khata balance: ₹${"%,.2f".format(selectedCustomer!!.balance)}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Error,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "GST & Tax Breakdown",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = OnBackground
                                    )
                                    Text(
                                        if (gstApplied) "Inclusive in MRP · Shown on receipt" else "Turned off (Non-GST bill)",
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
                                    modifier = Modifier.testTag("billing_gst_toggle_switch")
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
                                                    if (mode == GstTaxType.INTRA_STATE) "CGST + SGST (Local)"
                                                    else "IGST (Inter-State)"
                                                )
                                            },
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.testTag("billing_gst_mode_${mode.name.lowercase()}")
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
                                            GstSummaryLine("Taxable Value", gstSummary.taxableTotal)
                                            if (selectedTaxType == GstTaxType.INTER_STATE) {
                                                GstSummaryLine("IGST (Inter-State)", gstSummary.igstTotal)
                                            } else {
                                                GstSummaryLine("CGST", gstSummary.cgstTotal)
                                                GstSummaryLine("SGST", gstSummary.sgstTotal)
                                            }
                                            HorizontalDivider(color = OutlineSubtle, modifier = Modifier.padding(vertical = 2.dp))
                                            GstSummaryLine("Total GST (Incl. in MRP)", gstSummary.taxTotal, highlight = true)
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(14.dp))

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf("Cash", "UPI", "Card", "Dues").forEach { mode ->
                                    FilterChip(
                                        selected = selectedPaymentMethod == mode,
                                        onClick = {
                                            FeedbackEngine.tick()
                                            selectedPaymentMethod = mode
                                        },
                                        label = { Text(mode) },
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            OutlinedTextField(
                                value = amountPaidText,
                                onValueChange = { amountPaidText = it },
                                label = { Text("Amount Paid (₹)") },
                                placeholder = { Text("Full ₹${"%,.2f".format(totalAmount)}") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                colors = pharmacyTextFieldColors(),
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            )
                        }
                    }
                }
            }

            // Bottom Checkout Dock
            PharmacyStickyBottomBar {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = if (cart.isEmpty() || !gstApplied) "Total" else "Total (Incl. GST ₹${"%,.2f".format(gstSummary.taxTotal)})",
                            style = MaterialTheme.typography.labelMedium,
                            color = OnSurfaceVariant
                        )
                        Text(
                            "₹${"%,.2f".format(totalAmount)}",
                            style = MaterialTheme.typography.headlineMedium,
                            color = OnBackground
                        )
                    }

                    Button(
                        onClick = {
                            if (cart.isNotEmpty()) {
                                val summarySnapshot = gstSummary
                                val paidSnapshot = effectiveAmountPaid
                                val itemsPayload = cart.map {
                                    mapOf(
                                        "batchId" to it.batch.id,
                                        "batchNumber" to it.batch.batchNumber,
                                        "productId" to it.product.id,
                                        "productName" to it.product.name,
                                        "hsnCode" to it.hsnCode,
                                        "gstRate" to if (gstApplied) it.gstRate else 0.0,
                                        "quantity" to it.quantity,
                                        "price" to it.unitPrice
                                    )
                                }
                                val custName = selectedCustomer?.name ?: walkInCustomerName.ifEmpty { "Walk-in Customer" }
                                onSubmitSale(
                                    selectedCustomer?.id,
                                    custName,
                                    itemsPayload,
                                    selectedPaymentMethod,
                                    paidSnapshot,
                                    effectiveTaxType.code
                                ) { inv ->
                                    FeedbackEngine.paymentSuccess()
                                    completedGstSummary = summarySnapshot
                                    completedAmountPaid = paidSnapshot
                                    completedInvoiceNumber = inv
                                }
                            }
                        },
                        enabled = cart.isNotEmpty() && !mutationState.isLoading,
                        modifier = Modifier
                            .height(50.dp)
                            .testTag("complete_sale_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        if (mutationState.isLoading) {
                            CircularProgressIndicator(color = Color.White, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Complete Bill", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }

    if (completedInvoiceNumber != null) {
        val receiptTotals = completedGstSummary ?: gstSummary
        val receiptPaid = completedAmountPaid
        val resetBill: () -> Unit = {
            FeedbackEngine.tap()
            completedInvoiceNumber = null
            completedGstSummary = null
            onClearMutationState()
            cart.clear()
            selectedProduct = null
            selectedBatch = null
            searchQuery = ""
            amountPaidText = ""
        }

        MinimalDialog(
            title = "Bill Completed",
            subtitle = completedInvoiceNumber ?: "",
            icon = Icons.Filled.Done,
            iconTint = Success,
            iconBackground = SuccessBg,
            onDismiss = {
                completedInvoiceNumber = null
                completedGstSummary = null
                onClearMutationState()
                cart.clear()
            },
            actions = {
                MinimalActionRow(
                    primaryLabel = "New Bill",
                    onPrimary = resetBill,
                    secondaryLabel = if (onNavigateBack != null) "Done" else null,
                    onSecondary = if (onNavigateBack != null) {
                        {
                            completedInvoiceNumber = null
                            completedGstSummary = null
                            onClearMutationState()
                            onNavigateBack()
                        }
                    } else null,
                    primaryTestTag = "receipt_new_bill_btn"
                )
            }
        ) {
            PharmacyWellCard {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (receiptTotals.taxType != GstTaxType.NO_GST) {
                        GstSummaryLine("Taxable Value", receiptTotals.taxableTotal)
                        if (receiptTotals.taxType == GstTaxType.INTER_STATE) {
                            GstSummaryLine("IGST", receiptTotals.igstTotal)
                        } else {
                            GstSummaryLine("CGST", receiptTotals.cgstTotal)
                            GstSummaryLine("SGST", receiptTotals.sgstTotal)
                        }
                        GstSummaryLine("Total GST (Incl.)", receiptTotals.taxTotal, highlight = true)
                        HorizontalDivider(color = OutlineSubtle, modifier = Modifier.padding(vertical = 2.dp))
                    }
                    GstSummaryLine("Bill Total", receiptTotals.grossTotal, highlight = true)
                    GstSummaryLine("Paid", receiptPaid)
                }
            }
            if (receiptPaid < receiptTotals.grossTotal) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Balance added to khata: ₹${"%,.2f".format(receiptTotals.grossTotal - receiptPaid)}",
                    color = Error,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }

    quickAddDictionaryEntry?.let { entry ->
        QuickDictionaryStockSheet(
            entry = entry,
            isLoading = mutationState.isLoading,
            onDismiss = { quickAddDictionaryEntry = null },
            onConfirmCreateAndStock = { name, generic, category, mfg, unit, hsn, gst, batchNum, expMs, cost, mrp, qty ->
                onQuickStockDictionaryMedicine?.invoke(
                    name, generic, category, mfg, unit, hsn, gst, batchNum, expMs, cost, mrp, qty
                ) { createdProduct, createdBatch ->
                    quickAddDictionaryEntry = null
                    selectedProduct = createdProduct
                    selectedBatch = createdBatch
                    searchQuery = createdProduct.name
                    itemPrice = createdBatch.sellingPrice.toString()
                    itemQuantity = 1
                }
            }
        )
    }
}

@Composable
private fun GstSummaryLine(label: String, amount: Double, highlight: Boolean = false) {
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
