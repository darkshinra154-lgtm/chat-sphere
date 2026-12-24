package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.crypto.E2eeEngine
import com.example.data.local.StoredPrefs
import com.example.data.model.BusinessProfile
import com.example.data.model.CallItem
import com.example.data.model.CatalogProduct
import com.example.data.model.ChannelItem
import com.example.data.model.CommunityItem
import com.example.data.model.ConversationItem
import com.example.data.model.DeviceItem
import com.example.data.model.EventItem
import com.example.data.model.MessageItem
import com.example.data.model.ParentalState
import com.example.data.model.PrivacyPreferences
import com.example.data.model.QuickReplyItem
import com.example.data.model.ServerConfig
import com.example.data.model.StatusItem
import com.example.data.model.UiNotice
import com.example.data.repository.DigitalRepository
import com.example.ui.theme.AppLanguage
import com.example.ui.theme.AppThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

class DigitalViewModel(private val repo: DigitalRepository) : ViewModel() {

    val prefs: StateFlow<StoredPrefs> = repo.prefsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = StoredPrefs(),
    )

    val serverConfig: StateFlow<ServerConfig> = repo.serverConfig
    val serverReachable: StateFlow<Boolean?> = repo.serverReachable
    val wsConnected: StateFlow<Boolean> = repo.wsConnected

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _notice = MutableStateFlow<UiNotice?>(null)
    val notice: StateFlow<UiNotice?> = _notice.asStateFlow()

    private val _conversations = MutableStateFlow<List<ConversationItem>>(emptyList())
    val conversations: StateFlow<List<ConversationItem>> = _conversations.asStateFlow()

    private val _activeConversation = MutableStateFlow<ConversationItem?>(null)
    val activeConversation: StateFlow<ConversationItem?> = _activeConversation.asStateFlow()

    private val _messages = MutableStateFlow<List<MessageItem>>(emptyList())
    val messages: StateFlow<List<MessageItem>> = _messages.asStateFlow()

    private val _activeDraft = MutableStateFlow("")
    val activeDraft: StateFlow<String> = _activeDraft.asStateFlow()

    private val _statuses = MutableStateFlow<List<StatusItem>>(emptyList())
    val statuses: StateFlow<List<StatusItem>> = _statuses.asStateFlow()

    private val _channels = MutableStateFlow<List<ChannelItem>>(emptyList())
    val channels: StateFlow<List<ChannelItem>> = _channels.asStateFlow()

    private val _communities = MutableStateFlow<List<CommunityItem>>(emptyList())
    val communities: StateFlow<List<CommunityItem>> = _communities.asStateFlow()

    private val _events = MutableStateFlow<List<EventItem>>(emptyList())
    val events: StateFlow<List<EventItem>> = _events.asStateFlow()

    private val _calls = MutableStateFlow<List<CallItem>>(emptyList())
    val calls: StateFlow<List<CallItem>> = _calls.asStateFlow()

    private val _lastCreatedCallGuestUrl = MutableStateFlow<String?>(null)
    val lastCreatedCallGuestUrl: StateFlow<String?> = _lastCreatedCallGuestUrl.asStateFlow()

    private val _devices = MutableStateFlow<List<DeviceItem>>(emptyList())
    val devices: StateFlow<List<DeviceItem>> = _devices.asStateFlow()

    private val _deviceQrPayload = MutableStateFlow<String?>(null)
    val deviceQrPayload: StateFlow<String?> = _deviceQrPayload.asStateFlow()

    private val _businessProfile = MutableStateFlow<BusinessProfile?>(null)
    val businessProfile: StateFlow<BusinessProfile?> = _businessProfile.asStateFlow()

    private val _catalogItems = MutableStateFlow<List<CatalogProduct>>(emptyList())
    val catalogItems: StateFlow<List<CatalogProduct>> = _catalogItems.asStateFlow()

    private val _quickReplies = MutableStateFlow<List<QuickReplyItem>>(emptyList())
    val quickReplies: StateFlow<List<QuickReplyItem>> = _quickReplies.asStateFlow()

    private val _privacy = MutableStateFlow(PrivacyPreferences())
    val privacy: StateFlow<PrivacyPreferences> = _privacy.asStateFlow()

    private val _parentalState = MutableStateFlow(ParentalState())
    val parentalState: StateFlow<ParentalState> = _parentalState.asStateFlow()

    private val _safetyFingerprint = MutableStateFlow("")
    val safetyFingerprint: StateFlow<String> = _safetyFingerprint.asStateFlow()

    init {
        viewModelScope.launch {
            runCatching {
                val fp = withContext(Dispatchers.Default) {
                    val pub = E2eeEngine.getLocalPublicKeyBase64()
                    E2eeEngine.computeSafetyFingerprint(pub)
                }
                _safetyFingerprint.value = fp
            }
            runCatching {
                checkServerConfig()
                val p = repo.currentPrefs()
                if (!p.accessToken.isNullOrBlank()) {
                    syncAllData()
                    connectWs()
                }
            }
        }
    }

    fun clearNotice() {
        _notice.value = null
    }

    fun showInfo(msg: String) {
        _notice.value = UiNotice.Info(msg)
    }

    fun checkServerConfig() {
        viewModelScope.launch {
            val res = repo.fetchServerConfig()
            if (!res.ok) {
                _notice.value = UiNotice.Error(res.errorMessage ?: "تعذر الوصول للخادم", res.requestId)
            }
        }
    }

    fun updateServerUrl(url: String) {
        viewModelScope.launch {
            repo.setServerUrl(url)
            val res = repo.fetchServerConfig()
            if (res.ok) {
                _notice.value = UiNotice.Success("تم الاتصال بالخادم بنجاح")
            } else {
                _notice.value = UiNotice.Error(res.errorMessage ?: "الخادم غير متاح على هذا العنوان")
            }
        }
    }

    fun setLanguage(lang: AppLanguage) {
        viewModelScope.launch { repo.setLanguage(lang) }
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch { repo.setThemeMode(mode) }
    }

    fun toggleLocalSetting(key: String, value: Boolean) {
        viewModelScope.launch { repo.updateLocalSetting(key, value) }
    }

    // ===== Auth Flows (Email/Password + Brevo OTP + Google OAuth, NO Phone Auth!) =====
    fun registerWithEmail(name: String, email: String, password: String, username: String?, onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            _busy.value = true
            val res = repo.registerWithEmail(name, email, password, username)
            _busy.value = false
            if (res.ok) {
                val msg = res.json.optString("emailMessage", "تحقق من بريدك الإلكتروني")
                _notice.value = UiNotice.Info(msg)
                onResult(true, msg)
            } else {
                val msg = res.errorMessage ?: "تعذر إنشاء الحساب"
                _notice.value = UiNotice.Error(msg, res.requestId)
                onResult(false, msg)
            }
        }
    }

    fun verifyEmailOtp(email: String, otp: String, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _busy.value = true
            val res = repo.verifyEmailOtp(email, otp)
            _busy.value = false
            if (res.ok) {
                repo.publishLocalPublicKey()
                syncAllData()
                connectWs()
                _notice.value = UiNotice.Success("تم تفعيل الحساب وتسجيل الدخول")
                onSuccess()
            } else {
                _notice.value = UiNotice.Error(res.errorMessage ?: "رمز التحقق غير صحيح", res.requestId)
            }
        }
    }

    fun loginWithEmail(email: String, password: String, twoStepPin: String? = null, onNeedsTwoStep: () -> Unit = {}, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _busy.value = true
            val res = repo.loginWithEmail(email, password, twoStepPin)
            _busy.value = false
            if (res.ok && res.json.optString("status") == "two_step_required") {
                onNeedsTwoStep()
                _notice.value = UiNotice.Info("أدخل رمز التحقق بخطوتين")
            } else if (res.ok) {
                repo.publishLocalPublicKey()
                syncAllData()
                connectWs()
                _notice.value = UiNotice.Success("مرحبًا بعودتك إلى ديجيتال")
                onSuccess()
            } else {
                _notice.value = UiNotice.Error(res.errorMessage ?: "بيانات الدخول غير صحيحة", res.requestId)
            }
        }
    }

    fun loginWithGoogleIdToken(idToken: String, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _busy.value = true
            val res = repo.loginWithGoogleIdToken(idToken)
            _busy.value = false
            if (res.ok) {
                repo.publishLocalPublicKey()
                syncAllData()
                connectWs()
                _notice.value = UiNotice.Success("تم الدخول بحساب Google")
                onSuccess()
            } else {
                _notice.value = UiNotice.Error(res.errorMessage ?: "تعذر التحقق من حساب Google", res.requestId)
            }
        }
    }

    fun requestPasswordReset(email: String, onDone: (String) -> Unit) {
        viewModelScope.launch {
            _busy.value = true
            val res = repo.requestPasswordReset(email)
            _busy.value = false
            val msg = if (res.ok) res.json.optString("message", "تم إرسال الرمز") else (res.errorMessage ?: "تعذر الإرسال")
            _notice.value = if (res.ok) UiNotice.Info(msg) else UiNotice.Error(msg, res.requestId)
            onDone(msg)
        }
    }

    fun resetPassword(email: String, otp: String, newPassword: String, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            _busy.value = true
            val res = repo.confirmPasswordReset(email, otp, newPassword)
            _busy.value = false
            if (res.ok) {
                _notice.value = UiNotice.Success("تم تحديث كلمة المرور بنجاح")
                onDone(true)
            } else {
                _notice.value = UiNotice.Error(res.errorMessage ?: "تعذر إعادة التعيين", res.requestId)
                onDone(false)
            }
        }
    }

    fun logout() {
        viewModelScope.launch {
            repo.logout()
            _conversations.value = emptyList()
            _messages.value = emptyList()
            _activeConversation.value = null
            _notice.value = UiNotice.Info("تم تسجيل الخروج")
        }
    }

    // ===== Sync & Realtime =====
    fun syncAllData() {
        viewModelScope.launch {
            _busy.value = true
            repo.flushOutboxQueue()
            val (convs, _) = repo.fetchConversations()
            _conversations.value = convs
            _statuses.value = repo.fetchStatuses()
            _channels.value = repo.fetchChannels()
            _communities.value = repo.fetchCommunities()
            _events.value = repo.fetchEvents()
            _calls.value = repo.fetchCalls()
            val (devs, _) = repo.fetchDevices()
            _devices.value = devs
            val (biz, cat, qr) = repo.fetchBusiness()
            _businessProfile.value = biz
            _catalogItems.value = cat
            _quickReplies.value = qr
            _busy.value = false
        }
    }

    private fun connectWs() {
        viewModelScope.launch {
            repo.connectRealtime { event, payload ->
                when (event) {
                    "message:new", "message:edited", "message:deleted", "message:reaction_updated", "message:pinned" -> {
                        val cid = payload.optString("conversationId")
                            .ifBlank { payload.optJSONObject("message")?.optString("conversationId").orEmpty() }
                        viewModelScope.launch {
                            val (convs, _) = repo.fetchConversations()
                            _conversations.value = convs
                            if (cid.isNotBlank() && _activeConversation.value?.id == cid) {
                                val (msgs, _) = repo.fetchMessages(cid)
                                _messages.value = msgs
                            }
                        }
                    }
                    "device:revoked" -> {
                        viewModelScope.launch {
                            repo.logout()
                            _notice.value = UiNotice.Error("تم تسجيل الخروج لأن هذا الجهاز أُبطل من جهاز آخر.")
                        }
                    }
                }
            }
        }
    }

    // ===== Conversations & Messaging =====
    fun openConversation(conv: ConversationItem) {
        _activeConversation.value = conv
        viewModelScope.launch {
            _activeDraft.value = repo.loadDraft(conv.id)
            val (msgs, res) = repo.fetchMessages(conv.id)
            if (res.ok) _messages.value = msgs
            else _notice.value = UiNotice.Error(res.errorMessage ?: "تعذر تحميل الرسائل")
        }
    }

    fun closeConversation() {
        _activeConversation.value = null
        _messages.value = emptyList()
    }

    fun updateDraft(text: String) {
        _activeDraft.value = text
        val convId = _activeConversation.value?.id ?: return
        viewModelScope.launch { repo.saveDraft(convId, text) }
    }

    fun startNotesSpace() {
        viewModelScope.launch {
            val res = repo.createDirectOrNotesChat(null)
            if (res.ok) {
                val (convs, _) = repo.fetchConversations()
                _conversations.value = convs
                val id = res.json.optJSONObject("conversation")?.optString("id")
                convs.firstOrNull { it.id == id }?.let { openConversation(it) }
            } else {
                _notice.value = UiNotice.Error(res.errorMessage ?: "يلزم تسجيل الدخول والاتصال بالخادم أولًا")
            }
        }
    }

    fun sendTextMessage(text: String, replyToId: String? = null, viewOnce: Boolean = false) {
        val conv = _activeConversation.value ?: return
        if (text.isBlank()) return
        viewModelScope.launch {
            val res = repo.sendMessage(conv.id, text.trim(), "text", replyToId, viewOnce)
            if (res.ok) {
                _activeDraft.value = ""
                val (msgs, _) = repo.fetchMessages(conv.id)
                _messages.value = msgs
                val (convs, _) = repo.fetchConversations()
                _conversations.value = convs
            } else if (res.status == 0) {
                _activeDraft.value = ""
                _notice.value = UiNotice.Info("لا يوجد اتصال بالخادم؛ حُفظت الرسالة في طابور الإرسال دون تكرار.")
            } else {
                _notice.value = UiNotice.Error(res.errorMessage ?: "تعذر إرسال الرسالة", res.requestId)
            }
        }
    }

    fun performConversationAction(convId: String, action: String, body: JSONObject) {
        viewModelScope.launch {
            val res = repo.updateConversationAction(convId, action, body)
            if (res.ok) {
                val (convs, _) = repo.fetchConversations()
                _conversations.value = convs
            } else {
                _notice.value = UiNotice.Error(res.errorMessage ?: "فشل تحديث المحادثة")
            }
        }
    }

    fun reactToMessage(messageId: String, emoji: String) {
        val convId = _activeConversation.value?.id ?: return
        viewModelScope.launch {
            repo.mutateMessage(messageId, convId, "reactions", JSONObject().put("reactionCode", emoji))
            val (msgs, _) = repo.fetchMessages(convId)
            _messages.value = msgs
        }
    }

    fun togglePinMessage(messageId: String, currentlyPinned: Boolean) {
        val convId = _activeConversation.value?.id ?: return
        viewModelScope.launch {
            val res = repo.mutateMessage(messageId, convId, "pin", JSONObject().put("unpin", currentlyPinned))
            if (!res.ok) _notice.value = UiNotice.Error(res.errorMessage ?: "تعذر تثبيت الرسالة")
            val (msgs, _) = repo.fetchMessages(convId)
            _messages.value = msgs
        }
    }

    fun toggleStarMessage(messageId: String, currentlyStarred: Boolean) {
        val convId = _activeConversation.value?.id ?: return
        viewModelScope.launch {
            repo.mutateMessage(messageId, convId, "star", JSONObject().put("unstar", currentlyStarred))
            val (msgs, _) = repo.fetchMessages(convId)
            _messages.value = msgs
        }
    }

    fun deleteMessage(messageId: String, forEveryone: Boolean) {
        val convId = _activeConversation.value?.id ?: return
        viewModelScope.launch {
            val res = repo.mutateMessage(messageId, convId, if (forEveryone) "delete_everyone" else "delete_me")
            if (res.ok) {
                val (msgs, _) = repo.fetchMessages(convId)
                _messages.value = msgs
            } else {
                _notice.value = UiNotice.Error(res.errorMessage ?: "تعذر الحذف")
            }
        }
    }

    fun createGroup(title: String, desc: String, adminsOnly: Boolean) {
        viewModelScope.launch {
            val res = repo.createGroup(title, desc, adminsOnly)
            if (res.ok) {
                val (convs, _) = repo.fetchConversations()
                _conversations.value = convs
                _notice.value = UiNotice.Success("تم إنشاء المجموعة")
            } else {
                _notice.value = UiNotice.Error(res.errorMessage ?: "تعذر إنشاء المجموعة")
            }
        }
    }

    // ===== Status / Channels / Communities / Events / Calls =====
    fun postStatus(text: String, audienceType: String, bgHex: String) {
        viewModelScope.launch {
            val res = repo.postStatus(text, audienceType, bgHex)
            if (res.ok) {
                _statuses.value = repo.fetchStatuses()
                _notice.value = UiNotice.Success("تم نشر الحالة لمدة 24 ساعة")
            } else {
                _notice.value = UiNotice.Error(res.errorMessage ?: "تعذر نشر الحالة")
            }
        }
    }

    fun createChannel(name: String, category: String, description: String) {
        viewModelScope.launch {
            val res = repo.createChannel(name, category, description)
            if (res.ok) {
                _channels.value = repo.fetchChannels()
                _notice.value = UiNotice.Success("تم إنشاء القناة")
            } else {
                _notice.value = UiNotice.Error(res.errorMessage ?: "تعذر إنشاء القناة")
            }
        }
    }

    fun toggleFollowChannel(channelId: String, follow: Boolean) {
        viewModelScope.launch {
            repo.toggleFollowChannel(channelId, follow)
            _channels.value = repo.fetchChannels()
        }
    }

    fun createCommunity(name: String, description: String) {
        viewModelScope.launch {
            val res = repo.createCommunity(name, description)
            if (res.ok) {
                _communities.value = repo.fetchCommunities()
                _notice.value = UiNotice.Success("تم إنشاء المجتمع")
            } else {
                _notice.value = UiNotice.Error(res.errorMessage ?: "تعذر إنشاء المجتمع")
            }
        }
    }

    fun createEvent(title: String, description: String, startsAtUtc: String, mode: String, location: String) {
        viewModelScope.launch {
            val res = repo.createEvent(title, description, startsAtUtc, mode, location)
            if (res.ok) {
                _events.value = repo.fetchEvents()
                _notice.value = UiNotice.Success("تم إنشاء الحدث")
            } else {
                _notice.value = UiNotice.Error(res.errorMessage ?: "تعذر إنشاء الحدث")
            }
        }
    }

    fun submitRsvp(eventId: String, response: String) {
        viewModelScope.launch {
            repo.submitRsvp(eventId, response)
            _events.value = repo.fetchEvents()
        }
    }

    fun startCall(title: String, callType: String) {
        viewModelScope.launch {
            val res = repo.createCall(title, callType)
            if (res.ok) {
                _lastCreatedCallGuestUrl.value = res.json.optString("guestJoinUrl").takeIf { it.isNotBlank() }
                _calls.value = repo.fetchCalls()
                _notice.value = UiNotice.Success("تم إنشاء غرفة المكالمة ورابط الضيف")
            } else {
                _notice.value = UiNotice.Error(res.errorMessage ?: "تعذر إنشاء المكالمة")
            }
        }
    }

    fun startDeviceLinkQr() {
        viewModelScope.launch {
            val res = repo.startDeviceLinkQr()
            if (res.ok) {
                _deviceQrPayload.value = res.json.optString("qrPayload")
                _notice.value = UiNotice.Info("تم توليد رمز ربط الجهاز (صالح 5 دقائق)")
            } else {
                _notice.value = UiNotice.Error(res.errorMessage ?: "تعذر توليد رمز الربط")
            }
        }
    }

    fun logoutOtherDevices() {
        viewModelScope.launch {
            val res = repo.logoutOtherDevices()
            if (res.ok) {
                val (devs, _) = repo.fetchDevices()
                _devices.value = devs
                _notice.value = UiNotice.Success("تم تسجيل الخروج من الأجهزة الأخرى")
            } else {
                _notice.value = UiNotice.Error(res.errorMessage ?: "تعذر تنفيذ الإجراء")
            }
        }
    }

    fun saveProfile(displayName: String, username: String, bio: String) {
        viewModelScope.launch {
            val res = repo.updateProfile(displayName, username, bio)
            if (res.ok) _notice.value = UiNotice.Success("تم تحديث الملف الشخصي")
            else _notice.value = UiNotice.Error(res.errorMessage ?: "تعذر التحديث")
        }
    }

    fun updatePrivacy(next: PrivacyPreferences) {
        _privacy.value = next
        viewModelScope.launch {
            repo.syncPrivacy(next)
            repo.updateLocalSetting("read_receipts", next.readReceipts)
            repo.updateLocalSetting("strict_protect", next.strictProtectMode)
            repo.updateLocalSetting("silence_unknown", next.silenceUnknownCallers)
        }
    }

    fun enableTwoStep(pin: String) {
        viewModelScope.launch {
            val res = repo.enableTwoStep(pin)
            if (res.ok) _notice.value = UiNotice.Success("تم تفعيل التحقق بخطوتين")
            else _notice.value = UiNotice.Error(res.errorMessage ?: "تعذر تفعيل التحقق بخطوتين")
        }
    }

    fun saveBusinessProfile(name: String, category: String, description: String, greeting: String, away: String) {
        viewModelScope.launch {
            val res = repo.saveBusinessProfile(name, category, description, greeting, away)
            if (res.ok) {
                val (biz, cat, qr) = repo.fetchBusiness()
                _businessProfile.value = biz
                _catalogItems.value = cat
                _quickReplies.value = qr
                _notice.value = UiNotice.Success("تم حفظ الملف التجاري")
            } else {
                _notice.value = UiNotice.Error(res.errorMessage ?: "تعذر حفظ الملف التجاري")
            }
        }
    }

    fun addCatalogProduct(name: String, price: Double, desc: String) {
        viewModelScope.launch {
            val res = repo.addCatalogItem(name, price, desc)
            if (res.ok) {
                val (_, cat, _) = repo.fetchBusiness()
                _catalogItems.value = cat
                _notice.value = UiNotice.Success("تمت إضافة المنتج للكتالوج")
            } else {
                _notice.value = UiNotice.Error(res.errorMessage ?: "تعذر إضافة المنتج")
            }
        }
    }

    fun addQuickReply(shortcut: String, content: String) {
        viewModelScope.launch {
            val res = repo.addQuickReply(shortcut, content)
            if (res.ok) {
                val (_, _, qr) = repo.fetchBusiness()
                _quickReplies.value = qr
                _notice.value = UiNotice.Success("تمت إضافة الرد السريع")
            } else {
                _notice.value = UiNotice.Error(res.errorMessage ?: "تعذر إضافة الرد السريع")
            }
        }
    }

    fun saveParentalControls(pin: String?, next: ParentalState) {
        _parentalState.value = next
        viewModelScope.launch {
            val res = repo.saveParentalControls(pin, next)
            if (res.ok) _notice.value = UiNotice.Success("تم حفظ إعدادات الرقابة الأبوية")
            else _notice.value = UiNotice.Error(res.errorMessage ?: "تعذر الحفظ")
        }
    }

    class Factory(private val repo: DigitalRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = DigitalViewModel(repo) as T
    }
}
