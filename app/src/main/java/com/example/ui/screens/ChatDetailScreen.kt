package com.example.ui.screens

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.ConversationItem
import com.example.data.model.MessageItem
import com.example.ui.DigitalViewModel
import com.example.ui.components.AvatarBadge
import com.example.ui.components.E2eePill
import com.example.ui.theme.BubbleIncomingDark
import com.example.ui.theme.BubbleIncomingLight
import com.example.ui.theme.BubbleOutgoingDark
import com.example.ui.theme.BubbleOutgoingLight
import org.json.JSONObject

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatDetailScreen(
    vm: DigitalViewModel,
    conversation: ConversationItem,
    messages: List<MessageItem>,
    draft: String,
    currentUserId: String?,
    isArabic: Boolean,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    var replyTarget by remember { mutableStateOf<MessageItem?>(null) }
    var viewOnceNext by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    // Zero-permission Android Photo Picker per Google Play Policy
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            vm.showInfo(
                if (isArabic) "تم اختيار الوسائط محليًا بنجاح (الرفع يتطلب خادم وسائط متصل)."
                else "Media selected via Photo Picker (upload requires connected server).",
            )
        }
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            vm.showInfo(if (isArabic) "إذن الميكروفون متاح لتسجيل الرسائل الصوتية." else "Microphone permission granted for voice notes.")
        } else {
            vm.showInfo(if (isArabic) "تم رفض إذن الميكروفون." else "Microphone permission denied.")
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .imePadding(),
    ) {
        // Header
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("chat_detail_back_button")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = if (isArabic) "رجوع" else "Back")
                }
                AvatarBadge(name = conversation.title, modifier = Modifier.size(40.dp), isAccent = conversation.type == "group")
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(conversation.title, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    Text(
                        if (conversation.encrypted) (if (isArabic) "مشفرة طرفيًا" else "End-to-end encrypted")
                        else (if (isArabic) "اتصال محمي TLS" else "TLS protected"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                IconButton(
                    onClick = { vm.startCall(conversation.title, "audio") },
                    modifier = Modifier.testTag("chat_audio_call_button"),
                ) {
                    Icon(Icons.Outlined.Call, contentDescription = if (isArabic) "مكالمة صوتية" else "Audio call")
                }
                IconButton(
                    onClick = { vm.startCall(conversation.title, "video") },
                    modifier = Modifier.testTag("chat_video_call_button"),
                ) {
                    Icon(Icons.Outlined.Videocam, contentDescription = if (isArabic) "مكالمة فيديو" else "Video call")
                }
                Box {
                    IconButton(onClick = { showMoreMenu = true }) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = if (isArabic) "المزيد" else "More")
                    }
                    DropdownMenu(expanded = showMoreMenu, onDismissRequest = { showMoreMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(if (isArabic) "تفعيل الرسائل المختفية (24 ساعة)" else "Disappearing (24h)") },
                            onClick = {
                                showMoreMenu = false
                                vm.performConversationAction(conversation.id, "settings", JSONObject().put("disappearingHours", 24))
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(if (conversation.restrictedMode) (if (isArabic) "إلغاء تقييد المحادثة" else "Disable Restricted Mode") else (if (isArabic) "تقييد المحادثة" else "Restrict Chat")) },
                            onClick = {
                                showMoreMenu = false
                                vm.performConversationAction(conversation.id, "settings", JSONObject().put("restrictedMode", !conversation.restrictedMode))
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(if (isArabic) "تبديل عرض لمرة واحدة للرسالة التالية" else "Toggle View Once next") },
                            onClick = {
                                showMoreMenu = false
                                viewOnceNext = !viewOnceNext
                                vm.showInfo(if (viewOnceNext) (if (isArabic) "الرسالة القادمة ستُعرض لمرة واحدة" else "Next message View Once") else (if (isArabic) "تم الإلغاء" else "Disabled"))
                            },
                        )
                    }
                }
            }
        }

        // Messages area
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    E2eePill(isArabic = isArabic)
                }
                Spacer(Modifier.height(6.dp))
            }

            if (messages.isEmpty()) {
                item {
                    Box(modifier = Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                        Text(
                            if (isArabic) "لا توجد رسائل بعد. ابدأ بكتابة رسالة أدناه." else "No messages yet. Type a message below.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }

            items(messages, key = { it.id }) { msg ->
                val isMine = msg.senderUserId == currentUserId
                var menuOpen by remember { mutableStateOf(false) }
                val bubbleColor = when {
                    isMine && isDark -> BubbleOutgoingDark
                    isMine -> BubbleOutgoingLight
                    isDark -> BubbleIncomingDark
                    else -> BubbleIncomingLight
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (isMine) Arrangement.End else Arrangement.Start,
                ) {
                    Box {
                        Surface(
                            color = bubbleColor,
                            shape = RoundedCornerShape(
                                topStart = 16.dp,
                                topEnd = 16.dp,
                                bottomStart = if (isMine) 16.dp else 4.dp,
                                bottomEnd = if (isMine) 4.dp else 16.dp,
                            ),
                            tonalElevation = 1.dp,
                            modifier = Modifier
                                .widthIn(max = 290.dp)
                                .combinedClickable(onClick = {}, onLongClick = { menuOpen = true })
                                .testTag("message_bubble_${msg.id}"),
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                if (msg.viewOnce) {
                                    Text(
                                        if (isArabic) "عرض لمرة واحدة" else "View Once",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.secondary,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                Text(
                                    text = msg.text,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (msg.deleted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                )
                                Spacer(Modifier.height(4.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (msg.pinned) Icon(Icons.Filled.PushPin, contentDescription = null, modifier = Modifier.size(12.dp), tint = MaterialTheme.colorScheme.primary)
                                    if (msg.starred) Icon(Icons.Filled.Star, contentDescription = null, modifier = Modifier.size(12.dp), tint = MaterialTheme.colorScheme.secondary)
                                    if (msg.editedAt != null) {
                                        Text(if (isArabic) "معدّلة" else "edited", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (msg.reactions.isNotEmpty()) {
                                        Text(
                                            msg.reactions.entries.joinToString(" ") { "${it.key}${it.value}" },
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    }
                                }
                            }
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(text = { Text(if (isArabic) "رد" else "Reply") }, onClick = { menuOpen = false; replyTarget = msg })
                            DropdownMenuItem(text = { Text("👍  ❤️  😂  👏") }, onClick = { menuOpen = false; vm.reactToMessage(msg.id, "👍") })
                            DropdownMenuItem(
                                text = { Text(if (msg.pinned) (if (isArabic) "إلغاء التثبيت" else "Unpin") else (if (isArabic) "تثبيت" else "Pin")) },
                                onClick = { menuOpen = false; vm.togglePinMessage(msg.id, msg.pinned) },
                            )
                            DropdownMenuItem(
                                text = { Text(if (msg.starred) (if (isArabic) "إزالة النجمة" else "Unstar") else (if (isArabic) "تمييز بنجمة" else "Star")) },
                                onClick = { menuOpen = false; vm.toggleStarMessage(msg.id, msg.starred) },
                            )
                            DropdownMenuItem(
                                text = { Text(if (isArabic) "حذف لدي" else "Delete for me") },
                                onClick = { menuOpen = false; vm.deleteMessage(msg.id, false) },
                            )
                            if (isMine && !msg.deleted) {
                                DropdownMenuItem(
                                    text = { Text(if (isArabic) "حذف لدى الجميع" else "Delete for everyone", color = MaterialTheme.colorScheme.error) },
                                    onClick = { menuOpen = false; vm.deleteMessage(msg.id, true) },
                                )
                            }
                        }
                    }
                }
            }
        }

        // Reply bar
        val target = replyTarget
        if (target != null) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(if (isArabic) "رد على رسالة" else "Replying to", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        Text(target.text, maxLines = 1, style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(onClick = { replyTarget = null }) {
                        Icon(Icons.Outlined.Close, contentDescription = if (isArabic) "إغلاق الرد" else "Cancel reply")
                    }
                }
            }
        }

        // Composer
        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = {
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                    },
                    modifier = Modifier.testTag("chat_attach_button"),
                ) {
                    Icon(Icons.Outlined.AttachFile, contentDescription = if (isArabic) "إرفاق ملف" else "Attach media")
                }
                OutlinedTextField(
                    value = draft,
                    onValueChange = { vm.updateDraft(it) },
                    placeholder = {
                        Text(
                            if (viewOnceNext) (if (isArabic) "رسالة تُعرض لمرة واحدة..." else "View once message...")
                            else (if (isArabic) "اكتب رسالة..." else "Type a message..."),
                        )
                    },
                    maxLines = 4,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("chat_composer_input"),
                )
                Spacer(Modifier.width(6.dp))
                if (draft.isBlank()) {
                    IconButton(
                        onClick = { micPermLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                        modifier = Modifier.testTag("chat_mic_button"),
                    ) {
                        Icon(Icons.Outlined.Mic, contentDescription = if (isArabic) "تسجيل صوتي" else "Voice message", tint = MaterialTheme.colorScheme.primary)
                    }
                } else {
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        shape = CircleShape,
                    ) {
                        IconButton(
                            onClick = {
                                vm.sendTextMessage(draft, replyTarget?.id, viewOnceNext)
                                replyTarget = null
                                viewOnceNext = false
                            },
                            modifier = Modifier.testTag("chat_send_button"),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = if (isArabic) "إرسال" else "Send", tint = MaterialTheme.colorScheme.onPrimary)
                        }
                    }
                }
            }
        }
    }
}
