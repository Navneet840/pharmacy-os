package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.models.SupportThread
import com.example.ui.components.PharmacyBadgePill
import com.example.ui.components.PharmacyCard
import com.example.ui.components.PharmacyEmptyStateCard
import com.example.ui.components.PharmacyWellCard
import com.example.ui.components.SupportStatusPill
import com.example.ui.components.formatSupportRelativeTime
import com.example.ui.components.pharmacyTextFieldColors
import com.example.ui.theme.*
import com.example.util.FeedbackEngine
import com.example.viewmodel.AdminUiState
import com.example.viewmodel.SupportThreadFilter

@Composable
fun AdminSupportTabContent(
    adminUiState: AdminUiState,
    onSelectFilter: (SupportThreadFilter) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onOpenThread: (String) -> Unit,
    onToggleStatus: (tenantId: String, newStatus: String) -> Unit
) {
    val threads = adminUiState.filteredSupportThreads

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = adminUiState.searchQuery,
                    onValueChange = onSearchQueryChange,
                    placeholder = { Text("Search store, email or message...") },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = "Search support", tint = OnSurfaceVariant) },
                    trailingIcon = {
                        if (adminUiState.searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    FeedbackEngine.tick()
                                    onSearchQueryChange("")
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = "Clear search", tint = OnSurfaceVariant)
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = pharmacyTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_support_search_input")
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SupportThreadFilter.entries.forEach { filterOption ->
                        val count = when (filterOption) {
                            SupportThreadFilter.ALL -> adminUiState.supportThreads.size
                            SupportThreadFilter.OPEN -> adminUiState.openSupportCount
                            SupportThreadFilter.RESOLVED -> adminUiState.resolvedSupportCount
                        }
                        val isSelected = adminUiState.supportFilter == filterOption
                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                FeedbackEngine.tap()
                                onSelectFilter(filterOption)
                            },
                            label = {
                                Text(
                                    text = "${filterOption.label} ($count)",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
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
                                selected = isSelected,
                                borderColor = Outline,
                                selectedBorderColor = Primary,
                                borderWidth = 1.dp,
                                selectedBorderWidth = 1.25.dp
                            ),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("admin_support_filter_${filterOption.name.lowercase()}")
                        )
                    }
                }
            }
        }

        if (threads.isEmpty()) {
            item {
                PharmacyEmptyStateCard(
                    icon = Icons.Outlined.SupportAgent,
                    title = "No support conversations found",
                    subtitle = "Store messages & error screenshots appear here in real time. You can also message any store from Store Details.",
                    iconTint = OnSurfaceVariant,
                    iconBackground = SurfaceVariant
                )
            }
        } else {
            items(threads, key = { it.tenantId }) { thread ->
                AdminSupportThreadCard(
                    thread = thread,
                    onClick = {
                        FeedbackEngine.tap()
                        onOpenThread(thread.tenantId)
                    },
                    onToggleStatus = {
                        FeedbackEngine.tap()
                        val next = if (thread.status == "RESOLVED") "OPEN" else "RESOLVED"
                        onToggleStatus(thread.tenantId, next)
                    }
                )
            }
        }
    }
}

@Composable
private fun AdminSupportThreadCard(
    thread: SupportThread,
    onClick: () -> Unit,
    onToggleStatus: () -> Unit
) {
    val hasUnread = thread.unreadByAdminCount > 0

    PharmacyCard(
        onClick = onClick,
        borderWidth = if (hasUnread) 1.5.dp else 1.25.dp,
        borderColor = if (hasUnread) Primary.copy(alpha = 0.65f) else Outline,
        shadowElevation = if (hasUnread) 4.dp else 2.dp,
        modifier = Modifier.testTag("admin_support_card_${thread.tenantId}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        color = if (hasUnread) PrimaryContainer else SurfaceVariant,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, if (hasUnread) Primary.copy(alpha = 0.35f) else Outline),
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.Storefront,
                                contentDescription = null,
                                tint = if (hasUnread) Primary else OnSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = thread.storeName,
                            style = MaterialTheme.typography.titleSmall,
                            color = OnBackground,
                            fontWeight = if (hasUnread) FontWeight.Bold else FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (thread.ownerEmail.isNotBlank()) {
                            Text(
                                text = thread.ownerEmail,
                                style = MaterialTheme.typography.labelSmall,
                                color = OnSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (hasUnread) {
                        PharmacyBadgePill(
                            text = "${thread.unreadByAdminCount} new",
                            containerColor = Primary,
                            contentColor = OnPrimary,
                            borderColor = HeroBorder,
                            shape = RoundedCornerShape(999.dp)
                        )
                    }
                    SupportStatusPill(status = thread.status)
                }
            }

            // Last message snippet inside a subtle recessed well
            PharmacyWellCard(
                containerColor = if (hasUnread) PrimaryContainer.copy(alpha = 0.32f) else SurfaceWell,
                borderColor = if (hasUnread) Primary.copy(alpha = 0.25f) else OutlineSubtle
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (thread.lastHasImage) {
                        Icon(
                            imageVector = Icons.Outlined.Image,
                            contentDescription = "Screenshot",
                            tint = Primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Text(
                        text = buildString {
                            append(if (thread.lastSenderRole == "ADMIN") "You: " else "Store: ")
                            append(thread.lastMessageText.ifBlank { "Screenshot attached" })
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (hasUnread) OnBackground else OnSurfaceVariant,
                        fontWeight = if (hasUnread) FontWeight.Medium else FontWeight.Normal,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            HorizontalDivider(color = OutlineSubtle)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = formatSupportRelativeTime(thread.lastMessageAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = OnSurfaceVariant
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onToggleStatus,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text(
                            text = if (thread.status == "RESOLVED") "Reopen" else "Mark Resolved",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (thread.status == "RESOLVED") Warning else Success,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    FilledTonalButton(
                        onClick = onClick,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = PrimaryContainer,
                            contentColor = OnPrimaryContainer
                        ),
                        border = BorderStroke(1.dp, Primary.copy(alpha = 0.25f)),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) {
                        Icon(Icons.Outlined.Chat, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Reply", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
