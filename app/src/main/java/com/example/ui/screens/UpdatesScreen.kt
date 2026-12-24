package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.ChannelItem
import com.example.data.model.ServerConfig
import com.example.data.model.StatusItem
import com.example.ui.DigitalViewModel
import com.example.ui.components.AvatarBadge

@Composable
fun UpdatesScreen(
    vm: DigitalViewModel,
    statuses: List<StatusItem>,
    channels: List<ChannelItem>,
    serverConfig: ServerConfig,
    isArabic: Boolean,
) {
    var showStatusDialog by remember { mutableStateOf(false) }
    var showChannelDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text(
                if (isArabic) "التحديثات" else "Updates",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        // Status section
        if (serverConfig.isEnabled("status_module")) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(if (isArabic) "الحالة (24 ساعة)" else "Status (24h)", style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(
                        onClick = { showStatusDialog = true },
                        modifier = Modifier.testTag("updates_add_status_button"),
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text(if (isArabic) "إضافة حالة" else "Add Status")
                    }
                }
            }

            if (statuses.isEmpty()) {
                item {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            if (isArabic) "لا توجد حالات نشطة حاليًا. شارك نصًا مع تحديد الجمهور بدقة."
                            else "No active statuses yet. Share text with custom audience privacy.",
                            modifier = Modifier.padding(14.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                items(statuses, key = { it.id }) { sts ->
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))) {
                        Row(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            AvatarBadge(name = sts.ownerName, isAccent = !sts.viewed)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(sts.ownerName, style = MaterialTheme.typography.titleSmall)
                                Text(sts.text, style = MaterialTheme.typography.bodyMedium)
                                if (sts.viewCount != null) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Icon(Icons.Outlined.Visibility, contentDescription = null)
                                        Text("${sts.viewCount}", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Channels section
        if (serverConfig.isEnabled("channels_module")) {
            item {
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(if (isArabic) "القنوات" else "Channels", style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(
                        onClick = { showChannelDialog = true },
                        modifier = Modifier.testTag("updates_add_channel_button"),
                    ) {
                        Icon(Icons.Outlined.Campaign, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text(if (isArabic) "إنشاء قناة" else "New Channel")
                    }
                }
            }

            if (channels.isEmpty()) {
                item {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            if (isArabic) "القنوات تحمي خصوصية المتابعين ولا تكشف بريدهم أو بياناتهم للمسؤول أو للآخرين."
                            else "Channels protect follower privacy without exposing emails or contact info.",
                            modifier = Modifier.padding(14.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                items(channels, key = { it.id }) { ch ->
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Row(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            AvatarBadge(name = ch.name, isAccent = true)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(ch.name, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    ch.latestUpdateText ?: ch.description.ifBlank { ch.category },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                )
                                Text(
                                    if (isArabic) "${ch.followerCount} متابع" else "${ch.followerCount} followers",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            if (ch.following) {
                                OutlinedButton(onClick = { vm.toggleFollowChannel(ch.id, false) }) {
                                    Text(if (isArabic) "إلغاء" else "Unfollow")
                                }
                            } else {
                                Button(onClick = { vm.toggleFollowChannel(ch.id, true) }) {
                                    Text(if (isArabic) "متابعة" else "Follow")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showStatusDialog) {
        var text by remember { mutableStateOf("") }
        var audience by remember { mutableStateOf("contacts") }
        AlertDialog(
            onDismissRequest = { showStatusDialog = false },
            title = { Text(if (isArabic) "نشر حالة جديدة" else "Post New Status") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        label = { Text(if (isArabic) "نص الحالة" else "Status text") },
                        modifier = Modifier.fillMaxWidth().testTag("status_text_input"),
                    )
                    Text(if (isArabic) "الجمهور:" else "Audience:", style = MaterialTheme.typography.labelMedium)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("contacts" to (if (isArabic) "جهات اتصالي" else "Contacts"), "except" to (if (isArabic) "باستثناء..." else "Except"), "only" to (if (isArabic) "فقط مع..." else "Only")).forEach { (k, label) ->
                            FilterChip(selected = audience == k, onClick = { audience = k }, label = { Text(label) })
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (text.isNotBlank()) {
                        vm.postStatus(text.trim(), audience, "#0E4D5C")
                        showStatusDialog = false
                    }
                }) { Text(if (isArabic) "نشر" else "Post") }
            },
            dismissButton = { OutlinedButton(onClick = { showStatusDialog = false }) { Text(if (isArabic) "إلغاء" else "Cancel") } },
        )
    }

    if (showChannelDialog) {
        var name by remember { mutableStateOf("") }
        var category by remember { mutableStateOf(if (isArabic) "أخبار" else "News") }
        var desc by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showChannelDialog = false },
            title = { Text(if (isArabic) "إنشاء قناة بث" else "Create Channel") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(if (isArabic) "اسم القناة" else "Channel name") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = category, onValueChange = { category = it }, label = { Text(if (isArabic) "التصنيف" else "Category") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text(if (isArabic) "الوصف" else "Description") }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (name.isNotBlank()) {
                        vm.createChannel(name.trim(), category.trim(), desc.trim())
                        showChannelDialog = false
                    }
                }) { Text(if (isArabic) "إنشاء" else "Create") }
            },
            dismissButton = { OutlinedButton(onClick = { showChannelDialog = false }) { Text(if (isArabic) "إلغاء" else "Cancel") } },
        )
    }
}
