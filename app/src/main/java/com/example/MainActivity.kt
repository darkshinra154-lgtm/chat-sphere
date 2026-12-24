package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Update
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Chat
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.model.UiNotice
import com.example.ui.DigitalViewModel
import com.example.ui.components.ServerConfigDialog
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.CallsScreen
import com.example.ui.screens.ChatDetailScreen
import com.example.ui.screens.ChatsScreen
import com.example.ui.screens.CommunitiesEventsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.UpdatesScreen
import com.example.ui.theme.AppLanguage
import com.example.ui.theme.DigitalTheme

private enum class MainTab(
    val ar: String,
    val en: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
    val tag: String,
) {
    CHATS("المحادثات", "Chats", Icons.Outlined.Chat, Icons.Filled.Chat, "tab_chats"),
    CALLS("المكالمات", "Calls", Icons.Outlined.Call, Icons.Filled.Call, "tab_calls"),
    UPDATES("التحديثات", "Updates", Icons.Outlined.Update, Icons.Filled.Update, "tab_updates"),
    COMMUNITIES("المجتمعات", "Communities", Icons.Outlined.Groups, Icons.Filled.Groups, "tab_communities"),
    SETTINGS("الإعدادات", "Settings", Icons.Outlined.Settings, Icons.Filled.Settings, "tab_settings"),
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as DigitalApplication
        setContent {
            val vm: DigitalViewModel = viewModel(factory = DigitalViewModel.Factory(app.repository))
            DigitalAppRoot(vm)
        }
    }
}

