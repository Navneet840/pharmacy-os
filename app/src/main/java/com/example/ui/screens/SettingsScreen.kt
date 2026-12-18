package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.models.AuditLog
import com.example.domain.models.Membership
import com.example.domain.models.StoreSettings
import com.example.domain.models.Tenant
import com.example.ui.components.LegalDocumentSheet
import com.example.ui.components.LegalDocumentType
import com.example.ui.components.MinimalActionRow
import com.example.ui.components.MinimalBottomSheet
import com.example.ui.components.MinimalDialog
import com.example.ui.components.PharmacyBadgePill
import com.example.ui.components.PharmacyCard
import com.example.ui.components.PharmacyEmptyStateCard
import com.example.ui.components.PharmacySegmentedTabs
import com.example.ui.components.PharmacyWellCard
import com.example.ui.components.SupportStatusPill
import com.example.ui.components.pharmacyTextFieldColors
import com.example.ui.theme.*
import com.example.util.ChimeLevel
import com.example.util.FeedbackEngine
import com.example.viewmodel.MutationState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    currentRole: String,
    currentUserEmail: String,
    currentTenant: Tenant,
    storeSettings: StoreSettings,
    memberships: List<Membership>,
    auditLogs: List<AuditLog>,
    mutationState: MutationState,
    onUpdateStoreSettings: (StoreSettings, onSuccess: () -> Unit) -> Unit,
    onAddEmployee: (email: String, name: String, role: String, onSuccess: () -> Unit) -> Unit,
    onChangeUserRole: (targetUid: String, newRole: String, onSuccess: () -> Unit) -> Unit,
    onDeactivateEmployee: (targetUid: String, onSuccess: () -> Unit) -> Unit,
    onActivateEmployee: (targetUid: String, onSuccess: () -> Unit) -> Unit,
    onRevokeEmployee: (targetUid: String, onSuccess: () -> Unit) -> Unit,
    onResetTestData: ((onSuccess: () -> Unit) -> Unit)? = null,
    onOpenPlatformAdmin: (() -> Unit)? = null,
    onOpenRenewalSheet: (() -> Unit)? = null,
    supportUnreadCount: Int = 0,
    supportThreadStatus: String? = null,
    onOpenSupportChat: (() -> Unit)? = null,
    onSignOut: () -> Unit,
    onNavigateBack: () -> Unit,
    onClearMutationState: () -> Unit,
    isLoadingAuditLogs: Boolean = false,
    onAuditTabOpened: () -> Unit = {},
    onAuditTabClosed: () -> Unit = {}
) {
    var selectedTab by remember { mutableStateOf(0) } // 0: Store, 1: Team, 2: Activity, 3: Account

    DisposableEffect(selectedTab) {
        if (selectedTab == 2) {
            onAuditTabOpened()
        } else {
            onAuditTabClosed()
        }
        onDispose {
            if (selectedTab == 2) {
                onAuditTabClosed()
            }
        }
    }

    var storeName by remember(storeSettings) { mutableStateOf(storeSettings.storeName) }
    var legalName by remember(storeSettings) { mutableStateOf(storeSettings.legalName) }
    var tagline by remember(storeSettings) { mutableStateOf(storeSettings.tagline) }
    var phone by remember(storeSettings) { mutableStateOf(storeSettings.phone) }
    var email by remember(storeSettings) { mutableStateOf(storeSettings.email) }
    var address by remember(storeSettings) { mutableStateOf(storeSettings.address) }
    var gstin by remember(storeSettings) { mutableStateOf(storeSettings.gstin) }
    var drugLicenseNumber by remember(storeSettings) { mutableStateOf(storeSettings.drugLicenseNumber) }
    var placeOfSupply by remember(storeSettings) { mutableStateOf(storeSettings.placeOfSupply) }
    var invoicePrefix by remember(storeSettings) { mutableStateOf(storeSettings.invoicePrefix) }
    var taxRate by remember(storeSettings) { mutableStateOf(storeSettings.taxRate.toString()) }
    var lowStockThreshold by remember(storeSettings) { mutableStateOf(storeSettings.lowStockThreshold.toString()) }
    var gstEnabled by remember(storeSettings) { mutableStateOf(storeSettings.gstEnabled) }
    var bankName by remember(storeSettings) { mutableStateOf(storeSettings.bankName) }
    var bankBranch by remember(storeSettings) { mutableStateOf(storeSettings.bankBranch) }
    var bankAccountNumber by remember(storeSettings) { mutableStateOf(storeSettings.bankAccountNumber) }
    var bankIfsc by remember(storeSettings) { mutableStateOf(storeSettings.bankIfsc) }
    var upiId by remember(storeSettings) { mutableStateOf(storeSettings.upiId) }
    var invoiceTerms by remember(storeSettings) { mutableStateOf(storeSettings.invoiceTerms) }
    var settingsSavedBanner by remember { mutableStateOf(false) }

    var showAddEmployeeDialog by remember { mutableStateOf(false) }
    var employeeToChangeRole by remember { mutableStateOf<Membership?>(null) }
    var activeLegalDoc by remember { mutableStateOf<LegalDocumentType?>(null) }
    val context = LocalContext.current
    val soundEnabled by FeedbackEngine.soundEnabled.collectAsState()
    val hapticsEnabled by FeedbackEngine.hapticsEnabled.collectAsState()
    val chimeLevel by FeedbackEngine.chimeLevel.collectAsState()

    Scaffold(
        containerColor = Background,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            Surface(color = Surface, shadowElevation = 2.dp, tonalElevation = 0.dp) {
                Column {
                    TopAppBar(
                        title = {
                            Column {
                                Text("Settings", style = MaterialTheme.typography.titleLarge, color = OnBackground)
                                Text(currentTenant.name, style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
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
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = Surface)
                    )
                    HorizontalDivider(color = OutlineStrong, thickness = 1.dp)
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
            PharmacySegmentedTabs(
                options = listOf("Store", "Team", "Activity", "Account"),
                selectedIndex = selectedTab,
                onSelect = { selectedTab = it },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            )

            when (selectedTab) {
                0 -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        if (settingsSavedBanner) {
                            item {
                                PharmacyWellCard(
                                    containerColor = SuccessBg,
                                    borderColor = Success.copy(alpha = 0.35f),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Success, modifier = Modifier.size(18.dp))
                                        Text("Store settings saved", style = MaterialTheme.typography.labelLarge, color = Success)
                                    }
                                }
                            }
                        }

                        item {
                            PharmacyCard {
                                Column(
                                    modifier = Modifier.padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text("Pharmacy Information", style = MaterialTheme.typography.titleMedium, color = OnBackground)
                                    OutlinedTextField(value = storeName, onValueChange = { storeName = it; settingsSavedBanner = false }, label = { Text("Pharmacy Name *") }, singleLine = true, shape = RoundedCornerShape(12.dp), colors = pharmacyTextFieldColors(), modifier = Modifier.fillMaxWidth())
                                    OutlinedTextField(value = legalName, onValueChange = { legalName = it; settingsSavedBanner = false }, label = { Text("Legal Entity Name") }, singleLine = true, shape = RoundedCornerShape(12.dp), colors = pharmacyTextFieldColors(), modifier = Modifier.fillMaxWidth())
                                    OutlinedTextField(value = tagline, onValueChange = { tagline = it; settingsSavedBanner = false }, label = { Text("Invoice Tagline") }, placeholder = { Text("A single stop for all your Healthcare needs!") }, singleLine = true, shape = RoundedCornerShape(12.dp), colors = pharmacyTextFieldColors(), modifier = Modifier.fillMaxWidth())
                                    OutlinedTextField(value = phone, onValueChange = { phone = it; settingsSavedBanner = false }, label = { Text("Phone Number") }, singleLine = true, shape = RoundedCornerShape(12.dp), colors = pharmacyTextFieldColors(), modifier = Modifier.fillMaxWidth())
                                    OutlinedTextField(value = email, onValueChange = { email = it; settingsSavedBanner = false }, label = { Text("Store Email") }, singleLine = true, shape = RoundedCornerShape(12.dp), colors = pharmacyTextFieldColors(), modifier = Modifier.fillMaxWidth())
                                    OutlinedTextField(value = address, onValueChange = { address = it; settingsSavedBanner = false }, label = { Text("Store Address") }, singleLine = true, shape = RoundedCornerShape(12.dp), colors = pharmacyTextFieldColors(), modifier = Modifier.fillMaxWidth())
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        OutlinedTextField(value = gstin, onValueChange = { gstin = it; settingsSavedBanner = false }, label = { Text("GSTIN") }, singleLine = true, shape = RoundedCornerShape(12.dp), colors = pharmacyTextFieldColors(), modifier = Modifier.weight(1f).testTag("settings_gstin_input"))
                                        OutlinedTextField(value = drugLicenseNumber, onValueChange = { drugLicenseNumber = it; settingsSavedBanner = false }, label = { Text("Drug Licence No.") }, placeholder = { Text("DL-20B/21B") }, singleLine = true, shape = RoundedCornerShape(12.dp), colors = pharmacyTextFieldColors(), modifier = Modifier.weight(1f).testTag("settings_dl_no_input"))
                                    }
                                    OutlinedTextField(value = placeOfSupply, onValueChange = { placeOfSupply = it; settingsSavedBanner = false }, label = { Text("Default Place of Supply") }, placeholder = { Text("e.g. Maharashtra (27)") }, singleLine = true, shape = RoundedCornerShape(12.dp), colors = pharmacyTextFieldColors(), modifier = Modifier.fillMaxWidth())
                                }
                            }
                        }

                        item {
                            PharmacyCard {
                                Column(
                                    modifier = Modifier.padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text("Billing & Stock Alerts", style = MaterialTheme.typography.titleMedium, color = OnBackground)
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        OutlinedTextField(value = invoicePrefix, onValueChange = { invoicePrefix = it; settingsSavedBanner = false }, label = { Text("Invoice Prefix") }, shape = RoundedCornerShape(12.dp), colors = pharmacyTextFieldColors(), modifier = Modifier.weight(1f), singleLine = true)
                                        OutlinedTextField(value = taxRate, onValueChange = { taxRate = it; settingsSavedBanner = false }, label = { Text("Default Tax %") }, shape = RoundedCornerShape(12.dp), colors = pharmacyTextFieldColors(), modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                                    }
                                    OutlinedTextField(
                                        value = lowStockThreshold,
                                        onValueChange = { lowStockThreshold = it; settingsSavedBanner = false },
                                        label = { Text("Low Stock Alert Threshold (units)") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        singleLine = true,
                                        shape = RoundedCornerShape(12.dp),
                                        colors = pharmacyTextFieldColors(),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    HorizontalDivider(color = OutlineSubtle, modifier = Modifier.padding(vertical = 4.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                            Text("GST Billing & Tax Breakdown", style = MaterialTheme.typography.titleSmall, color = OnBackground)
                                            Text(
                                                if (gstEnabled) "CGST/SGST & IGST enabled by default on bills & purchases"
                                                else "Turned off by default (Non-GST bills & receipts)",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = OnSurfaceVariant
                                            )
                                        }
                                        Switch(
                                            checked = gstEnabled,
                                            onCheckedChange = {
                                                FeedbackEngine.tick()
                                                gstEnabled = it
                                                settingsSavedBanner = false
                                            },
                                            modifier = Modifier.testTag("settings_gst_enabled_switch")
                                        )
                                    }
                                }
                            }
                        }

                        item {
                            PharmacyCard {
                                Column(
                                    modifier = Modifier.padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text("Bank & UPI QR (For Tax Invoice)", style = MaterialTheme.typography.titleMedium, color = OnBackground)
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        OutlinedTextField(value = bankName, onValueChange = { bankName = it; settingsSavedBanner = false }, label = { Text("Bank Name") }, singleLine = true, shape = RoundedCornerShape(12.dp), colors = pharmacyTextFieldColors(), modifier = Modifier.weight(1f))
                                        OutlinedTextField(value = bankBranch, onValueChange = { bankBranch = it; settingsSavedBanner = false }, label = { Text("Branch") }, singleLine = true, shape = RoundedCornerShape(12.dp), colors = pharmacyTextFieldColors(), modifier = Modifier.weight(1f))
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        OutlinedTextField(value = bankAccountNumber, onValueChange = { bankAccountNumber = it; settingsSavedBanner = false }, label = { Text("Account Number") }, singleLine = true, shape = RoundedCornerShape(12.dp), colors = pharmacyTextFieldColors(), modifier = Modifier.weight(1f))
                                        OutlinedTextField(value = bankIfsc, onValueChange = { bankIfsc = it; settingsSavedBanner = false }, label = { Text("IFSC Code") }, singleLine = true, shape = RoundedCornerShape(12.dp), colors = pharmacyTextFieldColors(), modifier = Modifier.weight(1f))
                                    }
                                    OutlinedTextField(
                                        value = upiId,
                                        onValueChange = { upiId = it; settingsSavedBanner = false },
                                        label = { Text("UPI ID (Generates Pay QR on Invoices)") },
                                        placeholder = { Text("e.g. yourpharmacy@icici") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(12.dp),
                                        colors = pharmacyTextFieldColors(),
                                        modifier = Modifier.fillMaxWidth().testTag("settings_upi_id_input")
                                    )
                                    OutlinedTextField(
                                        value = invoiceTerms,
                                        onValueChange = { invoiceTerms = it; settingsSavedBanner = false },
                                        label = { Text("Invoice Terms & Conditions") },
                                        minLines = 2,
                                        maxLines = 4,
                                        shape = RoundedCornerShape(12.dp),
                                        colors = pharmacyTextFieldColors(),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }

                        item {
                            Button(
                                onClick = {
                                    val updated = StoreSettings(
                                        storeName = storeName.trim(),
                                        legalName = legalName.trim(),
                                        tagline = tagline.trim(),
                                        phone = phone.trim(),
                                        email = email.trim(),
                                        address = address.trim(),
                                        gstin = gstin.trim(),
                                        drugLicenseNumber = drugLicenseNumber.trim(),
                                        placeOfSupply = placeOfSupply.trim(),
                                        invoicePrefix = invoicePrefix.trim(),
                                        taxRate = taxRate.toDoubleOrNull() ?: 12.0,
                                        lowStockThreshold = lowStockThreshold.toIntOrNull() ?: 10,
                                        gstEnabled = gstEnabled,
                                        bankName = bankName.trim(),
                                        bankBranch = bankBranch.trim(),
                                        bankAccountNumber = bankAccountNumber.trim(),
                                        bankIfsc = bankIfsc.trim(),
                                        upiId = upiId.trim(),
                                        invoiceTerms = invoiceTerms.trim()
                                    )
                                    onUpdateStoreSettings(updated) {
                                        FeedbackEngine.actionComplete()
                                        settingsSavedBanner = true
                                    }
                                },
                                enabled = storeName.isNotBlank() && !mutationState.isLoading,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .testTag("save_settings_button"),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Primary, contentColor = OnPrimary)
                            ) {
                                if (mutationState.isLoading) {
                                    CircularProgressIndicator(color = OnPrimary, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                                } else {
                                    Text("Save Settings", style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }

                1 -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Staff & Permissions",
                                style = MaterialTheme.typography.titleMedium,
                                color = OnBackground
                            )
                            if (currentRole == "OWNER") {
                                FilledTonalButton(
                                    onClick = {
                                        FeedbackEngine.tap()
                                        showAddEmployeeDialog = true
                                    },
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = PrimaryContainer,
                                        contentColor = OnPrimaryContainer
                                    ),
                                    border = BorderStroke(1.dp, Primary.copy(alpha = 0.25f)),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Add Staff", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        if (currentRole != "OWNER") {
                            PharmacyWellCard(
                                containerColor = Surface,
                                borderColor = Outline,
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text(
                                    "Only the store owner can add staff or change roles.",
                                    modifier = Modifier.padding(14.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OnSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                        }

                        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(memberships, key = { it.uid }) { member ->
                                val isSelf = member.email == currentUserEmail
                                val isActive = member.status == "ACTIVE"
                                PharmacyCard {
                                    Column(modifier = Modifier.padding(16.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = member.name.ifEmpty { member.email },
                                                    style = MaterialTheme.typography.titleMedium,
                                                    color = OnBackground,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = member.email,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = OnSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }

                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                PharmacyBadgePill(
                                                    text = member.role,
                                                    containerColor = when (member.role) {
                                                        "OWNER" -> PrimaryContainer
                                                        "MANAGER" -> CustomerBg
                                                        else -> SurfaceVariant
                                                    },
                                                    contentColor = when (member.role) {
                                                        "OWNER" -> OnPrimaryContainer
                                                        "MANAGER" -> CustomerContent
                                                        else -> OnSurfaceVariant
                                                    }
                                                )

                                                PharmacyBadgePill(
                                                    text = if (isActive) "Active" else member.status,
                                                    containerColor = if (isActive) SuccessBg else ErrorBg,
                                                    contentColor = if (isActive) Success else Error
                                                )
                                            }
                                        }

                                        if (currentRole == "OWNER" && member.role != "OWNER" && !isSelf) {
                                            Spacer(modifier = Modifier.height(10.dp))
                                            HorizontalDivider(color = OutlineSubtle)
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(top = 4.dp),
                                                horizontalArrangement = Arrangement.End,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                TextButton(
                                                    onClick = {
                                                        FeedbackEngine.tap()
                                                        employeeToChangeRole = member
                                                    },
                                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                                ) {
                                                    Text("Role", style = MaterialTheme.typography.labelMedium)
                                                }
                                                if (isActive) {
                                                    TextButton(
                                                        onClick = {
                                                            onDeactivateEmployee(member.uid) { FeedbackEngine.removeItem() }
                                                        },
                                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                                    ) {
                                                        Text("Pause", style = MaterialTheme.typography.labelMedium, color = Warning)
                                                    }
                                                } else {
                                                    TextButton(
                                                        onClick = {
                                                            onActivateEmployee(member.uid) { FeedbackEngine.itemAdded() }
                                                        },
                                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                                    ) {
                                                        Text("Activate", style = MaterialTheme.typography.labelMedium, color = Success)
                                                    }
                                                }
                                                TextButton(
                                                    onClick = {
                                                        onRevokeEmployee(member.uid) { FeedbackEngine.removeItem() }
                                                    },
                                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                                ) {
                                                    Text("Remove", style = MaterialTheme.typography.labelMedium, color = Error)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                2 -> {
                    if (isLoadingAuditLogs && auditLogs.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                CircularProgressIndicator(color = Primary)
                                Text("Loading latest activity...", style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                            }
                        }
                    } else if (auditLogs.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            PharmacyEmptyStateCard(
                                icon = Icons.Outlined.History,
                                title = "No activity records yet",
                                subtitle = "Store billing, stock adjustments, and team actions will appear here.",
                                iconTint = OnSurfaceVariant,
                                iconBackground = SurfaceVariant
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(auditLogs, key = { it.id }) { log ->
                                PharmacyCard(shape = RoundedCornerShape(16.dp)) {
                                    Column(modifier = Modifier.padding(14.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = log.action,
                                                style = MaterialTheme.typography.titleSmall,
                                                color = OnBackground
                                            )
                                            Text(
                                                text = log.actorEmail,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = OnSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        if (log.details.isNotBlank()) {
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = log.details,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = OnSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                3 -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        PharmacyCard(shape = RoundedCornerShape(22.dp)) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(22.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Surface(
                                    color = PrimaryContainer,
                                    shape = CircleShape,
                                    border = BorderStroke(1.5.dp, Primary.copy(alpha = 0.3f)),
                                    modifier = Modifier.size(68.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            Icons.Filled.Person,
                                            contentDescription = null,
                                            tint = Primary,
                                            modifier = Modifier.size(34.dp)
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(14.dp))

                                Text(
                                    text = currentUserEmail,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = OnBackground
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    PharmacyBadgePill(
                                        text = currentRole,
                                        containerColor = PrimaryContainer,
                                        contentColor = OnPrimaryContainer
                                    )
                                    Text(
                                        text = currentTenant.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = OnSurfaceVariant
                                    )
                                }
                            }
                        }

                        // Subscription Plan & Early Renewal Card
                        if (onOpenRenewalSheet != null) {
                            val daysLeft = remember(currentTenant.effectiveExpiryAt) { currentTenant.daysRemaining() }
                            val expiryDateText = remember(currentTenant.effectiveExpiryAt) {
                                java.text.SimpleDateFormat("dd MMM yyyy", java.util.Locale.getDefault())
                                    .format(java.util.Date(currentTenant.effectiveExpiryAt))
                            }
                            val isExpiringSoon = currentTenant.isExpiringSoon()

                            PharmacyCard(shape = RoundedCornerShape(20.dp)) {
                                Column(
                                    modifier = Modifier.padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Subscription Plan",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = OnBackground
                                        )
                                        PharmacyBadgePill(
                                            text = if (daysLeft > 0) "$daysLeft days left" else "Due now",
                                            containerColor = if (isExpiringSoon) WarningBg else PrimaryContainer,
                                            contentColor = if (isExpiringSoon) Warning else Primary,
                                            shape = RoundedCornerShape(999.dp)
                                        )
                                    }

                                    Text(
                                        text = "${currentTenant.subscriptionPlan.ifBlank { "TRIAL" }} • Valid until $expiryDateText",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = OnSurfaceVariant
                                    )

                                    FilledTonalButton(
                                        onClick = {
                                            FeedbackEngine.tap()
                                            onOpenRenewalSheet()
                                        },
                                        colors = ButtonDefaults.filledTonalButtonColors(
                                            containerColor = if (isExpiringSoon) WarningBg else PrimaryContainer,
                                            contentColor = if (isExpiringSoon) Warning else OnPrimaryContainer
                                        ),
                                        border = BorderStroke(
                                            1.dp,
                                            if (isExpiringSoon) Warning.copy(alpha = 0.35f) else Primary.copy(alpha = 0.25f)
                                        ),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("settings_renew_subscription_button")
                                    ) {
                                        Icon(Icons.Outlined.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Renew / Pay via QR", style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                        }

                        // Sensory Feedback Controls (Sound & Haptics)
                        PharmacyCard(shape = RoundedCornerShape(20.dp)) {
                            Column(modifier = Modifier.padding(18.dp)) {
                                Text(
                                    text = "Sound & Touch Feedback",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = OnBackground
                                )
                                Spacer(modifier = Modifier.height(12.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            Icons.Outlined.VolumeUp,
                                            contentDescription = null,
                                            tint = Primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column {
                                            Text("Sound Effects", style = MaterialTheme.typography.titleSmall, color = OnBackground)
                                            Text("Crystal bell on bills & soft UI taps", style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                                        }
                                    }
                                    Switch(
                                        checked = soundEnabled,
                                        onCheckedChange = { FeedbackEngine.setSoundEnabled(it) }
                                    )
                                }

                                if (soundEnabled) {
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Text(
                                        text = "Chime Loudness",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = OnSurfaceVariant
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        ChimeLevel.entries.forEach { level ->
                                            FilterChip(
                                                selected = chimeLevel == level,
                                                onClick = { FeedbackEngine.setChimeLevel(level) },
                                                label = { Text(level.label, style = MaterialTheme.typography.labelMedium) },
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .defaultMinSize(minHeight = 48.dp)
                                                    .testTag("settings_chime_level_${level.name.lowercase()}")
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(8.dp))
                                    val (mediaVol, _) = FeedbackEngine.getMediaVolumeInfo(context)
                                    if (mediaVol == 0) {
                                        PharmacyWellCard(
                                            containerColor = WarningBg,
                                            borderColor = Warning.copy(alpha = 0.35f)
                                        ) {
                                            Text(
                                                text = "Phone Media volume is 0 — raise device Media volume to hear bell chimes.",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Warning,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(8.dp))
                                    }
                                    FilledTonalButton(
                                        onClick = { FeedbackEngine.paymentSuccess() },
                                        colors = ButtonDefaults.filledTonalButtonColors(
                                            containerColor = PrimaryContainer,
                                            contentColor = OnPrimaryContainer
                                        ),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("settings_test_chime_button")
                                    ) {
                                        Icon(Icons.Outlined.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Test Bill Bell Chime", style = MaterialTheme.typography.labelLarge)
                                    }
                                }

                                HorizontalDivider(color = OutlineSubtle, modifier = Modifier.padding(vertical = 12.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            Icons.Outlined.Vibration,
                                            contentDescription = null,
                                            tint = Primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column {
                                            Text("Tactile Vibrations", style = MaterialTheme.typography.titleSmall, color = OnBackground)
                                            Text("Distinct pulses for receipts & alerts", style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                                        }
                                    }
                                    Switch(
                                        checked = hapticsEnabled,
                                        onCheckedChange = { FeedbackEngine.setHapticsEnabled(it) }
                                    )
                                }
                            }
                        }

                        if (onOpenPlatformAdmin != null) {
                            FilledTonalButton(
                                onClick = {
                                    FeedbackEngine.tap()
                                    onOpenPlatformAdmin()
                                },
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = Surface,
                                    contentColor = OnBackground
                                ),
                                border = BorderStroke(1.25.dp, OutlineStrong),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                            ) {
                                Icon(Icons.Outlined.AdminPanelSettings, contentDescription = null, tint = Primary, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Platform Admin Console", style = MaterialTheme.typography.labelLarge)
                            }
                        }

                        if (onResetTestData != null) {
                            var testDataReloaded by remember { mutableStateOf(false) }
                            FilledTonalButton(
                                onClick = {
                                    onResetTestData {
                                        FeedbackEngine.itemAdded()
                                        testDataReloaded = true
                                    }
                                },
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = PrimaryContainer,
                                    contentColor = OnPrimaryContainer
                                ),
                                border = BorderStroke(1.dp, Primary.copy(alpha = 0.3f)),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                            ) {
                                Icon(Icons.Filled.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    if (testDataReloaded) "Sample Data Reloaded" else "Reload Sample Data",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }

                        if (onOpenSupportChat != null) {
                            PharmacyCard(
                                onClick = {
                                    FeedbackEngine.tap()
                                    onOpenSupportChat()
                                },
                                borderWidth = if (supportUnreadCount > 0) 1.5.dp else 1.25.dp,
                                borderColor = if (supportUnreadCount > 0) Primary.copy(alpha = 0.65f) else Outline,
                                shape = RoundedCornerShape(20.dp),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 64.dp)
                                    .testTag("settings_support_chat_btn")
                            ) {
                                Row(
                                    modifier = Modifier.padding(18.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Surface(
                                        color = PrimaryContainer,
                                        shape = CircleShape,
                                        border = BorderStroke(1.dp, Primary.copy(alpha = 0.25f)),
                                        modifier = Modifier.size(42.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Outlined.SupportAgent,
                                                contentDescription = null,
                                                tint = Primary,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Support & Help",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = OnBackground
                                        )
                                        Text(
                                            text = "Message Admin & attach error screenshots",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = OnSurfaceVariant
                                        )
                                    }
                                    if (supportUnreadCount > 0) {
                                        PharmacyBadgePill(
                                            text = "$supportUnreadCount new",
                                            containerColor = Primary,
                                            contentColor = OnPrimary,
                                            borderColor = HeroBorder,
                                            shape = RoundedCornerShape(999.dp)
                                        )
                                    } else if (!supportThreadStatus.isNullOrBlank()) {
                                        SupportStatusPill(status = supportThreadStatus)
                                    }
                                    Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = OnSurfaceVariant)
                                }
                            }
                        }

                        // Legal & Policies
                        PharmacyCard(shape = RoundedCornerShape(20.dp)) {
                            Column(modifier = Modifier.padding(18.dp)) {
                                Text(
                                    text = "Legal & Policies",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = OnBackground
                                )
                                Spacer(modifier = Modifier.height(10.dp))

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable {
                                            FeedbackEngine.tap()
                                            activeLegalDoc = LegalDocumentType.PRIVACY_POLICY
                                        }
                                        .padding(vertical = 10.dp, horizontal = 4.dp)
                                        .testTag("settings_privacy_policy_btn"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Icon(Icons.Outlined.PrivacyTip, contentDescription = null, tint = Primary, modifier = Modifier.size(20.dp))
                                        Column {
                                            Text("Privacy Policy", style = MaterialTheme.typography.titleSmall, color = OnBackground)
                                            Text("Data handling, permissions & security", style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                                        }
                                    }
                                    Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = OnSurfaceVariant)
                                }

                                HorizontalDivider(color = OutlineSubtle, modifier = Modifier.padding(vertical = 4.dp))

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable {
                                            FeedbackEngine.tap()
                                            activeLegalDoc = LegalDocumentType.TERMS_AND_CONDITIONS
                                        }
                                        .padding(vertical = 10.dp, horizontal = 4.dp)
                                        .testTag("settings_terms_btn"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Icon(Icons.Outlined.Description, contentDescription = null, tint = Primary, modifier = Modifier.size(20.dp))
                                        Column {
                                            Text("Terms & Conditions", style = MaterialTheme.typography.titleSmall, color = OnBackground)
                                            Text("Subscriptions, trials & store obligations", style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                                        }
                                    }
                                    Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = OnSurfaceVariant)
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                FeedbackEngine.removeItem()
                                onSignOut()
                            },
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = Surface,
                                contentColor = Error
                            ),
                            border = BorderStroke(1.25.dp, Error.copy(alpha = 0.45f)),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                        ) {
                            Icon(Icons.Outlined.Logout, contentDescription = null, tint = Error, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Sign Out", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }

    activeLegalDoc?.let { docType ->
        LegalDocumentSheet(
            initialType = docType,
            onDismiss = { activeLegalDoc = null }
        )
    }

    if (showAddEmployeeDialog) {
        var empEmail by remember { mutableStateOf("") }
        var empName by remember { mutableStateOf("") }
        var empRole by remember { mutableStateOf("STAFF") }

        MinimalBottomSheet(
            title = "Add Staff Member",
            subtitle = "Grant billing or manager access",
            onDismiss = { showAddEmployeeDialog = false },
            footer = {
                MinimalActionRow(
                    primaryLabel = "Add",
                    primaryEnabled = empEmail.isNotBlank() && !mutationState.isLoading,
                    primaryLoading = mutationState.isLoading,
                    onPrimary = {
                        if (empEmail.isNotBlank()) {
                            onAddEmployee(empEmail.trim(), empName.trim(), empRole) {
                                FeedbackEngine.itemAdded()
                                showAddEmployeeDialog = false
                            }
                        } else {
                            FeedbackEngine.error()
                        }
                    },
                    onSecondary = { showAddEmployeeDialog = false }
                )
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = empEmail,
                    onValueChange = { empEmail = it },
                    label = { Text("Email Address *") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = pharmacyTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = empName,
                    onValueChange = { empName = it },
                    label = { Text("Full Name") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = pharmacyTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Role", style = MaterialTheme.typography.labelMedium, color = OnSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingsRoleChip(
                        selected = empRole == "STAFF",
                        onClick = { empRole = "STAFF" },
                        label = "Staff / Billing"
                    )
                    SettingsRoleChip(
                        selected = empRole == "MANAGER",
                        onClick = { empRole = "MANAGER" },
                        label = "Manager"
                    )
                }
            }
        }
    }

    employeeToChangeRole?.let { member ->
        var targetRole by remember { mutableStateOf(member.role) }

        MinimalDialog(
            title = "Update Role",
            subtitle = member.name.ifEmpty { member.email },
            onDismiss = { employeeToChangeRole = null },
            actions = {
                MinimalActionRow(
                    primaryLabel = "Save",
                    onPrimary = {
                        onChangeUserRole(member.uid, targetRole) {
                            FeedbackEngine.itemAdded()
                            employeeToChangeRole = null
                        }
                    },
                    onSecondary = { employeeToChangeRole = null }
                )
            }
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsRoleChip(
                    selected = targetRole == "STAFF",
                    onClick = {
                        FeedbackEngine.tick()
                        targetRole = "STAFF"
                    },
                    label = "Staff"
                )
                SettingsRoleChip(
                    selected = targetRole == "MANAGER",
                    onClick = {
                        FeedbackEngine.tick()
                        targetRole = "MANAGER"
                    },
                    label = "Manager"
                )
            }
        }
    }
}

@Composable
private fun SettingsRoleChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            )
        },
        shape = RoundedCornerShape(10.dp),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = Surface,
            labelColor = OnSurfaceVariant,
            selectedContainerColor = PrimaryContainer,
            selectedLabelColor = OnPrimaryContainer
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = Outline,
            selectedBorderColor = Primary,
            borderWidth = 1.dp,
            selectedBorderWidth = 1.25.dp
        ),
        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
    )
}
