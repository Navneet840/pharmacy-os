package com.example.ui.components

import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.domain.models.SupportChatSendState
import com.example.domain.models.SupportMessage
import com.example.domain.models.SupportThread
import com.example.ui.theme.*
import com.example.util.FeedbackEngine
import com.example.util.ImageCodec
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SupportChatDialog(
    title: String,
    subtitle: String,
    viewerRole: String, // "STORE" or "ADMIN"
    thread: SupportThread?,
    messages: List<SupportMessage>,
    sendState: SupportChatSendState,
    onDismiss: () -> Unit,
    onSendMessage: (text: String, imageBase64: String, onSuccess: () -> Unit) -> Unit,
    onToggleStatus: ((newStatus: String) -> Unit)? = null,
    onDeleteMessagePhoto: ((messageId: String) -> Unit)? = null,
    onClearAllPhotos: (() -> Unit)? = null,
    onClearError: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var draftText by remember { mutableStateOf("") }
    var pendingImageBase64 by remember { mutableStateOf<String?>(null) }
    var isEncodingImage by remember { mutableStateOf(false) }
    var localImageError by remember { mutableStateOf<String?>(null) }
    var previewScreenshot by remember { mutableStateOf<SupportMessage?>(null) }
    var photoIdPendingDelete by remember { mutableStateOf<String?>(null) }
    var confirmClearAllPhotos by remember { mutableStateOf(false) }
    val hasAnyPhotos = remember(messages) { messages.any { it.imageBase64.isNotBlank() } }

    val pickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            isEncodingImage = true
            localImageError = null
            scope.launch {
                val res = ImageCodec.encodeScreenshotUriToBase64(context, uri)
                isEncodingImage = false
                res.onSuccess { b64 ->
                    FeedbackEngine.itemAdded()
                    pendingImageBase64 = b64
                }.onFailure { err ->
                    FeedbackEngine.error()
                    localImageError = err.localizedMessage ?: "Unable to attach selected screenshot"
                }
            }
        }
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    val currentStatus = thread?.status ?: "OPEN"
    val canSend = !sendState.isSending && !isEncodingImage &&
        (draftText.isNotBlank() || !pendingImageBase64.isNullOrBlank())

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Scaffold(
            containerColor = Background,
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                Surface(
                    color = Surface,
                    tonalElevation = 0.dp,
                    shadowElevation = 2.dp
                ) {
                    Column {
                        TopAppBar(
                            title = {
                                Column {
                                    Text(
                                        text = title,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = OnBackground,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = OnSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            },
                            navigationIcon = {
                                IconButton(
                                    onClick = {
                                        FeedbackEngine.tick()
                                        onDismiss()
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("support_chat_close_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = "Close Support Chat"
                                    )
                                }
                            },
                            actions = {
                                if (viewerRole == "ADMIN" && hasAnyPhotos && onClearAllPhotos != null) {
                                    IconButton(
                                        onClick = {
                                            FeedbackEngine.tick()
                                            confirmClearAllPhotos = true
                                        },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("support_admin_clear_photos_btn")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.DeleteSweep,
                                            contentDescription = "Clear Thread Photos",
                                            tint = Error
                                        )
                                    }
                                }
                                if (viewerRole == "ADMIN" && thread != null && onToggleStatus != null) {
                                    val nextStatus = if (currentStatus == "RESOLVED") "OPEN" else "RESOLVED"
                                    val toggleTint = if (currentStatus == "RESOLVED") Success else Warning
                                    Surface(
                                        onClick = {
                                            FeedbackEngine.tap()
                                            onToggleStatus(nextStatus)
                                        },
                                        color = if (currentStatus == "RESOLVED") SuccessBg else WarningBg,
                                        border = BorderStroke(1.dp, toggleTint.copy(alpha = 0.35f)),
                                        shape = RoundedCornerShape(999.dp),
                                        modifier = Modifier
                                            .padding(end = 12.dp)
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("support_admin_toggle_status_btn")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (currentStatus == "RESOLVED") {
                                                    Icons.Filled.CheckCircle
                                                } else {
                                                    Icons.Outlined.TaskAlt
                                                },
                                                contentDescription = null,
                                                tint = toggleTint,
                                                modifier = Modifier.size(15.dp)
                                            )
                                            Text(
                                                text = if (currentStatus == "RESOLVED") "Resolved • Reopen" else "Mark Resolved",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = toggleTint,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                } else if (thread != null) {
                                    SupportStatusPill(
                                        status = currentStatus,
                                        modifier = Modifier.padding(end = 12.dp)
                                    )
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(containerColor = Surface)
                        )
                        HorizontalDivider(color = OutlineStrong, thickness = 1.dp)
                    }
                }
            },
            bottomBar = {
                Surface(
                    color = Surface,
                    tonalElevation = 0.dp,
                    shadowElevation = 8.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        HorizontalDivider(color = OutlineStrong, thickness = 1.dp)

                        // Resolved hint for Store users
                        if (viewerRole == "STORE" && currentStatus == "RESOLVED") {
                            Surface(
                                color = SuccessBg,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Ticket marked Resolved. Send a new message or screenshot anytime to reopen.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Success,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                )
                            }
                        }

                        // Error banner
                        val activeError = localImageError ?: sendState.errorMessage
                        if (!activeError.isNullOrBlank()) {
                            Surface(
                                color = ErrorBg,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = Error, modifier = Modifier.size(16.dp))
                                    Text(
                                        text = activeError,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Error,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = {
                                            localImageError = null
                                            onClearError()
                                        },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(Icons.Filled.Close, contentDescription = "Dismiss error", tint = Error, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }

                        // Pending screenshot attachment preview
                        if (isEncodingImage) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(color = Primary, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Text(
                                    text = "Compressing screenshot for crisp preview...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OnSurfaceVariant
                                )
                            }
                        } else if (!pendingImageBase64.isNullOrBlank()) {
                            PharmacyWellCard(
                                containerColor = SurfaceWell,
                                borderColor = Primary.copy(alpha = 0.45f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, Outline),
                                        modifier = Modifier.size(54.dp)
                                    ) {
                                        Base64ImagePreview(
                                            base64 = pendingImageBase64!!,
                                            contentDescription = "Attached screenshot preview",
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Screenshot attached",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = OnBackground
                                        )
                                        Text(
                                            text = "Add a note below or tap send",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = OnSurfaceVariant
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            FeedbackEngine.tick()
                                            pendingImageBase64 = null
                                        },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("support_remove_image_btn")
                                    ) {
                                        Icon(Icons.Filled.Close, contentDescription = "Remove attached screenshot", tint = OnSurfaceVariant)
                                    }
                                }
                            }
                        }

                        // Composer Input Row
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                onClick = {
                                    if (!sendState.isSending && !isEncodingImage) {
                                        FeedbackEngine.tap()
                                        pickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    }
                                },
                                enabled = !sendState.isSending && !isEncodingImage,
                                color = PrimaryContainer,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, Primary.copy(alpha = 0.3f)),
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("support_attach_image_btn")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Outlined.AddPhotoAlternate,
                                        contentDescription = "Attach Screenshot",
                                        tint = Primary
                                    )
                                }
                            }

                            OutlinedTextField(
                                value = draftText,
                                onValueChange = {
                                    draftText = it
                                    if (sendState.errorMessage != null) onClearError()
                                },
                                placeholder = {
                                    Text(
                                        text = if (viewerRole == "ADMIN") "Write a reply..." else "Describe issue or send screenshot...",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                keyboardOptions = KeyboardOptions(
                                    capitalization = KeyboardCapitalization.Sentences
                                ),
                                maxLines = 4,
                                shape = RoundedCornerShape(16.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = Surface,
                                    unfocusedContainerColor = SurfaceWell,
                                    focusedBorderColor = Primary,
                                    unfocusedBorderColor = Outline,
                                    cursorColor = Primary
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("support_message_input")
                            )

                            FilledIconButton(
                                onClick = {
                                    val textToSend = draftText.trim()
                                    val imgToSend = pendingImageBase64.orEmpty()
                                    if (textToSend.isEmpty() && imgToSend.isEmpty()) return@FilledIconButton
                                    FeedbackEngine.tap()
                                    onSendMessage(textToSend, imgToSend) {
                                        FeedbackEngine.itemAdded()
                                        draftText = ""
                                        pendingImageBase64 = null
                                        localImageError = null
                                    }
                                },
                                enabled = canSend,
                                colors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = Primary,
                                    contentColor = OnPrimary,
                                    disabledContainerColor = SurfaceVariant,
                                    disabledContentColor = OnSurfaceVariant
                                ),
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("support_send_btn")
                            ) {
                                if (sendState.isSending) {
                                    CircularProgressIndicator(
                                        color = OnPrimary,
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Send,
                                        contentDescription = "Send Message"
                                    )
                                }
                            }
                        }
                    }
                }
            }
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Background)
                    .padding(padding)
            ) {
                if (messages.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        PharmacyEmptyStateCard(
                            icon = Icons.Outlined.SupportAgent,
                            title = if (viewerRole == "ADMIN") "No messages yet with this store" else "Need help with PharmacyOS?",
                            subtitle = if (viewerRole == "ADMIN") {
                                "Send a direct message or guidance screenshot to the pharmacy owner."
                            } else {
                                "Describe any billing, stock, or payment issue—or tap the photo button below to send an error screenshot directly to Admin."
                            },
                            modifier = Modifier.widthIn(max = 380.dp)
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(messages, key = { it.id }) { msg ->
                            SupportMessageBubble(
                                message = msg,
                                isMe = msg.senderRole == viewerRole,
                                canDeletePhoto = viewerRole == "ADMIN" && onDeleteMessagePhoto != null && msg.imageBase64.isNotBlank(),
                                onTapImage = {
                                    FeedbackEngine.tap()
                                    previewScreenshot = msg
                                },
                                onDeletePhoto = {
                                    FeedbackEngine.tick()
                                    photoIdPendingDelete = msg.id
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    previewScreenshot?.let { selectedMsg ->
        val fmt = remember { SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()) }
        FullscreenImagePreviewDialog(
            title = if (selectedMsg.senderRole == "ADMIN") "Support Admin Attachment" else "Store Screenshot",
            subtitle = fmt.format(Date(selectedMsg.createdAt)),
            imageBase64 = selectedMsg.imageBase64,
            onDismiss = { previewScreenshot = null }
        )
    }

    photoIdPendingDelete?.let { msgId ->
        MinimalDialog(
            title = "Delete Photo Permanently?",
            subtitle = "This screenshot will be permanently removed from the message to free database storage.",
            icon = Icons.Outlined.DeleteOutline,
            iconTint = Error,
            iconBackground = ErrorBg,
            onDismiss = { photoIdPendingDelete = null },
            actions = {
                MinimalActionRow(
                    primaryLabel = "Delete Photo",
                    primaryDestructive = true,
                    onPrimary = {
                        onDeleteMessagePhoto?.invoke(msgId)
                        photoIdPendingDelete = null
                    },
                    onSecondary = { photoIdPendingDelete = null },
                    primaryTestTag = "support_confirm_delete_photo_btn"
                )
            }
        )
    }

    if (confirmClearAllPhotos) {
        MinimalDialog(
            title = "Clear All Thread Photos?",
            subtitle = "Every screenshot in this support chat will be permanently deleted while keeping all text messages.",
            icon = Icons.Outlined.DeleteSweep,
            iconTint = Error,
            iconBackground = ErrorBg,
            onDismiss = { confirmClearAllPhotos = false },
            actions = {
                MinimalActionRow(
                    primaryLabel = "Clear All Photos",
                    primaryDestructive = true,
                    onPrimary = {
                        onClearAllPhotos?.invoke()
                        confirmClearAllPhotos = false
                    },
                    onSecondary = { confirmClearAllPhotos = false },
                    primaryTestTag = "support_confirm_clear_all_photos_btn"
                )
            }
        )
    }
}

@Composable
private fun SupportMessageBubble(
    message: SupportMessage,
    isMe: Boolean,
    canDeletePhoto: Boolean = false,
    onTapImage: () -> Unit,
    onDeletePhoto: () -> Unit = {}
) {
    val timeText = remember(message.createdAt) {
        SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(message.createdAt))
    }
    val bubbleShape = if (isMe) {
        RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 4.dp)
    } else {
        RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 4.dp, bottomEnd = 18.dp)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isMe) Alignment.End else Alignment.Start
    ) {
        Surface(
            color = if (isMe) Primary else Surface,
            shape = bubbleShape,
            border = BorderStroke(if (isMe) 1.dp else 1.25.dp, if (isMe) HeroBorder else Outline),
            shadowElevation = 2.dp,
            tonalElevation = 0.dp,
            modifier = Modifier.widthIn(max = 300.dp)
        ) {
            Column(
                modifier = Modifier.padding(
                    horizontal = 12.dp,
                    vertical = 9.dp
                ),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (!isMe) {
                    Text(
                        text = if (message.senderRole == "ADMIN") {
                            "Support Admin"
                        } else {
                            message.senderName.ifBlank { message.senderEmail.ifBlank { "Store User" } }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = Primary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (message.imageBase64.isNotBlank()) {
                    Surface(
                        onClick = onTapImage,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, if (isMe) HeroBorder else Outline),
                        color = SurfaceWell,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp, max = 210.dp)
                            .testTag("support_msg_image_${message.id}")
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            Base64ImagePreview(
                                base64 = message.imageBase64,
                                contentDescription = "Support screenshot attachment",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Surface(
                                color = Color.Black.copy(alpha = 0.62f),
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ZoomIn,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = "View HD",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White
                                    )
                                }
                            }
                        }
                    }
                    if (canDeletePhoto) {
                        TextButton(
                            onClick = onDeletePhoto,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = if (isMe) OnPrimary else Error
                            ),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("support_delete_msg_photo_${message.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = "Delete Photo",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Delete Photo", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                if (message.text.isNotBlank()) {
                    Text(
                        text = message.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isMe) OnPrimary else OnBackground
                    )
                }

                Text(
                    text = timeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isMe) OnPrimary.copy(alpha = 0.78f) else OnSurfaceVariant,
                    modifier = Modifier.align(Alignment.End)
                )
            }
        }
    }
}

@Composable
fun SupportStatusPill(
    status: String,
    modifier: Modifier = Modifier
) {
    val isResolved = status == "RESOLVED"
    PharmacyBadgePill(
        text = if (isResolved) "Resolved" else "Open",
        containerColor = if (isResolved) SuccessBg else WarningBg,
        contentColor = if (isResolved) Success else Warning,
        shape = RoundedCornerShape(999.dp),
        modifier = modifier
    )
}

fun formatSupportRelativeTime(ts: Long): String {
    if (ts <= 0L) return "Just now"
    return DateUtils.getRelativeTimeSpanString(
        ts,
        System.currentTimeMillis(),
        DateUtils.MINUTE_IN_MILLIS,
        DateUtils.FORMAT_ABBREV_RELATIVE
    ).toString()
}
