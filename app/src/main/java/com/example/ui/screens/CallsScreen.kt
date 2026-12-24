package com.example.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddLink
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.CallItem
import com.example.data.model.ServerConfig
import com.example.ui.DigitalViewModel

@Composable
fun CallsScreen(
    vm: DigitalViewModel,
    calls: List<CallItem>,
    lastGuestUrl: String?,
    serverConfig: ServerConfig,
    isArabic: Boolean,
) {
    val clipboard = LocalClipboardManager.current
    var showCreateDialog by remember { mutableStateOf(false) }
    var pendingCallType by remember { mutableStateOf("audio") }

    val callPermsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        val micOk = result[Manifest.permission.RECORD_AUDIO] == true
        if (micOk) showCreateDialog = true
        else vm.showInfo(if (isArabic) "يلزم إذن الميكروفون لإجراء المكالمات." else "Microphone permission is required for calls.")
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                if (isArabic) "المكالمات" else "Calls",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                if (serverConfig.turnConfigured) {
                    if (isArabic) "WebRTC + خادم TURN مهيأ للاتصال الآمن" else "WebRTC + TURN relay configured"
                } else {
                    if (isArabic) "STUN جاهز؛ يُنصح بتشغيل coturn ذاتي الاستضافة للمكالمات الجماعية وإخفاء IP"
                    else "STUN ready; configure self-hosted coturn for relay & group calls"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        pendingCallType = "audio"
                        callPermsLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                    },
                    modifier = Modifier.weight(1f).testTag("calls_new_audio_button"),
                ) {
                    Icon(Icons.Outlined.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (isArabic) "صوتية" else "Audio")
                }
                OutlinedButton(
                    onClick = {
                        pendingCallType = "video"
                        callPermsLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA))
                    },
                    modifier = Modifier.weight(1f).testTag("calls_new_video_button"),
                ) {
                    Icon(Icons.Outlined.Videocam, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (isArabic) "فيديو" else "Video")
                }
            }
        }

        if (!lastGuestUrl.isNullOrBlank()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.AddLink, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                if (isArabic) "رابط انضمام الضيوف (بموافقة المضيف)" else "Guest Join Link (Host approval)",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                            Text(lastGuestUrl, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                        }
                        IconButton(onClick = {
                            clipboard.setText(AnnotatedString(lastGuestUrl))
                            vm.showInfo(if (isArabic) "تم نسخ رابط الضيف" else "Guest link copied")
                        }) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = if (isArabic) "نسخ الرابط" else "Copy link")
                        }
                    }
                }
            }
        }

        if (calls.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (isArabic) "سجل المكالمات فارغ حاليًا. أنشئ غرفة اتصال فردية أو جماعية برابط ضيف."
                        else "Call history is empty. Create a 1:1 or group call with a guest join link.",
                        modifier = Modifier.padding(20.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            items(calls, key = { it.id }) { call ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            if (call.callType == "video") Icons.Outlined.Videocam else Icons.Outlined.Call,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(call.title, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${if (call.callType == "video") (if (isArabic) "فيديو" else "Video") else (if (isArabic) "صوتية" else "Audio")} • ${call.state}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        var title by remember { mutableStateOf(if (isArabic) "مكالمة ديجيتال" else "Digital Call") }
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text(if (isArabic) "بدء غرفة اتصال WebRTC" else "Start WebRTC Call Room") },
            text = {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(if (isArabic) "عنوان المكالمة" else "Call title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(onClick = {
                    vm.startCall(title.ifBlank { "Digital Call" }, pendingCallType)
                    showCreateDialog = false
                }) { Text(if (isArabic) "إنشاء الغرفة" else "Create Room") }
            },
            dismissButton = {
                OutlinedButton(onClick = { showCreateDialog = false }) { Text(if (isArabic) "إلغاء" else "Cancel") }
            },
        )
    }
}
