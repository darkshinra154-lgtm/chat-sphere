package com.example.ui.screens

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Groups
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
import com.example.data.model.CommunityItem
import com.example.data.model.EventItem
import com.example.data.model.ServerConfig
import com.example.ui.DigitalViewModel
import com.example.ui.components.AvatarBadge

@Composable
fun CommunitiesEventsScreen(
    vm: DigitalViewModel,
    communities: List<CommunityItem>,
    events: List<EventItem>,
    serverConfig: ServerConfig,
    isArabic: Boolean,
) {
    var showNewCommunity by remember { mutableStateOf(false) }
    var showNewEvent by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text(
                if (isArabic) "المجتمعات والأحداث" else "Communities & Events",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        if (serverConfig.isEnabled("communities_module")) {
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isArabic) "المجتمعات" else "Communities", style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(onClick = { showNewCommunity = true }, modifier = Modifier.testTag("communities_new_button")) {
                        Icon(Icons.Outlined.Groups, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text(if (isArabic) "مجتمع جديد" else "New")
                    }
                }
            }

            if (communities.isEmpty()) {
                item {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            if (isArabic) "اجمع المجموعات المترابطة تحت مجتمع واحد مع قناة إعلانات مركزية."
                            else "Group related chats inside one community with central announcements.",
                            modifier = Modifier.padding(14.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                items(communities, key = { it.id }) { com ->
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Row(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            AvatarBadge(name = com.name)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(com.name, style = MaterialTheme.typography.titleSmall)
                                Text(com.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    if (isArabic) "${com.memberCount} عضو • ${com.groupCount} مجموعة فرعية"
                                    else "${com.memberCount} members • ${com.groupCount} sub-groups",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (serverConfig.isEnabled("events_module")) {
            item {
                Spacer(Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isArabic) "مركز الأحداث وRSVP" else "Events & RSVP", style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(onClick = { showNewEvent = true }, modifier = Modifier.testTag("events_new_button")) {
                        Icon(Icons.Outlined.Event, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text(if (isArabic) "إنشاء حدث" else "New Event")
                    }
                }
            }

            if (events.isEmpty()) {
                item {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            if (isArabic) "لا توجد أحداث قادمة. أنشئ حدثًا حضوريًا أو افتراضيًا مع تأكيد الحضور وتذكيرات."
                            else "No upcoming events. Create an in-person or virtual event with RSVP.",
                            modifier = Modifier.padding(14.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                items(events, key = { it.id }) { ev ->
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(ev.title, style = MaterialTheme.typography.titleMedium)
                            if (ev.description.isNotBlank()) Text(ev.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                "${ev.startsAtUtc} • ${if (ev.mode == "virtual") (if (isArabic) "افتراضي" else "Virtual") else (if (isArabic) "حضوري" else "In-person")}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(
                                    "going" to (if (isArabic) "سأحضر (${ev.goingCount})" else "Going (${ev.goingCount})"),
                                    "maybe" to (if (isArabic) "ربما (${ev.maybeCount})" else "Maybe (${ev.maybeCount})"),
                                    "not_going" to (if (isArabic) "لن أحضر" else "Can't"),
                                ).forEach { (resp, lbl) ->
                                    FilterChip(
                                        selected = ev.myRsvp == resp,
                                        onClick = { vm.submitRsvp(ev.id, resp) },
                                        label = { Text(lbl) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewCommunity) {
        var name by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewCommunity = false },
            title = { Text(if (isArabic) "إنشاء مجتمع جديد" else "Create Community") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(if (isArabic) "اسم المجتمع" else "Name") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text(if (isArabic) "الوصف" else "Description") }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (name.isNotBlank()) {
                        vm.createCommunity(name.trim(), desc.trim())
                        showNewCommunity = false
                    }
                }) { Text(if (isArabic) "إنشاء" else "Create") }
            },
            dismissButton = { OutlinedButton(onClick = { showNewCommunity = false }) { Text(if (isArabic) "إلغاء" else "Cancel") } },
        )
    }

    if (showNewEvent) {
        var title by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }
        var dateUtc by remember { mutableStateOf("2027-01-15T18:00:00Z") }
        var location by remember { mutableStateOf("") }
        var mode by remember { mutableStateOf("virtual") }
        AlertDialog(
            onDismissRequest = { showNewEvent = false },
            title = { Text(if (isArabic) "إنشاء حدث جديد" else "Create Event") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text(if (isArabic) "العنوان" else "Title") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text(if (isArabic) "الوصف" else "Description") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = dateUtc, onValueChange = { dateUtc = it }, label = { Text("UTC (ISO)") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = location, onValueChange = { location = it }, label = { Text(if (isArabic) "المكان أو الرابط" else "Location or URL") }, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = mode == "virtual", onClick = { mode = "virtual" }, label = { Text(if (isArabic) "افتراضي" else "Virtual") })
                        FilterChip(selected = mode == "in_person", onClick = { mode = "in_person" }, label = { Text(if (isArabic) "حضوري" else "In-person") })
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (title.isNotBlank()) {
                        vm.createEvent(title.trim(), desc.trim(), dateUtc.trim(), mode, location.trim())
                        showNewEvent = false
                    }
                }) { Text(if (isArabic) "نشر الحدث" else "Publish") }
            },
            dismissButton = { OutlinedButton(onClick = { showNewEvent = false }) { Text(if (isArabic) "إلغاء" else "Cancel") } },
        )
    }
}
