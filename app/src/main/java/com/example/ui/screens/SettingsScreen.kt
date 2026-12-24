package com.example.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.FamilyRestroom
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.StoredPrefs
import com.example.data.model.BusinessProfile
import com.example.data.model.CatalogProduct
import com.example.data.model.DeviceItem
import com.example.data.model.ParentalState
import com.example.data.model.PrivacyPreferences
import com.example.data.model.QuickReplyItem
import com.example.data.model.ServerConfig
import com.example.ui.DigitalViewModel
import com.example.ui.components.AvatarBadge
import com.example.ui.theme.AppLanguage
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.DigitalMono

private enum class SettingsModal {
    NONE, PROFILE, PRIVACY, SECURITY, DEVICES, BUSINESS, PARENTAL, FLAGS, INTEROP
}

@Composable
fun SettingsScreen(
    vm: DigitalViewModel,
    prefs: StoredPrefs,
    serverConfig: ServerConfig,
    safetyFingerprint: String,
    devices: List<DeviceItem>,
    qrPayload: String?,
    businessProfile: BusinessProfile?,
    catalogItems: List<CatalogProduct>,
    quickReplies: List<QuickReplyItem>,
    privacy: PrivacyPreferences,
    parental: ParentalState,
    isArabic: Boolean,
    onOpenServerConfig: () -> Unit,
    onLoggedOut: () -> Unit,
) {
    var activeModal by remember { mutableStateOf(SettingsModal.NONE) }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        vm.showInfo(
            if (granted) (if (isArabic) "تم تفعيل إذن الإشعارات." else "Notification permission granted.")
            else (if (isArabic) "تم رفض إذن الإشعارات." else "Notification permission denied."),
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Text(
                if (isArabic) "الإعدادات" else "Settings",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        // User Account Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth().clickable { activeModal = SettingsModal.PROFILE }.testTag("settings_profile_card"),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)),
                shape = RoundedCornerShape(18.dp),
            ) {
                Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    AvatarBadge(name = prefs.currentUserName ?: "د", isAccent = true)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(prefs.currentUserName ?: (if (isArabic) "مستخدم ديجيتال" else "Digital User"), style = MaterialTheme.typography.titleMedium)
                        Text(
                            prefs.currentUserEmail ?: (if (isArabic) "اضبط الخادم وسجّل الدخول" else "Configure server & sign in"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(Icons.Outlined.Person, contentDescription = null)
                }
            }
        }

        // Appearance & Language Quick Controls
        item {
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface, tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(if (isArabic) "المظهر" else "Theme", style = MaterialTheme.typography.titleSmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = prefs.themeMode == AppThemeMode.SYSTEM, onClick = { vm.setThemeMode(AppThemeMode.SYSTEM) }, label = { Text(if (isArabic) "النظام" else "System") })
                        FilterChip(selected = prefs.themeMode == AppThemeMode.LIGHT, onClick = { vm.setThemeMode(AppThemeMode.LIGHT) }, label = { Text(if (isArabic) "فاتح" else "Light") })
                        FilterChip(selected = prefs.themeMode == AppThemeMode.DARK, onClick = { vm.setThemeMode(AppThemeMode.DARK) }, label = { Text(if (isArabic) "داكن" else "Dark") })
                    }
                    HorizontalDivider()
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.Language, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(if (isArabic) "اللغة والاتجاه (RTL / LTR)" else "Language & Direction", style = MaterialTheme.typography.titleSmall)
                        }
                        FilterChip(
                            selected = isArabic,
                            onClick = { vm.setLanguage(if (isArabic) AppLanguage.EN else AppLanguage.AR) },
                            label = { Text(if (isArabic) "العربية" else "English") },
                            modifier = Modifier.testTag("settings_language_toggle"),
                        )
                    }
                }
            }
        }

        // Settings Menu Rows
        item {
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface, tonalElevation = 1.dp) {
                Column {
                    SettingsRow(Icons.Outlined.Dns, if (isArabic) "الخادم المستقل (Node.js)" else "Self-hosted Server", prefs.serverBaseUrl, "settings_server_row", onOpenServerConfig)
                    HorizontalDivider()
                    SettingsRow(Icons.Outlined.Flag, if (isArabic) "الميزات المدارة عن بُعد (Feature Flags)" else "Remote Feature Flags", "${serverConfig.flags.size} flags", "settings_flags_row") { activeModal = SettingsModal.FLAGS }
                    HorizontalDivider()
                    SettingsRow(Icons.Outlined.Lock, if (isArabic) "الخصوصية" else "Privacy", if (isArabic) "آخر ظهور، الإيصالات، وضع الحماية الصارمة" else "Last seen, receipts, strict protect", "settings_privacy_row") { activeModal = SettingsModal.PRIVACY }
                    HorizontalDivider()
                    SettingsRow(Icons.Outlined.Security, if (isArabic) "الأمان والتشفير الطرفي E2EE" else "Security & E2EE", if (isArabic) "بصمة المفتاح والتحقق بخطوتين" else "Safety fingerprint & 2-step PIN", "settings_security_row") { activeModal = SettingsModal.SECURITY }
                    HorizontalDivider()
                    SettingsRow(Icons.Outlined.Devices, if (isArabic) "الأجهزة المرتبطة" else "Linked Devices", if (isArabic) "${devices.size} جهاز نشط • ربط عبر QR" else "${devices.size} active • QR link", "settings_devices_row") { activeModal = SettingsModal.DEVICES }
                    HorizontalDivider()
                    SettingsRow(Icons.Outlined.Notifications, if (isArabic) "الإشعارات والأذونات" else "Notifications", if (isArabic) "إخفاء المعاينة وطلب إذن النظام" else "Preview privacy & OS permission", "settings_notif_row") {
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            vm.showInfo(if (isArabic) "إشعارات النظام مفعلة." else "System notifications active.")
                        }
                    }
                    HorizontalDivider()
                    SettingsRow(Icons.Outlined.Storefront, if (isArabic) "أدوات الأعمال والكتالوج" else "Business Tools & Catalog", if (isArabic) "الملف التجاري، المنتجات، الردود السريعة" else "Profile, catalog, quick replies", "settings_business_row") { activeModal = SettingsModal.BUSINESS }
                    HorizontalDivider()
                    SettingsRow(Icons.Outlined.FamilyRestroom, if (isArabic) "الحسابات المدارة عائليًا" else "Parental Controls", if (isArabic) "Parent PIN وتنبيهات بلا نصوص رسائل" else "Parent PIN & metadata-only alerts", "settings_parental_row") { activeModal = SettingsModal.PARENTAL }
                    HorizontalDivider()
                    SettingsRow(Icons.Outlined.SwapHoriz, if (isArabic) "التشغيل البيني الخارجي" else "Interoperability", if (serverConfig.isEnabled("interop_bridge", false)) (if (isArabic) "متاح بموافقة" else "Opt-in available") else (if (isArabic) "معطل عبر Feature Flag" else "Disabled by flag"), "settings_interop_row") { activeModal = SettingsModal.INTEROP }
                    HorizontalDivider()
                    SettingsRow(Icons.Outlined.Storage, if (isArabic) "التخزين والبيانات" else "Storage & Data", if (prefs.autoDownloadWifiOnly) (if (isArabic) "التنزيل التلقائي عبر Wi-Fi فقط" else "Auto-download Wi-Fi only") else (if (isArabic) "كل الشبكات" else "All networks"), "settings_storage_row") {
                        vm.toggleLocalSetting("auto_download_wifi", !prefs.autoDownloadWifiOnly)
                    }
                }
            }
        }

        // Logout button
        item {
            Spacer(Modifier.height(6.dp))
            OutlinedButton(
                onClick = { vm.logout(); onLoggedOut() },
                modifier = Modifier.fillMaxWidth().testTag("settings_logout_button"),
            ) {
                Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (isArabic) "تسجيل الخروج من هذا الجهاز" else "Log out from this device")
            }
            Spacer(Modifier.height(8.dp))
            Text(
                if (isArabic) "ديجيتال الإصدار 1.0.0 — منصة مستقلة بالكامل (لا Firebase / لا Supabase / لا هاتف)."
                else "Digital v1.0.0 — Independent platform (No Firebase / No Supabase / No Phone Auth).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    // Modals for each full settings subsystem
    when (activeModal) {
        SettingsModal.PROFILE -> {
            var name by remember { mutableStateOf(prefs.currentUserName.orEmpty()) }
            var username by remember { mutableStateOf(prefs.currentUserUsername.orEmpty()) }
            var bio by remember { mutableStateOf(prefs.currentUserBio) }
            AlertDialog(
                onDismissRequest = { activeModal = SettingsModal.NONE },
                title = { Text(if (isArabic) "تعديل الملف الشخصي" else "Edit Profile") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(if (isArabic) "الاسم المعروض" else "Display name") })
                        OutlinedTextField(value = username, onValueChange = { username = it }, label = { Text(if (isArabic) "اسم المستخدم" else "Username") })
                        OutlinedTextField(value = bio, onValueChange = { bio = it }, label = { Text(if (isArabic) "النبذة" else "Bio") })
                    }
                },
                confirmButton = { Button(onClick = { vm.saveProfile(name, username, bio); activeModal = SettingsModal.NONE }) { Text(if (isArabic) "حفظ" else "Save") } },
                dismissButton = { OutlinedButton(onClick = { activeModal = SettingsModal.NONE }) { Text(if (isArabic) "إلغاء" else "Cancel") } },
            )
        }
        SettingsModal.PRIVACY -> {
            AlertDialog(
                onDismissRequest = { activeModal = SettingsModal.NONE },
                title = { Text(if (isArabic) "إعدادات الخصوصية" else "Privacy Settings") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ToggleRow(if (isArabic) "إيصالات القراءة" else "Read receipts", privacy.readReceipts) {
                            vm.updatePrivacy(privacy.copy(readReceipts = it))
                        }
                        ToggleRow(if (isArabic) "مؤشر الكتابة والتسجيل" else "Typing indicator", privacy.typingIndicator) {
                            vm.updatePrivacy(privacy.copy(typingIndicator = it))
                        }
                        ToggleRow(if (isArabic) "إسكات المتصلين المجهولين" else "Silence unknown callers", privacy.silenceUnknownCallers) {
                            vm.updatePrivacy(privacy.copy(silenceUnknownCallers = it))
                        }
                        ToggleRow(if (isArabic) "وضع الحماية الصارمة" else "Strict protect mode", privacy.strictProtectMode) {
                            vm.updatePrivacy(privacy.copy(strictProtectMode = it))
                        }
                        ToggleRow(if (isArabic) "إخفاء معاينة الإشعارات" else "Hide notification previews", prefs.hideNotificationPreviews) {
                            vm.toggleLocalSetting("hide_previews", it)
                        }
                    }
                },
                confirmButton = { Button(onClick = { activeModal = SettingsModal.NONE }) { Text(if (isArabic) "تم" else "Done") } },
            )
        }
        SettingsModal.SECURITY -> {
            var pin by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { activeModal = SettingsModal.NONE },
                title = { Text(if (isArabic) "الأمان والتشفير الطرفي" else "Security & E2EE") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(if (isArabic) "بصمة مفتاح جهازك (ECDH P-256):" else "Your device key fingerprint:", style = MaterialTheme.typography.labelMedium)
                        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(10.dp)) {
                            Text(safetyFingerprint.ifBlank { "Keystore active" }, fontFamily = DigitalMono, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
                        }
                        Text(
                            if (isArabic) "المفتاح الخاص لا يغادر جهازك أبدًا. الخادم يحتفظ بالمفتاح العام والمحتوى المشفّر فقط."
                            else "Private key never leaves Android Keystore. The server stores only public keys and ciphertext.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(value = pin, onValueChange = { pin = it }, label = { Text(if (isArabic) "تفعيل تحقق بخطوتين (6 خانات+)" else "Enable 2-step PIN (6+ chars)") })
                        Button(onClick = { if (pin.length >= 6) { vm.enableTwoStep(pin); pin = "" } }) {
                            Text(if (isArabic) "تفعيل الرمز" else "Enable PIN")
                        }
                    }
                },
                confirmButton = { OutlinedButton(onClick = { activeModal = SettingsModal.NONE }) { Text(if (isArabic) "إغلاق" else "Close") } },
            )
        }
        SettingsModal.DEVICES -> {
            AlertDialog(
                onDismissRequest = { activeModal = SettingsModal.NONE },
                title = { Text(if (isArabic) "الأجهزة المرتبطة" else "Linked Devices") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (devices.isEmpty()) {
                            Text(if (isArabic) "لا توجد أجهزة محمّلة بعد." else "No devices loaded yet.")
                        } else {
                            devices.forEach { d ->
                                Text("• ${d.deviceName} (${d.platform})${if (d.isCurrent) " — الحالي" else ""}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        if (!qrPayload.isNullOrBlank()) {
                            Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(10.dp)) {
                                Text(qrPayload, fontFamily = DigitalMono, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(8.dp))
                            }
                        }
                        Button(onClick = { vm.startDeviceLinkQr() }) { Text(if (isArabic) "توليد رمز ربط QR" else "Generate QR Link Code") }
                        OutlinedButton(onClick = { vm.logoutOtherDevices() }) { Text(if (isArabic) "تسجيل الخروج من الأجهزة الأخرى" else "Log out other devices") }
                    }
                },
                confirmButton = { OutlinedButton(onClick = { activeModal = SettingsModal.NONE }) { Text(if (isArabic) "إغلاق" else "Close") } },
            )
        }
        SettingsModal.BUSINESS -> {
            var bizName by remember { mutableStateOf(businessProfile?.name.orEmpty()) }
            var prodName by remember { mutableStateOf("") }
            var prodPrice by remember { mutableStateOf("") }
            var qrKey by remember { mutableStateOf("") }
            var qrText by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { activeModal = SettingsModal.NONE },
                title = { Text(if (isArabic) "أدوات الأعمال والكتالوج" else "Business Tools") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = bizName, onValueChange = { bizName = it }, label = { Text(if (isArabic) "اسم النشاط التجاري" else "Business name") })
                        Button(onClick = { vm.saveBusinessProfile(bizName, "خدمات", "", "أهلًا بك!", "سنعود للرد قريبًا.") }) {
                            Text(if (isArabic) "حفظ الملف التجاري" else "Save Business Profile")
                        }
                        HorizontalDivider()
                        Text(if (isArabic) "الكتالوج (${catalogItems.size}):" else "Catalog (${catalogItems.size}):", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(value = prodName, onValueChange = { prodName = it }, label = { Text(if (isArabic) "منتج" else "Item") }, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = prodPrice, onValueChange = { prodPrice = it }, label = { Text("$") }, modifier = Modifier.width(80.dp))
                        }
                        OutlinedButton(onClick = {
                            if (prodName.isNotBlank()) {
                                vm.addCatalogProduct(prodName, prodPrice.toDoubleOrNull() ?: 0.0, "")
                                prodName = ""; prodPrice = ""
                            }
                        }) { Text(if (isArabic) "إضافة للكتالوج" else "Add Product") }
                        HorizontalDivider()
                        Text(if (isArabic) "الردود السريعة (${quickReplies.size}):" else "Quick Replies (${quickReplies.size}):", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(value = qrKey, onValueChange = { qrKey = it }, label = { Text("/hi") }, modifier = Modifier.width(84.dp))
                            OutlinedTextField(value = qrText, onValueChange = { qrText = it }, label = { Text(if (isArabic) "النص" else "Reply") }, modifier = Modifier.weight(1f))
                        }
                        OutlinedButton(onClick = {
                            if (qrKey.isNotBlank() && qrText.isNotBlank()) {
                                vm.addQuickReply(qrKey, qrText)
                                qrKey = ""; qrText = ""
                            }
                        }) { Text(if (isArabic) "إضافة رد سريع" else "Add Quick Reply") }
                    }
                },
                confirmButton = { OutlinedButton(onClick = { activeModal = SettingsModal.NONE }) { Text(if (isArabic) "إغلاق" else "Close") } },
            )
        }
        SettingsModal.PARENTAL -> {
            var parentPin by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { activeModal = SettingsModal.NONE },
                title = { Text(if (isArabic) "الرقابة الأبوية والحسابات المدارة" else "Parental Controls") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            if (isArabic) "إدارة قيود التواصل والأمان فقط دون قراءة نصوص المحادثات الخاصة للطفل."
                            else "Manage safety controls without reading private message text.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(value = parentPin, onValueChange = { parentPin = it }, label = { Text("Parent PIN") })
                        ToggleRow(if (isArabic) "السماح برسائل الغرباء" else "Allow stranger messages", parental.allowStrangerMessages) {
                            vm.saveParentalControls(parentPin.takeIf { p -> p.length >= 4 }, parental.copy(allowStrangerMessages = it))
                        }
                        ToggleRow(if (isArabic) "السماح باكتشاف القنوات" else "Allow channel discovery", parental.allowChannelsDiscovery) {
                            vm.saveParentalControls(parentPin.takeIf { p -> p.length >= 4 }, parental.copy(allowChannelsDiscovery = it))
                        }
                        ToggleRow(if (isArabic) "السماح بالمساعد الذكي الاختياري" else "Allow optional AI", parental.allowAiAssistant) {
                            vm.saveParentalControls(parentPin.takeIf { p -> p.length >= 4 }, parental.copy(allowAiAssistant = it))
                        }
                    }
                },
                confirmButton = { OutlinedButton(onClick = { activeModal = SettingsModal.NONE }) { Text(if (isArabic) "إغلاق" else "Close") } },
            )
        }
        SettingsModal.FLAGS -> {
            AlertDialog(
                onDismissRequest = { activeModal = SettingsModal.NONE },
                title = { Text(if (isArabic) "Feature Flags القادمة من الخادم" else "Remote Feature Flags") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (serverConfig.flags.isEmpty()) {
                            Text(if (isArabic) "اتصل بخادم Node.js لجلب الحالة المباشرة للميزات." else "Connect to Node.js server to fetch live flags.")
                        } else {
                            serverConfig.flags.values.take(12).forEach { f ->
                                Text("${if (f.enabled) "✓" else "○"} ${f.key}", fontFamily = DigitalMono, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                },
                confirmButton = { OutlinedButton(onClick = { activeModal = SettingsModal.NONE }) { Text(if (isArabic) "إغلاق" else "Close") } },
            )
        }
        SettingsModal.INTEROP -> {
            AlertDialog(
                onDismissRequest = { activeModal = SettingsModal.NONE },
                title = { Text(if (isArabic) "التشغيل البيني الخارجي" else "External Interoperability") },
                text = {
                    Text(
                        if (isArabic) "هذه ميزة اختيارية ومتدرجة إقليميًا وتُفعّل فقط بموافقة صريحة عبر Feature Flag في لوحة إدارة الخادم، مع توضيح فرق الخصوصية بين المحادثة الأصلية والبينية."
                        else "This optional regional capability is gated behind a server Feature Flag and requires explicit user consent.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                },
                confirmButton = { OutlinedButton(onClick = { activeModal = SettingsModal.NONE }) { Text(if (isArabic) "حسنًا" else "OK") } },
            )
        }
        SettingsModal.NONE -> Unit
    }
}

@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    testTag: String,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(title, style = MaterialTheme.typography.titleSmall) },
        supportingContent = { Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) },
        leadingContent = { Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        modifier = Modifier.clickable(onClick = onClick).testTag(testTag),
    )
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