@Composable
private fun DigitalAppRoot(vm: DigitalViewModel) {
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val serverConfig by vm.serverConfig.collectAsStateWithLifecycle()
    val reachable by vm.serverReachable.collectAsStateWithLifecycle()
    val wsConnected by vm.wsConnected.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    val conversations by vm.conversations.collectAsStateWithLifecycle()
    val activeConv by vm.activeConversation.collectAsStateWithLifecycle()
    val messages by vm.messages.collectAsStateWithLifecycle()
    val draft by vm.activeDraft.collectAsStateWithLifecycle()
    val statuses by vm.statuses.collectAsStateWithLifecycle()
    val channels by vm.channels.collectAsStateWithLifecycle()
    val communities by vm.communities.collectAsStateWithLifecycle()
    val events by vm.events.collectAsStateWithLifecycle()
    val calls by vm.calls.collectAsStateWithLifecycle()
    val lastGuestUrl by vm.lastCreatedCallGuestUrl.collectAsStateWithLifecycle()
    val devices by vm.devices.collectAsStateWithLifecycle()
    val qrPayload by vm.deviceQrPayload.collectAsStateWithLifecycle()
    val businessProfile by vm.businessProfile.collectAsStateWithLifecycle()
    val catalogItems by vm.catalogItems.collectAsStateWithLifecycle()
    val quickReplies by vm.quickReplies.collectAsStateWithLifecycle()
    val privacy by vm.privacy.collectAsStateWithLifecycle()
    val parental by vm.parentalState.collectAsStateWithLifecycle()
    val safetyFingerprint by vm.safetyFingerprint.collectAsStateWithLifecycle()

    val isArabic = prefs.language == AppLanguage.AR
    val isAuthenticated = !prefs.accessToken.isNullOrBlank()
    var currentTab by remember { mutableStateOf(MainTab.CHATS) }
    var showServerDialog by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(notice) {
        val current = notice ?: return@LaunchedEffect
        val text = when (current) {
            is UiNotice.Info -> current.message
            is UiNotice.Success -> current.message
            is UiNotice.Error -> if (current.requestId != null) "${current.message} (#${current.requestId})" else current.message
        }
        snackbarHostState.showSnackbar(text)
        vm.clearNotice()
    }

    DigitalTheme(themeMode = prefs.themeMode, language = prefs.language) {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
        ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                if (!isAuthenticated) {
                    AuthScreen(
                        vm = vm,
                        serverUrl = prefs.serverBaseUrl,
                        reachable = reachable,
                        wsConnected = wsConnected,
                        serverConfig = serverConfig,
                        isArabic = isArabic,
                        busy = busy,
                        onOpenServerConfig = { showServerDialog = true },
                        onAuthenticated = { currentTab = MainTab.CHATS },
                    )
                } else {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val isExpanded = maxWidth >= 700.dp
                        val currentActiveConv = activeConv
                        if (currentActiveConv != null && !isExpanded) {
                            ChatDetailScreen(
                                vm = vm,
                                conversation = currentActiveConv,
                                messages = messages,
                                draft = draft,
                                currentUserId = prefs.currentUserId,
                                isArabic = isArabic,
                                onBack = { vm.closeConversation() },
                            )
                        } else if (isExpanded) {
                            Row(modifier = Modifier.fillMaxSize()) {
                                NavigationRail {
                                    MainTab.entries.forEach { tab ->
                                        NavigationRailItem(
                                            selected = currentTab == tab,
                                            onClick = { currentTab = tab },
                                            icon = { Icon(if (currentTab == tab) tab.selectedIcon else tab.icon, contentDescription = null) },
                                            label = { Text(if (isArabic) tab.ar else tab.en) },
                                            modifier = Modifier.testTag(tab.tag),
                                        )
                                    }
                                }
                                Box(modifier = Modifier.weight(0.45f)) {
                                    TabContent(
                                        tab = currentTab, vm = vm, prefs = prefs, serverConfig = serverConfig,
                                        reachable = reachable, wsConnected = wsConnected, isArabic = isArabic,
                                        conversations = conversations, statuses = statuses, channels = channels,
                                        communities = communities, events = events, calls = calls,
                                        lastGuestUrl = lastGuestUrl, devices = devices, qrPayload = qrPayload,
                                        businessProfile = businessProfile, catalogItems = catalogItems,
                                        quickReplies = quickReplies, privacy = privacy, parental = parental,
                                        safetyFingerprint = safetyFingerprint,
                                        onOpenServerConfig = { showServerDialog = true },
                                        onOpenChat = { vm.openConversation(it) },
                                    )
                                }
                                if (currentActiveConv != null && currentTab == MainTab.CHATS) {
                                    Box(modifier = Modifier.weight(0.55f)) {
                                        ChatDetailScreen(
                                            vm = vm,
                                            conversation = currentActiveConv,
                                            messages = messages,
                                            draft = draft,
                                            currentUserId = prefs.currentUserId,
                                            isArabic = isArabic,
                                            onBack = { vm.closeConversation() },
                                        )
                                    }
                                }
                            }
                        } else {
                            Scaffold(
                                bottomBar = {
                                    NavigationBar {
                                        MainTab.entries.forEach { tab ->
                                            NavigationBarItem(
                                                selected = currentTab == tab,
                                                onClick = { currentTab = tab },
                                                icon = { Icon(if (currentTab == tab) tab.selectedIcon else tab.icon, contentDescription = null) },
                                                label = { Text(if (isArabic) tab.ar else tab.en) },
                                                modifier = Modifier.testTag(tab.tag),
                                            )
                                        }
                                    }
                                },
                            ) { navPadding ->
                                Box(modifier = Modifier.fillMaxSize().padding(navPadding)) {
                                    TabContent(
                                        tab = currentTab, vm = vm, prefs = prefs, serverConfig = serverConfig,
                                        reachable = reachable, wsConnected = wsConnected, isArabic = isArabic,
                                        conversations = conversations, statuses = statuses, channels = channels,
                                        communities = communities, events = events, calls = calls,
                                        lastGuestUrl = lastGuestUrl, devices = devices, qrPayload = qrPayload,
                                        businessProfile = businessProfile, catalogItems = catalogItems,
                                        quickReplies = quickReplies, privacy = privacy, parental = parental,
                                        safetyFingerprint = safetyFingerprint,
                                        onOpenServerConfig = { showServerDialog = true },
                                        onOpenChat = { vm.openConversation(it) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showServerDialog) {
            ServerConfigDialog(
                currentUrl = prefs.serverBaseUrl,
                isArabic = isArabic,
                onDismiss = { showServerDialog = false },
                onSave = { vm.updateServerUrl(it) },
            )
        }
    }
}

@Composable
private fun TabContent(
    tab: MainTab,
    vm: DigitalViewModel,
    prefs: com.example.data.local.StoredPrefs,
    serverConfig: com.example.data.model.ServerConfig,
    reachable: Boolean?,
    wsConnected: Boolean,
    isArabic: Boolean,
    conversations: List<com.example.data.model.ConversationItem>,
    statuses: List<com.example.data.model.StatusItem>,
    channels: List<com.example.data.model.ChannelItem>,
    communities: List<com.example.data.model.CommunityItem>,
    events: List<com.example.data.model.EventItem>,
    calls: List<com.example.data.model.CallItem>,
    lastGuestUrl: String?,
    devices: List<com.example.data.model.DeviceItem>,
    qrPayload: String?,
    businessProfile: com.example.data.model.BusinessProfile?,
    catalogItems: List<com.example.data.model.CatalogProduct>,
    quickReplies: List<com.example.data.model.QuickReplyItem>,
    privacy: com.example.data.model.PrivacyPreferences,
    parental: com.example.data.model.ParentalState,
    safetyFingerprint: String,
    onOpenServerConfig: () -> Unit,
    onOpenChat: (com.example.data.model.ConversationItem) -> Unit,
) {
    when (tab) {
        MainTab.CHATS -> ChatsScreen(vm, conversations, prefs.serverBaseUrl, reachable, wsConnected, isArabic, onOpenServerConfig, onOpenChat)
        MainTab.CALLS -> CallsScreen(vm, calls, lastGuestUrl, serverConfig, isArabic)
        MainTab.UPDATES -> UpdatesScreen(vm, statuses, channels, serverConfig, isArabic)
        MainTab.COMMUNITIES -> CommunitiesEventsScreen(vm, communities, events, serverConfig, isArabic)
        MainTab.SETTINGS -> SettingsScreen(
            vm = vm, prefs = prefs, serverConfig = serverConfig, safetyFingerprint = safetyFingerprint,
            devices = devices, qrPayload = qrPayload, businessProfile = businessProfile,
            catalogItems = catalogItems, quickReplies = quickReplies, privacy = privacy,
            parental = parental, isArabic = isArabic, onOpenServerConfig = onOpenServerConfig,
            onLoggedOut = {},
        )
    }
}
