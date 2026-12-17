package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.domain.models.Product
import com.example.ui.theme.*
import com.example.util.DictionaryMedicine
import com.example.util.FeedbackEngine
import com.example.util.GstTaxEngine
import com.example.util.MedicineSearchHit
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun buildDictionaryHighlightText(
    text: String,
    query: String,
    highlightColor: Color = Primary
): AnnotatedString {
    val cleanQuery = query.trim()
    if (cleanQuery.isEmpty() || text.isEmpty()) return AnnotatedString(text)
    val start = text.indexOf(cleanQuery, ignoreCase = true)
    if (start < 0) return AnnotatedString(text)
    val end = (start + cleanQuery.length).coerceAtMost(text.length)
    return buildAnnotatedString {
        if (start > 0) append(text.substring(0, start))
        withStyle(
            SpanStyle(
                color = highlightColor,
                fontWeight = FontWeight.ExtraBold,
                background = PrimaryContainer.copy(alpha = 0.6f)
            )
        ) {
            append(text.substring(start, end))
        }
        if (end < text.length) append(text.substring(end))
    }
}

@Composable
fun MedicineDictionaryPopup(
    visible: Boolean,
    query: String,
    hits: List<MedicineSearchHit>,
    dictionaryActionLabel: String = "+ Add",
    maxHeight: Dp = 280.dp,
    onSelectStoreProduct: (Product) -> Unit,
    onSelectDictionaryEntry: (DictionaryMedicine) -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible && hits.isNotEmpty(),
        enter = fadeIn(tween(140)) + expandVertically(tween(180)),
        exit = fadeOut(tween(110)) + shrinkVertically(tween(150)),
        modifier = modifier
    ) {
        Surface(
            color = Surface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.25.dp, Primary.copy(alpha = 0.45f)),
            shadowElevation = 8.dp,
            tonalElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("medicine_dictionary_popup")
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header Strip
                Surface(
                    color = PrimaryContainer.copy(alpha = 0.72f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.MenuBook,
                                contentDescription = null,
                                tint = Primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Medicine Dictionary",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = OnPrimaryContainer
                            )
                        }
                        Text(
                            text = "${hits.size} instant match${if (hits.size == 1) "" else "es"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Primary
                        )
                    }
                }

                // Bounded scrollable list (safe inside parent LazyColumn)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxHeight)
                        .verticalScroll(rememberScrollState())
                ) {
                    hits.forEachIndexed { idx, hit ->
                        when (hit) {
                            is MedicineSearchHit.StoreMatch -> {
                                StoreDictionaryRow(
                                    product = hit.product,
                                    query = query,
                                    matchHint = hit.matchHint,
                                    onClick = {
                                        FeedbackEngine.tick()
                                        onSelectStoreProduct(hit.product)
                                    },
                                    modifier = Modifier.testTag("dict_store_hit_${hit.product.id}")
                                )
                            }

                            is MedicineSearchHit.DictionaryMatch -> {
                                CatalogDictionaryRow(
                                    entry = hit.entry,
                                    query = query,
                                    matchHint = hit.matchHint,
                                    existingStoreProduct = hit.existingStoreProduct,
                                    actionLabel = dictionaryActionLabel,
                                    onClick = {
                                        FeedbackEngine.tick()
                                        onSelectDictionaryEntry(hit.entry)
                                    },
                                    modifier = Modifier.testTag("dict_catalog_hit_$idx")
                                )
                            }
                        }

                        if (idx < hits.lastIndex) {
                            HorizontalDivider(
                                color = Outline,
                                modifier = Modifier.padding(horizontal = 12.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StoreDictionaryRow(
    product: Product,
    query: String,
    matchHint: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val stockColor = when {
        product.totalStock <= 0 -> Error
        product.totalStock <= product.reorderLevel.coerceAtLeast(5) -> Warning
        else -> Success
    }
    val stockBg = when {
        product.totalStock <= 0 -> ErrorBg
        product.totalStock <= product.reorderLevel.coerceAtLeast(5) -> WarningBg
        else -> SuccessBg
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = buildDictionaryHighlightText(product.name, query),
                    style = MaterialTheme.typography.titleSmall,
                    color = OnBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Surface(
                    color = stockBg,
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = if (product.totalStock > 0) "${product.totalStock} left" else "Out of stock",
                        style = MaterialTheme.typography.labelSmall,
                        color = stockColor,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            if (product.genericName.isNotBlank()) {
                Text(
                    text = buildDictionaryHighlightText(product.genericName, query),
                    style = MaterialTheme.typography.bodySmall,
                    color = OnSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            val prodHsn = product.hsnCode.ifBlank { "3004" }
            Text(
                text = listOfNotNull(
                    product.unit.takeIf { it.isNotBlank() },
                    "HSN $prodHsn (${GstTaxEngine.formatRate(product.taxRate)})",
                    matchHint.takeIf { it != "In Store" }
                ).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = OnSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = "₹${"%,.2f".format(product.sellingPrice)}",
                style = MaterialTheme.typography.titleSmall,
                color = Primary,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Store Stock",
                style = MaterialTheme.typography.labelSmall,
                color = Success
            )
        }
    }
}

@Composable
private fun CatalogDictionaryRow(
    entry: DictionaryMedicine,
    query: String,
    matchHint: String,
    existingStoreProduct: Product?,
    actionLabel: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = buildDictionaryHighlightText(entry.brandName, query),
                    style = MaterialTheme.typography.titleSmall,
                    color = OnBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (existingStoreProduct != null) {
                    Surface(
                        color = SuccessBg,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = "In Store (${existingStoreProduct.totalStock})",
                            style = MaterialTheme.typography.labelSmall,
                            color = Success,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                } else if (matchHint == "Salt Match" || matchHint == "Did you mean?" || matchHint == "Close Match") {
                    Surface(
                        color = SurfaceVariant,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = matchHint,
                            style = MaterialTheme.typography.labelSmall,
                            color = OnSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            if (entry.genericSalt.isNotBlank()) {
                Text(
                    text = buildDictionaryHighlightText(entry.genericSalt, query),
                    style = MaterialTheme.typography.bodySmall,
                    color = OnSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = listOfNotNull(
                    entry.packUnit.takeIf { it.isNotBlank() },
                    entry.manufacturer.takeIf { it.isNotBlank() },
                    "HSN ${entry.hsnCode} (${GstTaxEngine.formatRate(entry.gstRate)})"
                ).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = OnSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (entry.indicativeMrp > 0.0) {
                Text(
                    text = "₹${"%,.2f".format(entry.indicativeMrp)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = OnBackground,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Surface(
                color = PrimaryContainer,
                shape = RoundedCornerShape(8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = if (actionLabel.contains("Fill", ignoreCase = true)) Icons.Filled.AutoAwesome else Icons.Filled.Add,
                        contentDescription = null,
                        tint = Primary,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = actionLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = Primary,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
fun QuickDictionaryStockSheet(
    entry: DictionaryMedicine,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onConfirmCreateAndStock: (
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
        quantity: Int
    ) -> Unit
) {
    val defaultBatch = remember(entry) {
        val mmyy = SimpleDateFormat("MMyy", Locale.getDefault()).format(Date())
        "B-$mmyy"
    }
    var batchNumber by remember(entry) { mutableStateOf(defaultBatch) }
    var expiryMonths by remember { mutableStateOf("12") }
    var quantityText by remember { mutableStateOf("10") }
    var sellingPriceText by remember(entry) {
        mutableStateOf(if (entry.indicativeMrp > 0) entry.indicativeMrp.toString() else "")
    }
    var purchasePriceText by remember(entry) {
        val estCost = (entry.indicativeMrp * 0.75)
        mutableStateOf(if (estCost > 0) "%.2f".format(Locale.US, estCost) else "")
    }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    MinimalBottomSheet(
        title = "Quick Add & Stock",
        subtitle = "${entry.brandName} · ${entry.genericSalt}",
        onDismiss = onDismiss,
        footer = {
            MinimalActionRow(
                primaryLabel = "Add & Use in Bill",
                primaryLoading = isLoading,
                primaryEnabled = !isLoading,
                onPrimary = {
                    val qty = quantityText.toIntOrNull() ?: 0
                    val mrp = sellingPriceText.toDoubleOrNull() ?: 0.0
                    val cost = purchasePriceText.toDoubleOrNull() ?: (mrp * 0.75)
                    val months = (expiryMonths.toIntOrNull() ?: 12).coerceIn(1, 120)
                    if (batchNumber.isBlank() || qty <= 0 || mrp <= 0.0) {
                        FeedbackEngine.error()
                        errorMsg = "Enter batch number, quantity (> 0), and MRP (> 0)."
                        return@MinimalActionRow
                    }
                    errorMsg = null
                    val expMs = System.currentTimeMillis() + months.toLong() * 30L * 24L * 60L * 60L * 1000L
                    FeedbackEngine.itemAdded()
                    onConfirmCreateAndStock(
                        entry.brandName,
                        entry.genericSalt,
                        entry.category,
                        entry.manufacturer,
                        entry.packUnit,
                        entry.hsnCode,
                        entry.gstRate,
                        batchNumber.trim(),
                        expMs,
                        cost.coerceAtLeast(0.0),
                        mrp,
                        qty
                    )
                },
                onSecondary = onDismiss,
                primaryTestTag = "quick_dict_stock_submit_btn"
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                color = PrimaryContainer.copy(alpha = 0.4f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Inventory2, contentDescription = null, tint = Primary, modifier = Modifier.size(18.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${entry.packUnit} · ${entry.manufacturer.ifBlank { entry.category }}",
                            style = MaterialTheme.typography.labelLarge,
                            color = OnPrimaryContainer
                        )
                        Text(
                            text = "HSN ${entry.hsnCode} · GST ${GstTaxEngine.formatRate(entry.gstRate)} (Auto-filled from Dictionary)",
                            style = MaterialTheme.typography.bodySmall,
                            color = Primary
                        )
                    }
                }
            }

            if (errorMsg != null) {
                Text(errorMsg!!, style = MaterialTheme.typography.bodySmall, color = Error)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = batchNumber,
                    onValueChange = { batchNumber = it },
                    label = { Text("Batch No. *") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).testTag("quick_dict_batch_input")
                )
                OutlinedTextField(
                    value = expiryMonths,
                    onValueChange = { expiryMonths = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Expiry (Months)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = quantityText,
                    onValueChange = { quantityText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Opening Qty *") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).testTag("quick_dict_qty_input")
                )
                OutlinedTextField(
                    value = purchasePriceText,
                    onValueChange = { purchasePriceText = it },
                    label = { Text("Cost (₹)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = sellingPriceText,
                    onValueChange = { sellingPriceText = it },
                    label = { Text("MRP (₹) *") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).testTag("quick_dict_mrp_input")
                )
            }
        }
    }
}
