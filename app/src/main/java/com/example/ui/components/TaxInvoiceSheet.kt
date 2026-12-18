package com.example.ui.components

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.util.FeedbackEngine
import com.example.util.GstTaxType
import com.example.util.InvoiceDocumentManager
import com.example.util.InvoiceKind
import com.example.util.NormalizedInvoice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val InvoiceGreen = Color(0xFF2D6A2E)
private val InvoiceTint = Color(0xFFF0F7F1)
private val InvoiceInk = Color(0xFF121C14)
private val InvoiceMuted = Color(0xFF4F5F53)
private val InvoiceBorder = Color(0xFF5A8F5B)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaxInvoiceSheet(
    invoice: NormalizedInvoice,
    onDismiss: () -> Unit,
    onSettleInvoice: ((NormalizedInvoice) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var busyAction by remember { mutableStateOf<String?>(null) }

    val upiUri = remember(invoice) {
        InvoiceDocumentManager.buildUpiPaymentUri(
            upiId = invoice.upiId,
            payeeName = invoice.storeName,
            amount = invoice.upiPayableAmount,
            invoiceNumber = invoice.invoiceNumber
        )
    }
    var qrBitmap by remember(upiUri) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(upiUri) {
        qrBitmap = if (upiUri.isNotBlank()) {
            withContext(Dispatchers.Default) {
                InvoiceDocumentManager.generateQrBitmap(upiUri, 240)
            }
        } else null
    }

    BackHandler(onBack = onDismiss)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                FeedbackEngine.tap()
                                onDismiss()
                            },
                            modifier = Modifier.testTag("invoice_close_btn")
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Close invoice")
                        }
                    },
                    title = {
                        Column {
                            Text(
                                text = invoice.titleBadge,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${invoice.invoiceNumber} • ${invoice.partyName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = {
                                if (busyAction != null) return@IconButton
                                FeedbackEngine.tap()
                                scope.launch {
                                    busyAction = "DOWNLOAD"
                                    val pdfRes = InvoiceDocumentManager.generateTaxInvoicePdfFile(context, invoice)
                                    val savedMsg = pdfRes.fold(
                                        onSuccess = { file ->
                                            val dl = InvoiceDocumentManager.saveInvoiceToDownloads(context, file)
                                            FeedbackEngine.actionComplete()
                                            dl.fold(
                                                onSuccess = { name -> "Saved PDF to Downloads/PharmacyOS/$name" },
                                                onFailure = { "PDF generated (${file.name})" }
                                            )
                                        },
                                        onFailure = {
                                            FeedbackEngine.error()
                                            "Failed to generate PDF: ${it.message}"
                                        }
                                    )
                                    busyAction = null
                                    snackbarHostState.showSnackbar(savedMsg)
                                }
                            },
                            enabled = busyAction == null,
                            modifier = Modifier.testTag("invoice_download_btn")
                        ) {
                            if (busyAction == "DOWNLOAD") {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.Download, contentDescription = "Download PDF")
                            }
                        }
                        IconButton(
                            onClick = {
                                if (busyAction != null) return@IconButton
                                FeedbackEngine.tap()
                                scope.launch {
                                    busyAction = "SHARE"
                                    val res = InvoiceDocumentManager.shareTaxInvoicePdf(context, invoice)
                                    busyAction = null
                                    res.onSuccess { FeedbackEngine.actionComplete() }
                                    res.onFailure {
                                        FeedbackEngine.error()
                                        snackbarHostState.showSnackbar("Share failed: ${it.message ?: "Unable to share"}")
                                    }
                                }
                            },
                            enabled = busyAction == null,
                            modifier = Modifier.testTag("invoice_share_btn")
                        ) {
                            if (busyAction == "SHARE") {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.Share, contentDescription = "Share Invoice PDF")
                            }
                        }
                        IconButton(
                            onClick = {
                                if (busyAction != null) return@IconButton
                                FeedbackEngine.tap()
                                scope.launch {
                                    busyAction = "PRINT"
                                    val res = InvoiceDocumentManager.printTaxInvoice(context, invoice)
                                    busyAction = null
                                    res.onSuccess { FeedbackEngine.actionComplete() }
                                    res.onFailure {
                                        FeedbackEngine.error()
                                        snackbarHostState.showSnackbar("Print failed: ${it.message ?: "Unable to print"}")
                                    }
                                }
                            },
                            enabled = busyAction == null,
                            modifier = Modifier.testTag("invoice_print_btn")
                        ) {
                            if (busyAction == "PRINT") {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.Print, contentDescription = "Print Invoice")
                            }
                        }
                    }
                )
            },
            bottomBar = {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 2.dp,
                    shadowElevation = 4.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (invoice.outstanding > 0.01 && onSettleInvoice != null) {
                            val settleLabel = if (invoice.kind == InvoiceKind.PURCHASE) {
                                "Pay Udhar ₹${InvoiceDocumentManager.formatMoney(invoice.outstanding)}"
                            } else {
                                "Collect Due ₹${InvoiceDocumentManager.formatMoney(invoice.outstanding)}"
                            }
                            Button(
                                onClick = {
                                    FeedbackEngine.tap()
                                    onSettleInvoice(invoice)
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = InvoiceGreen,
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("invoice_settle_btn")
                            ) {
                                Icon(Icons.Default.Payments, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(settleLabel, fontWeight = FontWeight.Bold)
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                        OutlinedButton(
                            onClick = {
                                if (busyAction != null) return@OutlinedButton
                                FeedbackEngine.tap()
                                scope.launch {
                                    busyAction = "DOWNLOAD"
                                    val pdfRes = InvoiceDocumentManager.generateTaxInvoicePdfFile(context, invoice)
                                    val msg = pdfRes.fold(
                                        onSuccess = { file ->
                                            FeedbackEngine.actionComplete()
                                            InvoiceDocumentManager.saveInvoiceToDownloads(context, file).fold(
                                                onSuccess = { "Downloaded $it to Downloads/PharmacyOS" },
                                                onFailure = { "Saved ${file.name}" }
                                            )
                                        },
                                        onFailure = {
                                            FeedbackEngine.error()
                                            "Failed: ${it.message}"
                                        }
                                    )
                                    busyAction = null
                                    snackbarHostState.showSnackbar(msg)
                                }
                            },
                            enabled = busyAction == null,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("invoice_footer_download_btn")
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("PDF")
                        }
                        OutlinedButton(
                            onClick = {
                                if (busyAction != null) return@OutlinedButton
                                FeedbackEngine.tap()
                                scope.launch {
                                    busyAction = "SHARE"
                                    val res = InvoiceDocumentManager.shareTaxInvoicePdf(context, invoice)
                                    busyAction = null
                                    res.onSuccess { FeedbackEngine.actionComplete() }
                                    res.onFailure {
                                        FeedbackEngine.error()
                                        snackbarHostState.showSnackbar(it.message ?: "Share failed")
                                    }
                                }
                            },
                            enabled = busyAction == null,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("invoice_footer_share_btn")
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Share")
                        }
                        Button(
                            onClick = {
                                if (busyAction != null) return@Button
                                FeedbackEngine.tap()
                                scope.launch {
                                    busyAction = "PRINT"
                                    val res = InvoiceDocumentManager.printTaxInvoice(context, invoice)
                                    busyAction = null
                                    res.onSuccess { FeedbackEngine.actionComplete() }
                                    res.onFailure {
                                        FeedbackEngine.error()
                                        snackbarHostState.showSnackbar(it.message ?: "Print failed")
                                    }
                                }
                            },
                            enabled = busyAction == null,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("invoice_footer_print_btn")
                        ) {
                            Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Print")
                        }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 760.dp),
                    color = Color.White,
                    shape = RoundedCornerShape(4.dp),
                    border = BorderStroke(1.2.dp, InvoiceBorder),
                    shadowElevation = 2.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp)
                    ) {
                        // Store Header
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .background(InvoiceGreen, RoundedCornerShape(6.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "+",
                                    color = Color.White,
                                    fontSize = 26.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = invoice.storeName,
                                    color = InvoiceGreen,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                val sub = listOfNotNull(
                                    invoice.storeAddress.takeIf { it.isNotBlank() },
                                    invoice.storePhone.takeIf { it.isNotBlank() }?.let { "Ph: $it" }
                                ).joinToString("  |  ")
                                if (sub.isNotBlank()) {
                                    Text(
                                        text = sub,
                                        color = InvoiceMuted,
                                        fontSize = 11.sp,
                                        lineHeight = 14.sp
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        HorizontalDivider(color = InvoiceGreen, thickness = 1.dp)
                        Text(
                            text = invoice.storeTagline,
                            color = InvoiceInk,
                            fontSize = 11.sp,
                            fontStyle = FontStyle.Italic,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                        )
                        HorizontalDivider(color = InvoiceGreen, thickness = 1.dp)
                        Spacer(Modifier.height(6.dp))

                        // Tax Invoice Banner
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(InvoiceTint)
                                .border(1.dp, InvoiceBorder)
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "GSTIN: ${invoice.storeGstin.ifBlank { "—" }}",
                                    color = InvoiceInk,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                if (invoice.storeDlNo.isNotBlank()) {
                                    Text(
                                        text = "DL No: ${invoice.storeDlNo}",
                                        color = InvoiceInk,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            Text(
                                text = invoice.titleBadge,
                                color = InvoiceGreen,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.ExtraBold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = invoice.copyLabel,
                                color = InvoiceInk,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.End,
                                modifier = Modifier.weight(0.9f)
                            )
                        }

                        // Party + Invoice Details Box
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, InvoiceBorder)
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1.15f)
                                    .border(0.5.dp, InvoiceBorder)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(InvoiceTint)
                                        .border(0.5.dp, InvoiceBorder)
                                        .padding(4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = invoice.partyHeading,
                                        color = InvoiceInk,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Column(
                                    modifier = Modifier.padding(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    InvoiceMetaRow("M/S", invoice.partyName, boldVal = true)
                                    if (invoice.partyContactPerson.isNotBlank()) InvoiceMetaRow("C.Person", invoice.partyContactPerson)
                                    if (invoice.partyAddress.isNotBlank()) InvoiceMetaRow("Address", invoice.partyAddress)
                                    if (invoice.partyPhone.isNotBlank()) InvoiceMetaRow("Phone", invoice.partyPhone)
                                    if (invoice.partyGstin.isNotBlank()) InvoiceMetaRow("GSTIN", invoice.partyGstin)
                                    if (invoice.partyDlNo.isNotBlank()) InvoiceMetaRow("DL No.", invoice.partyDlNo)
                                    if (invoice.placeOfSupply.isNotBlank()) InvoiceMetaRow("Place", invoice.placeOfSupply)
                                }
                            }

                            Column(
                                modifier = Modifier
                                    .weight(0.85f)
                                    .border(0.5.dp, InvoiceBorder)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(InvoiceTint)
                                        .border(0.5.dp, InvoiceBorder)
                                        .padding(4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Invoice Details",
                                        color = InvoiceInk,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Column(
                                    modifier = Modifier.padding(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    InvoiceMetaRow("Invoice No.", invoice.invoiceNumber, boldVal = true)
                                    InvoiceMetaRow("Date", InvoiceDocumentManager.formatDate(invoice.invoiceDateMs), boldVal = true)
                                    InvoiceMetaRow("Pay Mode", invoice.paymentMethod)
                                    InvoiceMetaRow("Status", invoice.paymentStatus, boldVal = true)
                                    InvoiceMetaRow("Paid", "₹${InvoiceDocumentManager.formatMoney(invoice.amountPaid)}")
                                    if (invoice.outstanding > 0.0) {
                                        InvoiceMetaRow(
                                            label = "Udhar / Due",
                                            value = "₹${InvoiceDocumentManager.formatMoney(invoice.outstanding)}",
                                            boldVal = true,
                                            valueColor = Color(0xFFB42318)
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(6.dp))

                        // Horizontally scrollable clinical item grid
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, InvoiceBorder)
                                .horizontalScroll(rememberScrollState())
                        ) {
                            Row(
                                modifier = Modifier
                                    .background(InvoiceTint)
                                    .border(0.5.dp, InvoiceBorder)
                                    .padding(vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                InvoiceCell("Sr.", 30.dp, TextAlign.Center, bold = true, color = InvoiceGreen)
                                InvoiceCell("Name of Product", 150.dp, TextAlign.Start, bold = true, color = InvoiceGreen)
                                InvoiceCell("Batch", 64.dp, TextAlign.Center, bold = true, color = InvoiceGreen)
                                InvoiceCell("MFG", 58.dp, TextAlign.Center, bold = true, color = InvoiceGreen)
                                InvoiceCell("Expiry", 58.dp, TextAlign.Center, bold = true, color = InvoiceGreen)
                                InvoiceCell("HSN", 52.dp, TextAlign.Center, bold = true, color = InvoiceGreen)
                                InvoiceCell("Qty", 58.dp, TextAlign.Center, bold = true, color = InvoiceGreen)
                                InvoiceCell("MRP", 58.dp, TextAlign.End, bold = true, color = InvoiceGreen)
                                InvoiceCell("Rate", 58.dp, TextAlign.End, bold = true, color = InvoiceGreen)
                                InvoiceCell("Disc%", 46.dp, TextAlign.End, bold = true, color = InvoiceGreen)
                                InvoiceCell("Taxable", 74.dp, TextAlign.End, bold = true, color = InvoiceGreen)
                            }
                            invoice.items.forEach { it ->
                                Row(
                                    modifier = Modifier
                                        .border(0.5.dp, InvoiceBorder.copy(alpha = 0.45f))
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    InvoiceCell(it.srNo.toString(), 30.dp, TextAlign.Center)
                                    InvoiceCell(it.productName, 150.dp, TextAlign.Start, bold = true)
                                    InvoiceCell(it.batchNumber, 64.dp, TextAlign.Center)
                                    InvoiceCell(InvoiceDocumentManager.formatMonthYear(it.mfgDate), 58.dp, TextAlign.Center)
                                    InvoiceCell(InvoiceDocumentManager.formatMonthYear(it.expiryDate), 58.dp, TextAlign.Center)
                                    InvoiceCell(it.hsnCode, 52.dp, TextAlign.Center)
                                    InvoiceCell("${it.quantity} ${it.unit.take(4)}", 58.dp, TextAlign.Center)
                                    InvoiceCell(InvoiceDocumentManager.formatMoney(it.mrp), 58.dp, TextAlign.End)
                                    InvoiceCell(InvoiceDocumentManager.formatMoney(it.rate), 58.dp, TextAlign.End)
                                    InvoiceCell(
                                        if (it.discountPercent > 0.0) String.format("%.1f", it.discountPercent) else "—",
                                        46.dp,
                                        TextAlign.End
                                    )
                                    InvoiceCell(InvoiceDocumentManager.formatMoney(it.taxableAmount), 74.dp, TextAlign.End, bold = true)
                                }
                            }
                        }

                        // Totals + GST rows
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, InvoiceBorder)
                        ) {
                            if (invoice.taxType != GstTaxType.NO_GST && invoice.totalTax > 0.0) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = if (invoice.taxType == GstTaxType.INTER_STATE) "IGST Total" else "CGST + SGST",
                                        color = InvoiceInk,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = if (invoice.taxType == GstTaxType.INTER_STATE) {
                                            "₹${InvoiceDocumentManager.formatMoney(invoice.igstAmount)}"
                                        } else {
                                            "₹${InvoiceDocumentManager.formatMoney(invoice.cgstAmount)} + ₹${InvoiceDocumentManager.formatMoney(invoice.sgstAmount)} = ₹${InvoiceDocumentManager.formatMoney(invoice.totalTax)}"
                                        },
                                        color = InvoiceInk,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                HorizontalDivider(color = InvoiceBorder, thickness = 0.8.dp)
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(InvoiceTint)
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Total Qty: ${invoice.totalQty}" +
                                        if (invoice.totalDiscount > 0.0) "  •  Disc: ₹${InvoiceDocumentManager.formatMoney(invoice.totalDiscount)}" else "",
                                    color = InvoiceInk,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Total: ₹${InvoiceDocumentManager.formatMoney(invoice.totalAmount)}",
                                    color = InvoiceGreen,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }

                        // Total in words
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, InvoiceBorder)
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Total in words", color = InvoiceMuted, fontSize = 10.sp)
                                Text("(E & O.E.)", color = InvoiceMuted, fontSize = 10.sp)
                            }
                            Text(
                                text = InvoiceDocumentManager.numberToIndianWords(invoice.totalAmount),
                                color = InvoiceInk,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        // HSN Tax Summary
                        if (invoice.hsnRows.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, InvoiceBorder)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(InvoiceTint)
                                        .padding(horizontal = 6.dp, vertical = 4.dp)
                                ) {
                                    Text("HSN/SAC", color = InvoiceGreen, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                    Text("Taxable", color = InvoiceGreen, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                                    Text(
                                        text = if (invoice.taxType == GstTaxType.INTER_STATE) "IGST" else "CGST+SGST",
                                        color = InvoiceGreen,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        textAlign = TextAlign.End,
                                        modifier = Modifier.weight(1.3f)
                                    )
                                    Text("Tax", color = InvoiceGreen, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(0.9f))
                                }
                                invoice.hsnRows.forEach { hr ->
                                    HorizontalDivider(color = InvoiceBorder.copy(alpha = 0.4f), thickness = 0.6.dp)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 6.dp, vertical = 3.dp)
                                    ) {
                                        Text("${hr.hsnCode} (${hr.gstRate.toInt()}%)", color = InvoiceInk, fontSize = 10.sp, modifier = Modifier.weight(1f))
                                        Text(InvoiceDocumentManager.formatMoney(hr.taxableAmount), color = InvoiceInk, fontSize = 10.sp, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                                        Text(
                                            text = if (invoice.taxType == GstTaxType.INTER_STATE) {
                                                InvoiceDocumentManager.formatMoney(hr.igstAmount)
                                            } else {
                                                "${InvoiceDocumentManager.formatMoney(hr.cgstAmount)}+${InvoiceDocumentManager.formatMoney(hr.sgstAmount)}"
                                            },
                                            color = InvoiceInk,
                                            fontSize = 10.sp,
                                            textAlign = TextAlign.End,
                                            modifier = Modifier.weight(1.3f)
                                        )
                                        Text(InvoiceDocumentManager.formatMoney(hr.taxAmount), color = InvoiceInk, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End, modifier = Modifier.weight(0.9f))
                                    }
                                }
                                HorizontalDivider(color = InvoiceBorder, thickness = 0.8.dp)
                                Text(
                                    text = "Total Tax in words: ${InvoiceDocumentManager.numberToIndianWords(invoice.totalTax)}",
                                    color = InvoiceInk,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp)
                                )
                            }
                        }

                        Spacer(Modifier.height(6.dp))

                        // Bank + UPI QR + Signatory
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, InvoiceBorder)
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1.4f)
                                    .border(0.5.dp, InvoiceBorder)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(InvoiceTint)
                                        .border(0.5.dp, InvoiceBorder)
                                        .padding(4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("Bank & UPI Payment Details", color = InvoiceInk, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        InvoiceMetaRow("Bank", invoice.bankName.ifBlank { "—" })
                                        InvoiceMetaRow("Branch", invoice.bankBranch.ifBlank { "—" })
                                        InvoiceMetaRow("Acc. No", invoice.bankAccountNumber.ifBlank { "—" })
                                        InvoiceMetaRow("IFSC", invoice.bankIfsc.ifBlank { "—" })
                                        InvoiceMetaRow("UPI ID", invoice.upiId.ifBlank { "—" }, boldVal = true)
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        val bmp = qrBitmap
                                        if (bmp != null) {
                                            Image(
                                                bitmap = bmp.asImageBitmap(),
                                                contentDescription = "Pay using UPI QR code",
                                                modifier = Modifier
                                                    .size(72.dp)
                                                    .border(0.5.dp, InvoiceBorder)
                                            )
                                            Text("Pay using UPI", color = InvoiceInk, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                        } else {
                                            Box(
                                                modifier = Modifier
                                                    .size(64.dp)
                                                    .border(0.5.dp, InvoiceBorder),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(Icons.Default.QrCode2, contentDescription = "Add UPI ID in Settings", tint = InvoiceMuted)
                                            }
                                            Text("Add UPI ID", color = InvoiceMuted, fontSize = 9.sp)
                                        }
                                    }
                                }
                            }

                            Column(
                                modifier = Modifier
                                    .weight(0.9f)
                                    .border(0.5.dp, InvoiceBorder)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(InvoiceTint)
                                        .border(0.5.dp, InvoiceBorder)
                                        .padding(4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("Certified & True", color = InvoiceInk, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                }
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = "For ${invoice.storeName}",
                                        color = InvoiceInk,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        textAlign = TextAlign.Center
                                    )
                                    Spacer(Modifier.height(44.dp))
                                    Text(
                                        text = "Authorised Signatory",
                                        color = InvoiceInk,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        // Terms + Customer Signature
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, InvoiceBorder)
                                .padding(6.dp)
                        ) {
                            Text("Terms and Conditions", color = InvoiceGreen, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(2.dp))
                            Text(invoice.invoiceTerms, color = InvoiceInk, fontSize = 10.sp, lineHeight = 13.sp)
                            Spacer(Modifier.height(6.dp))
                            HorizontalDivider(color = InvoiceBorder.copy(alpha = 0.5f))
                            Spacer(Modifier.height(4.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Customer / Receiver Signature", color = InvoiceInk, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                Text("Thanks for your business!", color = InvoiceMuted, fontSize = 10.sp)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun InvoiceMetaRow(
    label: String,
    value: String,
    boldVal: Boolean = false,
    valueColor: Color = InvoiceInk
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            color = InvoiceMuted,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.width(62.dp)
        )
        Text(
            text = value,
            color = valueColor,
            fontSize = 10.5.sp,
            fontWeight = if (boldVal) FontWeight.Bold else FontWeight.Normal,
            lineHeight = 13.sp,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun InvoiceCell(
    text: String,
    width: androidx.compose.ui.unit.Dp,
    align: TextAlign,
    bold: Boolean = false,
    color: Color = InvoiceInk
) {
    Text(
        text = text,
        color = color,
        fontSize = 10.5.sp,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        textAlign = align,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .width(width)
            .padding(horizontal = 4.dp)
    )
}
