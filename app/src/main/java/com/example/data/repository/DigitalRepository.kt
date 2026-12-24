package com.example.data.repository

import com.example.crypto.E2eeEngine
import com.example.data.local.AppDatabase
import com.example.data.local.CachedConversationEntity
import com.example.data.local.DraftEntity
import com.example.data.local.PendingOutboxEntity
import com.example.data.local.PreferencesStore
import com.example.data.local.StoredPrefs
import com.example.data.model.BusinessProfile
import com.example.data.model.CallItem
import com.example.data.model.CatalogProduct
import com.example.data.model.ChannelItem
import com.example.data.model.CommunityItem
import com.example.data.model.ConversationItem
import com.example.data.model.DeviceItem
import com.example.data.model.EventItem
import com.example.data.model.FeatureFlag
import com.example.data.model.MessageItem
import com.example.data.model.ParentalState
import com.example.data.model.PrivacyPreferences
import com.example.data.model.QuickReplyItem
import com.example.data.model.ServerConfig
import com.example.data.model.StatusItem
import com.example.data.model.UserProfile
import com.example.data.remote.ApiResult
import com.example.data.remote.DigitalApiClient
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class DigitalRepository(
    private val db: AppDatabase,
    private val prefsStore: PreferencesStore,
    val api: DigitalApiClient,
) {
    private val dao = db.localCacheDao()
    val prefsFlow: Flow<StoredPrefs> = prefsStore.prefsFlow
    val outboxFlow: Flow<List<PendingOutboxEntity>> = dao.observeOutbox()

    private val _wsConnected = MutableStateFlow(false)
    val wsConnected: StateFlow<Boolean> = _wsConnected.asStateFlow()

    private val _serverConfig = MutableStateFlow(ServerConfig())
    val serverConfig: StateFlow<ServerConfig> = _serverConfig.asStateFlow()

    private val _serverReachable = MutableStateFlow<Boolean?>(null)
    val serverReachable: StateFlow<Boolean?> = _serverReachable.asStateFlow()

    suspend fun currentPrefs(): StoredPrefs = prefsStore.prefsFlow.first()

    suspend fun setServerUrl(url: String) = prefsStore.setServerBaseUrl(url)

    suspend fun setLanguage(language: com.example.ui.theme.AppLanguage) = prefsStore.setLanguage(language)

    suspend fun setThemeMode(mode: com.example.ui.theme.AppThemeMode) = prefsStore.setThemeMode(mode)

    suspend fun updateLocalSetting(key: String, value: Boolean) = prefsStore.updateBooleanSetting(key, value)

    suspend fun saveDraft(conversationId: String, text: String) {
        if (text.isBlank()) dao.clearDraft(conversationId)
        else dao.saveDraft(DraftEntity(conversationId = conversationId, text = text))
    }

    suspend fun loadDraft(conversationId: String): String = dao.getDraft(conversationId)?.text.orEmpty()

    suspend fun fetchServerConfig(): ApiResult {
        val prefs = currentPrefs()
        val res = api.request(prefs.serverBaseUrl, "/v1/config/flags")
        _serverReachable.value = res.ok
        if (res.ok) {
            val auth = res.json.optJSONObject("authMethods") ?: JSONObject()
            val rtc = res.json.optJSONObject("webrtc") ?: JSONObject()
            val flagsObj = res.json.optJSONObject("flags") ?: JSONObject()
            val latest = res.json.optJSONObject("latestRelease")
            val parsedFlags = mutableMapOf<String, FeatureFlag>()
            val keys = flagsObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val f = flagsObj.optJSONObject(k) ?: continue
                parsedFlags[k] = FeatureFlag(
                    key = k,
                    enabled = f.optBoolean("enabled", false),
                    description = f.optString("description", ""),
                )
            }
            _serverConfig.value = ServerConfig(
                appName = res.json.optString("appName", "ديجيتال"),
                serverVersion = res.json.optString("serverVersion", "1.0.0"),
                brevoConfigured = auth.optBoolean("brevoConfigured", false),
                googleOAuthConfigured = auth.optBoolean("googleOAuthConfigured", false),
                googleClientId = auth.optString("googleClientId").takeIf { it.isNotBlank() && it != "null" },
                turnConfigured = rtc.optBoolean("turnConfigured", false),
                sfuConfigured = rtc.optBoolean("sfuConfigured", false),
                phoneAuthSupported = auth.optBoolean("phoneAuthSupported", false),
                latestReleaseVersion = latest?.optString("versionName"),
                flags = parsedFlags,
            )
        }
        return res
    }

    suspend fun registerWithEmail(displayName: String, email: String, password: String, username: String?): ApiResult {
        val prefs = currentPrefs()
        val body = JSONObject()
            .put("displayName", displayName.trim())
            .put("email", email.trim())
            .put("password", password)
            .put("termsVersion", "1.0")
        if (!username.isNullOrBlank()) body.put("username", username.trim())
        return api.request(prefs.serverBaseUrl, "/v1/auth/register", "POST", body)
    }

    suspend fun verifyEmailOtp(email: String, otp: String): ApiResult {
        val prefs = currentPrefs()
        val pubKey = E2eeEngine.getLocalPublicKeyBase64()
        val body = JSONObject()
            .put("email", email.trim())
            .put("otp", otp.trim())
            .put("deviceName", android.os.Build.MODEL ?: "Android")
            .put("platform", "android")
            .put("devicePublicKey", pubKey)
        val res = api.request(prefs.serverBaseUrl, "/v1/auth/verify-email", "POST", body)
        if (res.ok) persistAuthFromResponse(res.json)
        return res
    }

    suspend fun loginWithEmail(email: String, password: String, twoStepPin: String? = null): ApiResult {
        val prefs = currentPrefs()
        val pubKey = E2eeEngine.getLocalPublicKeyBase64()
        val body = JSONObject()
            .put("email", email.trim())
            .put("password", password)
            .put("deviceName", android.os.Build.MODEL ?: "Android")
            .put("platform", "android")
            .put("devicePublicKey", pubKey)
        if (!twoStepPin.isNullOrBlank()) body.put("twoStepPin", twoStepPin)
        val res = api.request(prefs.serverBaseUrl, "/v1/auth/login", "POST", body)
        if (res.ok && res.json.has("accessToken")) persistAuthFromResponse(res.json)
        return res
    }

    suspend fun loginWithGoogleIdToken(idToken: String): ApiResult {
        val prefs = currentPrefs()
        val pubKey = E2eeEngine.getLocalPublicKeyBase64()
        val body = JSONObject()
            .put("idToken", idToken)
            .put("deviceName", android.os.Build.MODEL ?: "Android")
            .put("platform", "android")
            .put("devicePublicKey", pubKey)
        val res = api.request(prefs.serverBaseUrl, "/v1/auth/google", "POST", body)
        if (res.ok && res.json.has("accessToken")) persistAuthFromResponse(res.json)
        return res
    }

    suspend fun requestPasswordReset(email: String): ApiResult {
        val prefs = currentPrefs()
        return api.request(prefs.serverBaseUrl, "/v1/auth/password/forgot", "POST", JSONObject().put("email", email.trim()))
    }

    suspend fun confirmPasswordReset(email: String, otp: String, newPassword: String): ApiResult {
        val prefs = currentPrefs()
        return api.request(
            prefs.serverBaseUrl,
            "/v1/auth/password/reset",
            "POST",
            JSONObject().put("email", email.trim()).put("otp", otp.trim()).put("newPassword", newPassword),
        )
    }

    suspend fun logout() {
        val prefs = currentPrefs()
        if (!prefs.accessToken.isNullOrBlank()) {
            api.request(prefs.serverBaseUrl, "/v1/auth/logout", "POST", JSONObject(), prefs.accessToken)
        }
        api.disconnectWebSocket()
        _wsConnected.value = false
        prefsStore.clearSession()
        dao.clearConversations()
    }

    suspend fun publishLocalPublicKey(): ApiResult {
        val prefs = currentPrefs()
        val pubKey = E2eeEngine.getLocalPublicKeyBase64()
        return api.request(
            prefs.serverBaseUrl,
            "/v1/keys/publish",
            "POST",
            JSONObject().put("publicKey", pubKey).put("keyType", "ECDH-P256"),
            prefs.accessToken,
        )
    }

    suspend fun connectRealtime(onEvent: (String, JSONObject) -> Unit) {
        val prefs = currentPrefs()
        val token = prefs.accessToken ?: return
        api.connectWebSocket(
            baseUrl = prefs.serverBaseUrl,
            accessToken = token,
            onEvent = onEvent,
            onStateChanged = { _wsConnected.value = it },
        )
    }

    suspend fun fetchConversations(): Pair<List<ConversationItem>, ApiResult> {
        val prefs = currentPrefs()
        val res = api.request(prefs.serverBaseUrl, "/v1/conversations", "GET", null, prefs.accessToken)
        if (!res.ok) return emptyList<ConversationItem>() to res
        val arr = res.json.optJSONArray("conversations") ?: JSONArray()
        val items = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val last = o.optJSONObject("lastMessage")
            val peer = o.optJSONObject("peerUser")
            ConversationItem(
                id = o.optString("id"),
                type = o.optString("type", "direct"),
                title = o.optString("displayTitle").ifBlank { o.optString("title", "محادثة") },
                peerUserId = peer?.optString("id"),
                lastPreview = last?.optString("preview").orEmpty(),
                lastActivityAt = o.optString("lastActivityAt", ""),
                unreadCount = o.optInt("unreadCount", 0),
                memberCount = o.optInt("memberCount", 1),
                myRole = o.optString("myRole", "member"),
                muted = !o.isNull("mutedUntil") && o.optString("mutedUntil").isNotBlank(),
                archived = !o.isNull("archivedAt") && o.optString("archivedAt").isNotBlank(),
                pinned = !o.isNull("pinnedOrder"),
                favorite = o.optBoolean("favorite", false),
                locked = o.optBoolean("locked", false),
                encrypted = o.optString("encryptionMode") == "e2ee",
                disappearingHours = o.optInt("disappearingHours", 0),
                restrictedMode = o.optBoolean("restrictedMode", false),
            )
        }
        dao.upsertConversations(items.map {
            CachedConversationEntity(
                id = it.id, type = it.type, title = it.title, lastPreview = it.lastPreview,
                lastActivityAt = it.lastActivityAt, unreadCount = it.unreadCount, pinned = it.pinned,
                archived = it.archived, muted = it.muted, favorite = it.favorite, locked = it.locked,
                encrypted = it.encrypted,
            )
        })
        return items to res
    }

    suspend fun createDirectOrNotesChat(peerUserId: String?): ApiResult {
        val prefs = currentPrefs()
        val body = JSONObject()
        if (!peerUserId.isNullOrBlank()) body.put("peerUserId", peerUserId)
        return api.request(prefs.serverBaseUrl, "/v1/conversations", "POST", body, prefs.accessToken)
    }

    suspend fun updateConversationAction(convId: String, action: String, body: JSONObject): ApiResult {
        val prefs = currentPrefs()
        return api.request(prefs.serverBaseUrl, "/v1/conversations/$convId/$action", "POST", body, prefs.accessToken)
    }

    suspend fun fetchMessages(conversationId: String, query: String? = null): Pair<List<MessageItem>, ApiResult> {
        val prefs = currentPrefs()
        val qPart = if (!query.isNullOrBlank()) "?q=${java.net.URLEncoder.encode(query, "UTF-8")}" else ""
        val res = api.request(prefs.serverBaseUrl, "/v1/conversations/$conversationId/messages$qPart", "GET", null, prefs.accessToken)
        if (!res.ok) return emptyList<MessageItem>() to res
        val arr = res.json.optJSONArray("messages") ?: JSONArray()
        val list = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val rxnArr = o.optJSONArray("reactions") ?: JSONArray()
            val rxnMap = mutableMapOf<String, Int>()
            for (r in 0 until rxnArr.length()) {
                val code = rxnArr.optJSONObject(r)?.optString("reactionCode").orEmpty()
                if (code.isNotBlank()) rxnMap[code] = (rxnMap[code] ?: 0) + 1
            }
            val payload = o.optJSONObject("payload")
            MessageItem(
                id = o.optString("id"),
                conversationId = o.optString("conversationId"),
                senderUserId = o.optString("senderUserId"),
                clientMessageId = o.optString("clientMessageId"),
                sequenceNumber = o.optInt("sequenceNumber", 0),
                messageType = o.optString("messageType", "text"),
                text = if (!o.isNull("deletedAt")) "تم حذف هذه الرسالة" else (payload?.optString("text") ?: if (o.optBoolean("encrypted")) "رسالة مشفرة طرفيًا" else ""),
                encrypted = o.optBoolean("encrypted", false),
                ciphertextJson = o.optJSONObject("ciphertextPayload")?.toString(),
                mediaId = o.optString("mediaId").takeIf { it.isNotBlank() && it != "null" },
                viewOnce = o.optBoolean("viewOnce", false),
                replyToMessageId = o.optString("replyToMessageId").takeIf { it.isNotBlank() && it != "null" },
                forwarded = !o.isNull("forwardedFromRef"),
                pinned = o.optBoolean("pinned", false),
                starred = o.optBoolean("starred", false),
                editedAt = o.optString("editedAt").takeIf { it.isNotBlank() && it != "null" },
                deleted = !o.isNull("deletedAt"),
                createdAt = o.optString("createdAt", ""),
                status = o.optString("status", "sent"),
                reactions = rxnMap,
            )
        }
        return list to res
    }

    suspend fun sendMessage(
        conversationId: String,
        text: String,
        messageType: String = "text",
        replyToMessageId: String? = null,
        viewOnce: Boolean = false,
        recipientPubKey: String? = null,
    ): ApiResult {
        val prefs = currentPrefs()
        val clientId = "cmsg_${UUID.randomUUID()}"
        val body = JSONObject()
            .put("clientMessageId", clientId)
            .put("messageType", messageType)
            .put("viewOnce", viewOnce)
        if (!replyToMessageId.isNullOrBlank()) body.put("replyToMessageId", replyToMessageId)

        var ciphertextJson: String? = null
        if (!recipientPubKey.isNullOrBlank() && _serverConfig.value.isEnabled("e2ee_enabled")) {
            val env = E2eeEngine.encryptForRecipient(text, recipientPubKey)
            ciphertextJson = env.toJson()
            body.put("ciphertextPayload", JSONObject(ciphertextJson))
        } else {
            body.put("text", text)
        }

        val res = api.request(prefs.serverBaseUrl, "/v1/conversations/$conversationId/messages", "POST", body, prefs.accessToken)
        if (!res.ok && res.status == 0) {
            // Queue locally for retry when connection returns — zero message loss or duplicates!
            dao.enqueueOutbox(
                PendingOutboxEntity(
                    clientMessageId = clientId,
                    conversationId = conversationId,
                    messageType = messageType,
                    text = text,
                    ciphertextJson = ciphertextJson,
                    replyToMessageId = replyToMessageId,
                ),
            )
        } else if (res.ok) {
            dao.clearDraft(conversationId)
        }
        return res
    }

    suspend fun flushOutboxQueue(): Int {
        val prefs = currentPrefs()
        if (prefs.accessToken.isNullOrBlank()) return 0
        val items = dao.getOutboxSnapshot()
        var sentCount = 0
        for (item in items) {
            val body = JSONObject()
                .put("clientMessageId", item.clientMessageId)
                .put("messageType", item.messageType)
            if (item.ciphertextJson != null) {
                body.put("ciphertextPayload", JSONObject(item.ciphertextJson))
            } else {
                body.put("text", item.text)
            }
            if (!item.replyToMessageId.isNullOrBlank()) body.put("replyToMessageId", item.replyToMessageId)
            val res = api.request(prefs.serverBaseUrl, "/v1/conversations/${item.conversationId}/messages", "POST", body, prefs.accessToken)
            if (res.ok) {
                dao.removeOutbox(item.clientMessageId)
                sentCount++
            }
        }
        return sentCount
    }

    suspend fun mutateMessage(messageId: String, conversationId: String, action: String, payload: JSONObject = JSONObject()): ApiResult {
        val prefs = currentPrefs()
        payload.put("conversationId", conversationId)
        return when (action) {
            "edit" -> api.request(prefs.serverBaseUrl, "/v1/messages/$messageId", "PATCH", payload, prefs.accessToken)
            "delete_everyone" -> api.request(prefs.serverBaseUrl, "/v1/messages/$messageId?conversationId=$conversationId&scope=everyone", "DELETE", null, prefs.accessToken)
            "delete_me" -> api.request(prefs.serverBaseUrl, "/v1/messages/$messageId?conversationId=$conversationId", "DELETE", null, prefs.accessToken)
            else -> api.request(prefs.serverBaseUrl, "/v1/messages/$messageId/$action", "POST", payload, prefs.accessToken)
        }
    }

    suspend fun createGroup(title: String, description: String, adminsOnlySend: Boolean): ApiResult {
        val prefs = currentPrefs()
        return api.request(
            prefs.serverBaseUrl,
            "/v1/groups",
            "POST",
            JSONObject().put("title", title).put("description", description).put("adminsOnlySend", adminsOnlySend),
            prefs.accessToken,
        )
    }

    suspend fun createGroupPoll(groupId: String, question: String, options: List<String>, anonymous: Boolean): ApiResult {
        val prefs = currentPrefs()
        val arr = JSONArray()
        options.forEach { arr.put(it) }
        return api.request(
            prefs.serverBaseUrl,
            "/v1/groups/$groupId/polls",
            "POST",
            JSONObject().put("question", question).put("options", arr).put("anonymous", anonymous),
            prefs.accessToken,
        )
    }

    suspend fun fetchCommunities(): List<CommunityItem> {
        val prefs = currentPrefs()
        val res = api.request(prefs.serverBaseUrl, "/v1/communities", "GET", null, prefs.accessToken)
        if (!res.ok) return emptyList()
        val arr = res.json.optJSONArray("communities") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val annArr = o.optJSONArray("announcements") ?: JSONArray()
            CommunityItem(
                id = o.optString("id"),
                name = o.optString("name"),
                description = o.optString("description"),
                memberCount = o.optInt("memberCount", 1),
                groupCount = o.optInt("groupCount", 0),
                joined = o.optBoolean("joined", false),
                announcements = (0 until annArr.length()).mapNotNull { j -> annArr.optJSONObject(j)?.optString("text") },
            )
        }
    }

    suspend fun createCommunity(name: String, description: String): ApiResult {
        val prefs = currentPrefs()
        return api.request(prefs.serverBaseUrl, "/v1/communities", "POST", JSONObject().put("name", name).put("description", description), prefs.accessToken)
    }

    suspend fun fetchChannels(): List<ChannelItem> {
        val prefs = currentPrefs()
        val res = api.request(prefs.serverBaseUrl, "/v1/channels/discover", "GET", null, prefs.accessToken)
        if (!res.ok) return emptyList()
        val arr = res.json.optJSONArray("channels") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val latest = o.optJSONObject("latestUpdate")
            ChannelItem(
                id = o.optString("id"),
                name = o.optString("name"),
                category = o.optString("category", "general"),
                description = o.optString("description"),
                followerCount = o.optInt("followerCount", 0),
                following = o.optBoolean("following", false),
                verified = o.optBoolean("verified", false),
                latestUpdateText = latest?.optString("text"),
            )
        }
    }

    suspend fun createChannel(name: String, category: String, description: String): ApiResult {
        val prefs = currentPrefs()
        return api.request(prefs.serverBaseUrl, "/v1/channels", "POST", JSONObject().put("name", name).put("category", category).put("description", description), prefs.accessToken)
    }

    suspend fun toggleFollowChannel(channelId: String, follow: Boolean): ApiResult {
        val prefs = currentPrefs()
        return api.request(prefs.serverBaseUrl, "/v1/channels/$channelId/follow", if (follow) "POST" else "DELETE", null, prefs.accessToken)
    }

    suspend fun fetchStatuses(): List<StatusItem> {
        val prefs = currentPrefs()
        val res = api.request(prefs.serverBaseUrl, "/v1/status/feed", "GET", null, prefs.accessToken)
        if (!res.ok) return emptyList()
        val arr = res.json.optJSONArray("statuses") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val owner = o.optJSONObject("owner")
            StatusItem(
                id = o.optString("id"),
                ownerName = owner?.optString("displayName") ?: "مستخدم",
                ownerUserId = o.optString("ownerUserId"),
                type = o.optString("type", "text"),
                text = o.optString("text"),
                backgroundHex = o.optString("backgroundColor", "#0E4D5C"),
                audienceType = o.optString("audienceType", "contacts"),
                expiresAt = o.optString("expiresAt"),
                viewed = o.optBoolean("viewed", false),
                viewCount = if (o.isNull("viewCount")) null else o.optInt("viewCount"),
            )
        }
    }

    suspend fun postStatus(text: String, audienceType: String, bgHex: String): ApiResult {
        val prefs = currentPrefs()
        return api.request(
            prefs.serverBaseUrl,
            "/v1/status",
            "POST",
            JSONObject().put("type", "text").put("text", text).put("audienceType", audienceType).put("backgroundColor", bgHex),
            prefs.accessToken,
        )
    }

    suspend fun fetchEvents(): List<EventItem> {
        val prefs = currentPrefs()
        val res = api.request(prefs.serverBaseUrl, "/v1/events", "GET", null, prefs.accessToken)
        if (!res.ok) return emptyList()
        val arr = res.json.optJSONArray("events") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            EventItem(
                id = o.optString("id"),
                title = o.optString("title"),
                description = o.optString("description"),
                startsAtUtc = o.optString("startsAtUtc"),
                mode = o.optString("mode", "in_person"),
                location = o.optString("location"),
                myRsvp = o.optString("myRsvp").takeIf { it.isNotBlank() && it != "null" },
                goingCount = o.optInt("goingCount", 0),
                maybeCount = o.optInt("maybeCount", 0),
                guestLinkCode = o.optString("guestLinkCode"),
            )
        }
    }

    suspend fun createEvent(title: String, description: String, startsAtUtc: String, mode: String, location: String): ApiResult {
        val prefs = currentPrefs()
        return api.request(
            prefs.serverBaseUrl,
            "/v1/events",
            "POST",
            JSONObject().put("title", title).put("description", description).put("startsAtUtc", startsAtUtc).put("mode", mode).put("location", location),
            prefs.accessToken,
        )
    }

    suspend fun submitRsvp(eventId: String, response: String): ApiResult {
        val prefs = currentPrefs()
        return api.request(prefs.serverBaseUrl, "/v1/events/$eventId/rsvp", "POST", JSONObject().put("response", response), prefs.accessToken)
    }

    suspend fun fetchCalls(): List<CallItem> {
        val prefs = currentPrefs()
        val res = api.request(prefs.serverBaseUrl, "/v1/calls/history", "GET", null, prefs.accessToken)
        if (!res.ok) return emptyList()
        val arr = res.json.optJSONArray("calls") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            CallItem(
                id = o.optString("id"),
                title = o.optString("title", "مكالمة"),
                callType = o.optString("callType", "audio"),
                state = o.optString("state", "ended"),
                startedAt = o.optString("startedAt"),
            )
        }
    }

    suspend fun createCall(title: String, callType: String): ApiResult {
        val prefs = currentPrefs()
        return api.request(prefs.serverBaseUrl, "/v1/calls", "POST", JSONObject().put("title", title).put("callType", callType), prefs.accessToken)
    }

    suspend fun fetchDevices(): Pair<List<DeviceItem>, String?> {
        val prefs = currentPrefs()
        val res = api.request(prefs.serverBaseUrl, "/v1/devices", "GET", null, prefs.accessToken)
        if (!res.ok) return emptyList<DeviceItem>() to null
        val cur = res.json.optString("currentDeviceId").takeIf { it.isNotBlank() }
        val arr = res.json.optJSONArray("devices") ?: JSONArray()
        val list = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id")
            DeviceItem(
                id = id,
                deviceName = o.optString("deviceName", "جهاز"),
                platform = o.optString("platform", "android"),
                linkedAt = o.optString("linkedAt"),
                lastSeenAt = o.optString("lastSeenAt"),
                isCurrent = id == cur,
            )
        }
        return list to cur
    }

    suspend fun startDeviceLinkQr(): ApiResult {
        val prefs = currentPrefs()
        return api.request(prefs.serverBaseUrl, "/v1/devices/link/start", "POST", JSONObject(), prefs.accessToken)
    }

    suspend fun logoutOtherDevices(): ApiResult {
        val prefs = currentPrefs()
        return api.request(prefs.serverBaseUrl, "/v1/devices/logout-others", "POST", JSONObject(), prefs.accessToken)
    }

    suspend fun updateProfile(displayName: String, username: String?, bio: String): ApiResult {
        val prefs = currentPrefs()
        val body = JSONObject().put("displayName", displayName).put("bio", bio)
        if (username != null) body.put("username", username.ifBlank { JSONObject.NULL })
        return api.request(prefs.serverBaseUrl, "/v1/me", "PATCH", body, prefs.accessToken)
    }

    suspend fun syncPrivacy(privacy: PrivacyPreferences): ApiResult {
        val prefs = currentPrefs()
        val body = JSONObject()
            .put("lastSeenVisibility", privacy.lastSeenVisibility)
            .put("onlineVisibility", privacy.onlineVisibility)
            .put("readReceipts", privacy.readReceipts)
            .put("typingIndicator", privacy.typingIndicator)
            .put("silenceUnknownCallers", privacy.silenceUnknownCallers)
            .put("strictProtectMode", privacy.strictProtectMode)
            .put("defaultDisappearingHours", privacy.defaultDisappearingHours)
        return api.request(prefs.serverBaseUrl, "/v1/me/privacy", "PATCH", body, prefs.accessToken)
    }

    suspend fun fetchBusiness(): Triple<BusinessProfile?, List<CatalogProduct>, List<QuickReplyItem>> {
        val prefs = currentPrefs()
        val res = api.request(prefs.serverBaseUrl, "/v1/business/profile", "GET", null, prefs.accessToken)
        if (!res.ok) return Triple(null, emptyList(), emptyList())
        val p = res.json.optJSONObject("profile")?.let {
            BusinessProfile(
                id = it.optString("id"),
                name = it.optString("name"),
                category = it.optString("category"),
                description = it.optString("description"),
                address = it.optString("address"),
                hours = it.optString("hours"),
                website = it.optString("website"),
                greetingMessage = it.optString("greetingMessage"),
                awayMessage = it.optString("awayMessage"),
            )
        }
        val catArr = res.json.optJSONArray("catalog") ?: JSONArray()
        val cat = (0 until catArr.length()).mapNotNull { i ->
            val o = catArr.optJSONObject(i) ?: return@mapNotNull null
            CatalogProduct(o.optString("id"), o.optString("name"), o.optString("description"), o.optDouble("priceAmount", 0.0), o.optString("currency", "USD"), o.optString("sku"))
        }
        val qrArr = res.json.optJSONArray("quickReplies") ?: JSONArray()
        val qr = (0 until qrArr.length()).mapNotNull { i ->
            val o = qrArr.optJSONObject(i) ?: return@mapNotNull null
            QuickReplyItem(o.optString("id"), o.optString("shortcut"), o.optString("content"))
        }
        return Triple(p, cat, qr)
    }

    suspend fun saveBusinessProfile(name: String, category: String, description: String, greeting: String, away: String): ApiResult {
        val prefs = currentPrefs()
        return api.request(
            prefs.serverBaseUrl,
            "/v1/business/profile",
            "PATCH",
            JSONObject().put("name", name).put("category", category).put("description", description).put("greetingMessage", greeting).put("awayMessage", away),
            prefs.accessToken,
        )
    }

    suspend fun addCatalogItem(name: String, price: Double, description: String): ApiResult {
        val prefs = currentPrefs()
        return api.request(prefs.serverBaseUrl, "/v1/business/catalog/items", "POST", JSONObject().put("name", name).put("priceAmount", price).put("description", description), prefs.accessToken)
    }

    suspend fun addQuickReply(shortcut: String, content: String): ApiResult {
        val prefs = currentPrefs()
        return api.request(prefs.serverBaseUrl, "/v1/business/quick-replies", "POST", JSONObject().put("shortcut", shortcut).put("content", content), prefs.accessToken)
    }

    suspend fun saveParentalControls(pin: String?, state: ParentalState): ApiResult {
        val prefs = currentPrefs()
        val controls = JSONObject()
            .put("allowStrangerMessages", state.allowStrangerMessages)
            .put("allowGroupAddsFromUnknown", state.allowGroupAddsFromUnknown)
            .put("allowChannelsDiscovery", state.allowChannelsDiscovery)
            .put("allowAiAssistant", state.allowAiAssistant)
        val body = JSONObject().put("controls", controls)
        if (!pin.isNullOrBlank()) body.put("pin", pin)
        return api.request(prefs.serverBaseUrl, "/v1/parental/controls", "POST", body, prefs.accessToken)
    }

    suspend fun enableTwoStep(pin: String): ApiResult {
        val prefs = currentPrefs()
        return api.request(prefs.serverBaseUrl, "/v1/auth/two-step/enable", "POST", JSONObject().put("pin", pin), prefs.accessToken)
    }

    suspend fun submitReport(targetType: String, targetId: String, reason: String): ApiResult {
        val prefs = currentPrefs()
        return api.request(prefs.serverBaseUrl, "/v1/reports", "POST", JSONObject().put("targetType", targetType).put("targetId", targetId).put("reasonCode", reason), prefs.accessToken)
    }

    suspend fun searchGlobal(query: String): ApiResult {
        val prefs = currentPrefs()
        val enc = java.net.URLEncoder.encode(query, "UTF-8")
        return api.request(prefs.serverBaseUrl, "/v1/search?q=$enc", "GET", null, prefs.accessToken)
    }

    private suspend fun persistAuthFromResponse(json: JSONObject) {
        val userObj = json.optJSONObject("user") ?: return
        prefsStore.saveSession(
            accessToken = json.optString("accessToken"),
            refreshToken = json.optString("refreshToken"),
            userId = userObj.optString("id"),
            displayName = userObj.optString("displayName"),
            email = userObj.optString("email").takeIf { it.isNotBlank() && it != "null" },
            username = userObj.optString("username").takeIf { it.isNotBlank() && it != "null" },
            bio = userObj.optString("bio"),
        )
    }
}
