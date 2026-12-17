package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.*
import com.example.util.FeedbackEngine

enum class LegalDocumentType(val label: String) {
    PRIVACY_POLICY("Privacy Policy"),
    TERMS_AND_CONDITIONS("Terms & Conditions")
}

@Composable
fun LegalFooterLinksRow(
    onOpenPrivacy: () -> Unit,
    onOpenTerms: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(
            onClick = {
                FeedbackEngine.tap()
                onOpenPrivacy()
            },
            modifier = Modifier
                .defaultMinSize(minHeight = 48.dp)
                .testTag("legal_privacy_link")
        ) {
            Text(
                text = "Privacy Policy",
                style = MaterialTheme.typography.labelMedium,
                color = Primary
            )
        }
        Text(
            text = "•",
            style = MaterialTheme.typography.labelMedium,
            color = OnSurfaceVariant
        )
        TextButton(
            onClick = {
                FeedbackEngine.tap()
                onOpenTerms()
            },
            modifier = Modifier
                .defaultMinSize(minHeight = 48.dp)
                .testTag("legal_terms_link")
        ) {
            Text(
                text = "Terms & Conditions",
                style = MaterialTheme.typography.labelMedium,
                color = Primary
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LegalDocumentSheet(
    initialType: LegalDocumentType,
    onDismiss: () -> Unit
) {
    var activeType by remember(initialType) { mutableStateOf(initialType) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Background
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        color = PrimaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (activeType == LegalDocumentType.PRIVACY_POLICY) {
                                    Icons.Outlined.PrivacyTip
                                } else {
                                    Icons.Outlined.Description
                                },
                                contentDescription = null,
                                tint = Primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = activeType.label,
                            style = MaterialTheme.typography.titleLarge,
                            color = OnBackground
                        )
                        Text(
                            text = "PharmacyOS • Effective Dec 2026",
                            style = MaterialTheme.typography.labelSmall,
                            color = OnSurfaceVariant
                        )
                    }
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("legal_sheet_close_btn")
                ) {
                    Text("Close")
                }
            }

            PharmacySegmentedTabs(
                options = LegalDocumentType.entries.map { it.label },
                selectedIndex = LegalDocumentType.entries.indexOf(activeType).coerceAtLeast(0),
                onSelect = { idx -> activeType = LegalDocumentType.entries[idx] },
                tabTestTags = LegalDocumentType.entries.map { "legal_tab_${it.name.lowercase()}" }
            )

            Surface(
                color = Surface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.25.dp, Outline),
                shadowElevation = 2.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 260.dp, max = 440.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (activeType == LegalDocumentType.PRIVACY_POLICY) {
                        LegalSectionBlock(
                            heading = "1. Information We Collect",
                            body = "When you sign in with Google, PharmacyOS stores your display name, verified email address, and store profile (pharmacy name, legal name, phone, address, and GSTIN) to create and secure your workspace."
                        )
                        LegalSectionBlock(
                            heading = "2. Pharmacy & Ledger Records",
                            body = "Medicine inventory, batch expiry dates, POS sales bills, distributor purchases, GST tax summaries, and customer/supplier Khata balances you enter are stored in your isolated cloud workspace scoped to your authenticated store account."
                        )
                        LegalSectionBlock(
                            heading = "3. Payment Proofs & Verification",
                            body = "When renewing a subscription via UPI QR, uploaded payment screenshots, UTR references, and sender details are stored solely so the Platform Admin can verify payments and extend store validity."
                        )
                        LegalSectionBlock(
                            heading = "4. Permissions & Device Access",
                            body = "Payment screenshots and QR images use Android's zero-permission Photo Picker so PharmacyOS never accesses unrelated photos. Notifications are used strictly for low-stock and 5-day advance subscription renewal alerts. Exported CSV and PDF reports stay on your device unless you choose to share them."
                        )
                        LegalSectionBlock(
                            heading = "5. Security & Contact",
                            body = "All cloud traffic uses encrypted connections protected by Google Authentication and strict workspace access rules. For data removal, store restoration, or privacy questions, contact navneetkumarsoni2@gmail.com."
                        )
                    } else {
                        LegalSectionBlock(
                            heading = "1. Acceptance & Store Eligibility",
                            body = "By creating or accessing a PharmacyOS workspace, you confirm that you operate a lawful retail or wholesale pharmacy and are responsible for accurate drug licensing, batch expiry verification, HSN/GST billing rates, and regulatory compliance."
                        )
                        LegalSectionBlock(
                            heading = "2. Free Trial & Subscription Validity",
                            body = "New stores receive the configured trial period set by Platform Administration. Reminders are displayed 5 days prior to expiration. Once a trial or paid plan expires, active POS operations pause until a renewal payment proof is verified or validity is extended by Platform Administration."
                        )
                        LegalSectionBlock(
                            heading = "3. Payments & Verification",
                            body = "Subscription fees paid via the in-app UPI QR code are non-transferable once approved and applied to a store's validity period. Please upload clear screenshots and accurate UTR references to avoid delays or rejection."
                        )
                        LegalSectionBlock(
                            heading = "4. Workspace Suspension & Data Ownership",
                            body = "You retain ownership of your store ledger, sales, and inventory data. Platform Administration may pause or archive accounts for overdue renewals or policy violations without deleting historical records, and may restore archived accounts upon settlement."
                        )
                        LegalSectionBlock(
                            heading = "5. Service Availability & Support",
                            body = "PharmacyOS is provided to assist store management and accounting workflows. Always verify tax filings and statutory drug records before submission. Support inquiries may be sent to navneetkumarsoni2@gmail.com."
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LegalSectionBlock(heading: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = heading,
            style = MaterialTheme.typography.titleSmall,
            color = OnBackground,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodySmall,
            color = OnSurfaceVariant
        )
    }
}
