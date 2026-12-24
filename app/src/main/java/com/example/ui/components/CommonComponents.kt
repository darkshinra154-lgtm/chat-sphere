package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun AvatarBadge(
    name: String,
    modifier: Modifier = Modifier,
    isAccent: Boolean = false,
) {
    val bg = if (isAccent) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer
    val fg = if (isAccent) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onPrimaryContainer
    val initial = name.trim().firstOrNull()?.toString()?.uppercase() ?: "د"
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initial,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = fg,
        )
    }
}

@Composable
fun ServerStatusBanner(
    serverUrl: String,
    reachable: Boolean?,
    wsConnected: Boolean,
    isArabic: Boolean,
    onConfigureClick: () -> Unit,
    onRetryClick: () -> Unit,
) {
    val bg = when {
        wsConnected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        reachable == false -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
        else -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
    }
    val fg = if (reachable == false) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface
    val label = when {
        wsConnected -> if (isArabic) "متصل لحظيًا بالخادم" else "Live WebSocket connected"
        reachable == true -> if (isArabic) "الخادم متاح" else "Server reachable"
        reachable == false -> if (isArabic) "تعذر الاتصال بالخادم" else "Server unreachable"
        else -> if (isArabic) "جارٍ فحص الخادم..." else "Checking server..."
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        color = bg,
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (wsConnected || reachable == true) Icons.Outlined.CloudDone else Icons.Outlined.CloudOff,
                contentDescription = label,
                tint = fg,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(serverUrl, style = MaterialTheme.typography.labelSmall, color = fg.copy(alpha = 0.78f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            TextButton(
                onClick = onRetryClick,
                modifier = Modifier.testTag("server_retry_button"),
            ) {
                Text(if (isArabic) "إعادة" else "Retry")
            }
            TextButton(
                onClick = onConfigureClick,
                modifier = Modifier.testTag("server_config_button"),
            ) {
                Icon(Icons.Outlined.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (isArabic) "الخادم" else "Server")
            }
        }
    }
}

@Composable
fun ServerConfigDialog(
    currentUrl: String,
    isArabic: Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var urlInput by remember { mutableStateOf(currentUrl) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isArabic) "عنوان خادم ديجيتال (Node.js)" else "Digital Node.js Server URL") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (isArabic) "أدخل رابط خادمك المستقل (مثال: https://composure-hatchet-parasail.ngrok-free.dev أو http://10.0.2.2:8080 للمحاكي)."
                    else "Enter your self-hosted server URL (e.g. https://composure-hatchet-parasail.ngrok-free.dev or http://10.0.2.2:8080).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    label = { Text(if (isArabic) "رابط الخادم" else "Server URL") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("server_url_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(urlInput); onDismiss() },
                modifier = Modifier.testTag("server_url_save_button"),
            ) {
                Text(if (isArabic) "حفظ وفحص الاتصال" else "Save & Test")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text(if (isArabic) "إلغاء" else "Cancel")
            }
        },
    )
}

@Composable
fun E2eePill(isArabic: Boolean, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
        shape = RoundedCornerShape(999.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                Icons.Outlined.Lock,
                contentDescription = if (isArabic) "تشفير طرفي" else "End-to-end encrypted",
                modifier = Modifier.size(13.dp),
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Text(
                if (isArabic) "تشفير طرفي ECDH + AES-256-GCM" else "E2EE ECDH + AES-256-GCM",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}
