package com.example.ui.components

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ui.theme.*
import com.example.util.FeedbackEngine
import kotlinx.coroutines.delay

enum class MinimalPillTone {
    INFO,
    SUCCESS,
    WARNING,
    ERROR
}

/**
 * Slim floating notification pill that hovers cleanly beneath the status bar
 * without shifting underlying screen content, and auto-dismisses after [autoDismissMs].
 */
@Composable
fun MinimalFloatingPill(
    visible: Boolean,
    message: String,
    tone: MinimalPillTone = MinimalPillTone.INFO,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    autoDismissKey: Any? = message,
    autoDismissMs: Long = 4000L,
    testTag: String = "minimal_floating_pill",
    modifier: Modifier = Modifier
) {
    LaunchedEffect(visible, autoDismissKey) {
        if (visible && autoDismissMs > 0L) {
            delay(autoDismissMs)
            onDismiss()
        }
    }

    val dotColor = when (tone) {
        MinimalPillTone.INFO -> Primary
        MinimalPillTone.SUCCESS -> Success
        MinimalPillTone.WARNING -> Warning
        MinimalPillTone.ERROR -> Error
    }

    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(
            animationSpec = tween(220),
            initialOffsetY = { -it - 24 }
        ) + fadeIn(animationSpec = tween(200)),
        exit = slideOutVertically(
            animationSpec = tween(180),
            targetOffsetY = { -it - 24 }
        ) + fadeOut(animationSpec = tween(160)),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            contentAlignment = Alignment.TopCenter
        ) {
            Surface(
                modifier = Modifier
                    .widthIn(max = 460.dp)
                    .fillMaxWidth()
                    .testTag(testTag),
                shape = RoundedCornerShape(999.dp),
                color = Surface,
                border = BorderStroke(1.25.dp, OutlineStrong),
                shadowElevation = 8.dp,
                tonalElevation = 0.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )

                    Spacer(modifier = Modifier.width(10.dp))

                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = OnSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    if (!actionLabel.isNullOrBlank() && onAction != null) {
                        Text(
                            text = actionLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (tone == MinimalPillTone.ERROR) Error else Primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable {
                                    FeedbackEngine.tap()
                                    onAction()
                                }
                                .padding(horizontal = 12.dp, vertical = 12.dp)
                                .testTag("${testTag}_action")
                        )
                    }

                    IconButton(
                        onClick = {
                            FeedbackEngine.tick()
                            onDismiss()
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("${testTag}_dismiss")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Dismiss notification",
                            tint = OnSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Top-floating minimal pill host for standard SnackbarHostState messages so
 * feedback toasts match the app's calm floating pill aesthetic.
 */
@Composable
fun MinimalSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier
) {
    SnackbarHost(
        hostState = hostState,
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) { data ->
        val msg = data.visuals.message
        val tone = remember(msg) {
            val lower = msg.lowercase()
            when {
                lower.contains("error") || lower.contains("failed") || lower.contains("could not") || lower.contains("invalid") || lower.contains("unable") -> MinimalPillTone.ERROR
                lower.contains("low") || lower.contains("warning") || lower.contains("overdue") -> MinimalPillTone.WARNING
                lower.contains("added") || lower.contains("saved") || lower.contains("updated") || lower.contains("completed") || lower.contains("exported") || lower.contains("restored") -> MinimalPillTone.SUCCESS
                else -> MinimalPillTone.INFO
            }
        }
        val dotColor = when (tone) {
            MinimalPillTone.INFO -> Primary
            MinimalPillTone.SUCCESS -> Success
            MinimalPillTone.WARNING -> Warning
            MinimalPillTone.ERROR -> Error
        }

        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.TopCenter
        ) {
            Surface(
                modifier = Modifier
                    .widthIn(max = 460.dp)
                    .fillMaxWidth()
                    .testTag("minimal_snackbar_pill"),
                shape = RoundedCornerShape(999.dp),
                color = Surface,
                border = BorderStroke(1.25.dp, OutlineStrong),
                shadowElevation = 8.dp,
                tonalElevation = 0.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = OnSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 8.dp)
                    )
                    data.visuals.actionLabel?.let { label ->
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            color = Primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { data.performAction() }
                                .padding(horizontal = 12.dp, vertical = 12.dp)
                        )
                    }
                    IconButton(
                        onClick = { data.dismiss() },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Dismiss message",
                            tint = OnSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Clean, airy Material 3 ModalBottomSheet shell used across lists, detail views, and forms.
 * Features a subtle drag handle, structured header with close icon, hairline divider,
 * keyboard + navigation bar inset awareness, and optional sticky footer.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MinimalBottomSheet(
    title: String,
    onDismiss: () -> Unit,
    subtitle: String? = null,
    headerTrailing: (@Composable RowScope.() -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Surface,
        contentColor = OnSurface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        tonalElevation = 0.dp,
        scrimColor = OnBackground.copy(alpha = 0.36f),
        dragHandle = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 38.dp, height = 4.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(OutlineStrong)
                )
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = OnSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = OnSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (headerTrailing != null) {
                    headerTrailing()
                }
                IconButton(
                    onClick = {
                        FeedbackEngine.tick()
                        onDismiss()
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("sheet_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Close",
                        tint = OnSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            HorizontalDivider(color = OutlineSubtle, thickness = 1.dp)

            // Body
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                content = content
            )

            // Optional Sticky Footer
            if (footer != null) {
                HorizontalDivider(color = Outline, thickness = 1.dp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                ) {
                    footer()
                }
            }
        }
    }
}

/**
 * Balanced 2-button action row for bottom sheets and minimal dialogs.
 */
@Composable
fun MinimalActionRow(
    primaryLabel: String,
    onPrimary: () -> Unit,
    primaryEnabled: Boolean = true,
    primaryDestructive: Boolean = false,
    primaryLoading: Boolean = false,
    secondaryLabel: String? = "Cancel",
    onSecondary: (() -> Unit)? = null,
    primaryTestTag: String? = null,
    secondaryTestTag: String? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!secondaryLabel.isNullOrBlank() && onSecondary != null) {
            OutlinedButton(
                onClick = {
                    FeedbackEngine.tick()
                    onSecondary()
                },
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.25.dp, OutlineStrong),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = OnSurface),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .then(if (secondaryTestTag != null) Modifier.testTag(secondaryTestTag) else Modifier)
            ) {
                Text(
                    text = secondaryLabel,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Button(
            onClick = onPrimary,
            enabled = primaryEnabled && !primaryLoading,
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (primaryDestructive) Error else Primary,
                contentColor = OnPrimary
            ),
            elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp, pressedElevation = 0.dp),
            modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .then(if (primaryTestTag != null) Modifier.testTag(primaryTestTag) else Modifier)
        ) {
            if (primaryLoading) {
                CircularProgressIndicator(
                    color = OnPrimary,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp)
                )
            } else {
                Text(
                    text = primaryLabel,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Compact, crisp center dialog for confirmations and short receipt summaries.
 * Pure white Surface, crisp 1.25dp OutlineStrong border, 24dp radius, balanced footer buttons.
 */
@Composable
fun MinimalDialog(
    title: String,
    onDismiss: () -> Unit,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = Primary,
    iconBackground: Color = PrimaryContainer,
    actions: @Composable () -> Unit,
    content: (@Composable ColumnScope.() -> Unit)? = null
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .widthIn(max = 380.dp),
            shape = RoundedCornerShape(24.dp),
            color = Surface,
            border = BorderStroke(1.25.dp, OutlineStrong),
            shadowElevation = 10.dp,
            tonalElevation = 0.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(22.dp)
            ) {
                if (icon != null) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(iconBackground),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = iconTint,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                }

                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = OnSurface
                )

                if (!subtitle.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = OnSurfaceVariant
                    )
                }

                if (content != null) {
                    Spacer(modifier = Modifier.height(14.dp))
                    content()
                }

                Spacer(modifier = Modifier.height(20.dp))
                actions()
            }
        }
    }
}
