package com.example.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.GroupAdd
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NoteAlt
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.ConversationItem
import com.example.ui.DigitalViewModel
import com.example.ui.components.AvatarBadge
import com.example.ui.components.ServerStatusBanner
import org.json.JSONObject

private enum class ChatFilter { ALL, UNREAD, FAVORITES, GROUPS, ARCHIVED }

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatsScreen(
    vm: DigitalViewModel,
    conversations: List<ConversationItem>,
    serverUrl: String,
    reachable: Boolean?,
    wsConnected: Boolean,
    isArabic: Boolean,
    onOpenServerConfig: () -> Unit,
    onOpenChat: (ConversationItem) -> Unit,
) {
    var searchQuery by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(ChatFilter.ALL) }
    var showNewGroupDialog by remember { mutableStateOf(false) }
    var showNewMenu by remember { mutableStateOf(false) }

    val filtered = remember(conversations, searchQuery, filter) {
        conversations.filter { c ->
            val matchesFilter = when (filter) {
                ChatFilter.ALL -> !c.archived
                ChatFilter.UNREAD -> !c.archived && c.unreadCount > 0
                ChatFilter.FAVORITES -> !c.archived && c.favorite
                ChatFilter.GROUPS -> !c.archived && c.type == "group"
                ChatFilter.ARCHIVED -> c.archived
            }
            val matchesSearch = searchQuery.isBlank() || c.title.contains(searchQuery, ignoreCase = true) || c.lastPreview.contains(searchQuery, ignoreCase = true)
            matchesFilter && matchesSearch
        }
    }

    Scaffold(
        floatingActionButton = {
            Box {
                FloatingActionButton(
                    onClick = { showNewMenu = true },
                    containerColor = MaterialTheme.colorScheme.secondary,
                    contentColor = MaterialTheme.colorScheme.onSecondary,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.testTag("chats_new_fab"),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = if (isArabic) "محادثة جديدة" else "New chat")
                }
                DropdownMenu(expanded = showNewMenu, onDismissRequest = { showNewMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(if (isArabic) "مساحة ملاحظاتي الشخصية" else "Personal Notes Space") },
                        leadingIcon = { Icon(Icons.Outlined.NoteAlt, contentDescription = null) },
                        onClick = { showNewMenu = false; vm.startNotesSpace() },
                    )
                    DropdownMenuItem(
                        text = { Text(if (isArabic) "إنشاء مجموعة جديدة" else "New Group") },
                        leadingIcon = { Icon(Icons.Outlined.GroupAdd, contentDescription = null) },
                        onClick = { showNewMenu = false; showNewGroupDialog = true },
                    )
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    if (isArabic) "المحادثات" else "Chats",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                IconButton(
                    onClick = { vm.syncAllData() },
                    modifier = Modifier.testTag("chats_refresh_button"),
                ) {
                    Icon(Icons.Outlined.Refresh, contentDescription = if (isArabic) "تحديث" else "Refresh")
                }
            }

            ServerStatusBanner(
                serverUrl = serverUrl,
                reachable = reachable,
                wsConnected = wsConnected,
                isArabic = isArabic,
                onConfigureClick = onOpenServerConfig,
                onRetryClick = { vm.checkServerConfig(); vm.syncAllData() },
            )

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(if (isArabic) "ابحث في المحادثات والمجموعات..." else "Search chats and groups...") },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .testTag("chats_search_input"),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val chips = listOf(
                    ChatFilter.ALL to (if (isArabic) "الكل" else "All"),
                    ChatFilter.UNREAD to (if (isArabic) "غير المقروءة" else "Unread"),
                    ChatFilter.FAVORITES to (if (isArabic) "المفضلة" else "Favorites"),
                    ChatFilter.GROUPS to (if (isArabic) "المجموعات" else "Groups"),
                    ChatFilter.ARCHIVED to (if (isArabic) "المؤرشفة" else "Archived"),
                )
                chips.forEach { (key, label) ->
                    FilterChip(
                        selected = filter == key,
                        onClick = { filter = key },
                        label = { Text(label) },
                        modifier = Modifier.testTag("chats_filter_${key.name.lowercase()}"),
                    )
                }
            }

            if (filtered.isEmpty()) {
                val previewPainter = if (LocalInspectionMode.current) painterResource(R.drawable.img_empty_chats) else null
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    AsyncImage(
                        model = R.drawable.img_empty_chats,
                        contentDescription = if (isArabic) "لا توجد محادثات بعد" else "No chats yet",
                        placeholder = previewPainter,
                        error = previewPainter,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth(0.62f)
                            .aspectRatio(4f / 3f),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        if (isArabic) "لا توجد محادثات مطابقة الآن" else "No matching chats yet",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (isArabic) "ابدأ مساحة ملاحظات شخصية أو أنشئ مجموعة جديدة عبر زر الإضافة."
                        else "Start a personal notes space or create a new group using the + button.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 88.dp),
                ) {
                    items(filtered, key = { it.id }) { conv ->
                        var menuOpen by remember { mutableStateOf(false) }
                        Box {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .combinedClickable(
                                        onClick = { onOpenChat(conv) },
                                        onLongClick = { menuOpen = true },
                                    )
                                    .padding(horizontal = 16.dp, vertical = 12.dp)
                                    .testTag("chat_item_${conv.id}"),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AvatarBadge(name = conv.title, isAccent = conv.type == "group")
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        if (conv.locked) {
                                            Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.secondary)
                                        }
                                        Text(
                                            conv.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        if (conv.favorite) {
                                            Icon(Icons.Filled.Star, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.secondary)
                                        }
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        conv.lastPreview.ifBlank { if (isArabic) "محادثة مشفّرة جاهزة" else "Encrypted chat ready" },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                        if (conv.pinned) Icon(Icons.Filled.PushPin, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                                        if (conv.muted) Icon(Icons.Outlined.VolumeOff, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                        if (conv.archived) Icon(Icons.Outlined.Archive, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (conv.unreadCount > 0) {
                                        Badge(containerColor = MaterialTheme.colorScheme.secondary) {
                                            Text(conv.unreadCount.toString())
                                        }
                                    }
                                }
                            }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text(if (conv.pinned) (if (isArabic) "إلغاء التثبيت" else "Unpin") else (if (isArabic) "تثبيت" else "Pin")) },
                                    onClick = { menuOpen = false; vm.performConversationAction(conv.id, "pin", JSONObject().put("pinned", !conv.pinned)) },
                                )
                                DropdownMenuItem(
                                    text = { Text(if (conv.muted) (if (isArabic) "إلغاء الكتم" else "Unmute") else (if (isArabic) "كتم الإشعارات" else "Mute")) },
                                    onClick = { menuOpen = false; vm.performConversationAction(conv.id, "mute", JSONObject().put("forever", !conv.muted)) },
                                )
                                DropdownMenuItem(
                                    text = { Text(if (conv.favorite) (if (isArabic) "إزالة من المفضلة" else "Remove Favorite") else (if (isArabic) "إضافة للمفضلة" else "Favorite")) },
                                    onClick = { menuOpen = false; vm.performConversationAction(conv.id, "favorite", JSONObject().put("favorite", !conv.favorite)) },
                                )
                                DropdownMenuItem(
                                    text = { Text(if (conv.archived) (if (isArabic) "إخراج من الأرشيف" else "Unarchive") else (if (isArabic) "أرشفة" else "Archive")) },
                                    onClick = { menuOpen = false; vm.performConversationAction(conv.id, "archive", JSONObject().put("archived", !conv.archived)) },
                                )
                                DropdownMenuItem(
                                    text = { Text(if (conv.locked) (if (isArabic) "فتح المحادثة" else "Unlock Chat") else (if (isArabic) "قفل المحادثة" else "Lock Chat")) },
                                    onClick = { menuOpen = false; vm.performConversationAction(conv.id, "lock", JSONObject().put("locked", !conv.locked)) },
                                )
                            }
                        }
                        HorizontalDivider(modifier = Modifier.padding(start = 76.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    }
                }
            }
        }
    }

    if (showNewGroupDialog) {
        var title by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }
        var adminsOnly by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showNewGroupDialog = false },
            title = { Text(if (isArabic) "إنشاء مجموعة جديدة" else "Create New Group") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text(if (isArabic) "اسم المجموعة" else "Group name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("new_group_title_input"),
                    )
                    OutlinedTextField(
                        value = desc,
                        onValueChange = { desc = it },
                        label = { Text(if (isArabic) "الوصف" else "Description") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(if (isArabic) "الإرسال للمسؤولين فقط" else "Admins only can send", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = adminsOnly, onCheckedChange = { adminsOnly = it })
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (title.isNotBlank()) {
                            vm.createGroup(title.trim(), desc.trim(), adminsOnly)
                            showNewGroupDialog = false
                        }
                    },
                    modifier = Modifier.testTag("new_group_create_button"),
                ) { Text(if (isArabic) "إنشاء" else "Create") }
            },
            dismissButton = {
                OutlinedButton(onClick = { showNewGroupDialog = false }) { Text(if (isArabic) "إلغاء" else "Cancel") }
            },
        )
    }
}
