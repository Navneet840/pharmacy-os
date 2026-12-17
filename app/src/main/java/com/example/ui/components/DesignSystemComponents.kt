package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.*
import com.example.util.FeedbackEngine

/**
 * Primary crisp bordered card standing clearly above the cool mineral canvas.
 */
@Composable
fun PharmacyCard(
    modifier: Modifier = Modifier,
    containerColor: Color = Surface,
    borderColor: Color = Outline,
    borderWidth: Dp = 1.25.dp,
    shape: Shape = RoundedCornerShape(18.dp),
    shadowElevation: Dp = 2.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val cardModifier = modifier
        .fillMaxWidth()
        .then(
            if (onClick != null) {
                Modifier
                    .clip(shape)
                    .clickable(onClick = onClick)
            } else {
                Modifier
            }
        )

    Surface(
        color = containerColor,
        contentColor = OnSurface,
        shape = shape,
        border = BorderStroke(borderWidth, borderColor),
        shadowElevation = shadowElevation,
        tonalElevation = 0.dp,
        modifier = cardModifier
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

/**
 * Hero emerald gradient card for primary store KPIs & financial highlights.
 */
@Composable
fun PharmacyHeroCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(22.dp),
    shadowElevation: Dp = 6.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        color = Primary,
        contentColor = OnPrimary,
        shape = shape,
        border = BorderStroke(1.dp, HeroBorder),
        shadowElevation = shadowElevation,
        tonalElevation = 0.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        colors = listOf(HeroGradientStart, HeroGradientEnd)
                    )
                )
        ) {
            Column(modifier = Modifier.fillMaxWidth(), content = content)
        }
    }
}

/**
 * Recessed well container placed inside white cards for GST summaries, secondary metrics, or batch sub-rows.
 */
@Composable
fun PharmacyWellCard(
    modifier: Modifier = Modifier,
    containerColor: Color = SurfaceWell,
    borderColor: Color = OutlineSubtle,
    shape: Shape = RoundedCornerShape(12.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val wellModifier = modifier
        .fillMaxWidth()
        .then(
            if (onClick != null) {
                Modifier
                    .clip(shape)
                    .clickable(onClick = onClick)
            } else {
                Modifier
            }
        )

    Surface(
        color = containerColor,
        contentColor = OnSurface,
        shape = shape,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 0.dp,
        modifier = wellModifier
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

/**
 * High-legibility semantic status pill with subtle tinted border so badges never wash out.
 */
@Composable
fun PharmacyBadgePill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    borderColor: Color = contentColor.copy(alpha = 0.28f),
    leadingIcon: ImageVector? = null,
    shape: Shape = RoundedCornerShape(8.dp)
) {
    Surface(
        color = containerColor,
        shape = shape,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 0.dp,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(12.dp)
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Uniform recessed pill-track segmented control shared across multi-tab screens.
 */
@Composable
fun PharmacySegmentedTabs(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    tabTestTags: List<String>? = null
) {
    Surface(
        color = SurfaceVariant,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, Outline),
        tonalElevation = 0.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            options.forEachIndexed { idx, label ->
                val selected = selectedIndex == idx
                val tag = tabTestTags?.getOrNull(idx)
                Surface(
                    color = if (selected) Surface else Color.Transparent,
                    shape = RoundedCornerShape(10.dp),
                    border = if (selected) BorderStroke(1.dp, OutlineStrong) else null,
                    shadowElevation = if (selected) 2.dp else 0.dp,
                    tonalElevation = 0.dp,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            FeedbackEngine.tick()
                            onSelect(idx)
                        }
                        .then(if (tag != null) Modifier.testTag(tag) else Modifier)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (selected) Primary else OnSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/**
 * Standardized outlined search field with crisp white surface, visible border, and 48.dp clear button.
 */
@Composable
fun PharmacySearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    searchContentDescription: String = "Search",
    trailingContent: (@Composable () -> Unit)? = null
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = searchContentDescription,
                tint = OnSurfaceVariant
            )
        },
        trailingIcon = {
            when {
                value.isNotEmpty() -> {
                    IconButton(
                        onClick = {
                            FeedbackEngine.tick()
                            onValueChange("")
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Clear search",
                            tint = OnSurfaceVariant
                        )
                    }
                }
                trailingContent != null -> trailingContent()
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(14.dp),
        colors = pharmacyTextFieldColors(),
        modifier = modifier.fillMaxWidth()
    )
}

@Composable
fun pharmacyTextFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = Surface,
    unfocusedContainerColor = Surface,
    disabledContainerColor = SurfaceWell,
    focusedBorderColor = Primary,
    unfocusedBorderColor = Outline,
    disabledBorderColor = OutlineSubtle,
    focusedLabelColor = Primary,
    unfocusedLabelColor = OnSurfaceVariant,
    cursorColor = Primary
)

/**
 * Crisp bordered empty-state card with circular icon badge and optional action button.
 */
@Composable
fun PharmacyEmptyStateCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    iconTint: Color = Primary,
    iconBackground: Color = PrimaryContainer,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    PharmacyCard(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                color = iconBackground,
                shape = CircleShape,
                border = BorderStroke(1.dp, iconTint.copy(alpha = 0.25f)),
                modifier = Modifier.size(52.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = OnBackground,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = OnSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (!actionLabel.isNullOrBlank() && onAction != null) {
                Spacer(modifier = Modifier.height(14.dp))
                FilledTonalButton(
                    onClick = {
                        FeedbackEngine.tap()
                        onAction()
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = PrimaryContainer,
                        contentColor = OnPrimaryContainer
                    ),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(actionLabel, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

/**
 * Sticky bottom checkout / summary dock with crisp top separator and navigation-bar padding.
 */
@Composable
fun PharmacyStickyBottomBar(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        color = Surface,
        shadowElevation = 10.dp,
        tonalElevation = 0.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            HorizontalDivider(color = OutlineStrong, thickness = 1.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                content = content
            )
        }
    }
}

/**
 * Section header with optional count pill or trailing action.
 */
@Composable
fun PharmacySectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    countText: String? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = OnBackground
            )
            if (!countText.isNullOrBlank()) {
                PharmacyBadgePill(
                    text = countText,
                    containerColor = SurfaceVariant,
                    contentColor = OnSurfaceVariant,
                    borderColor = Outline
                )
            }
        }
        if (trailing != null) {
            trailing()
        }
    }
}
