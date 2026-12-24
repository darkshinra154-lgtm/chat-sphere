package com.example.data.model

data class UserProfile(
    val id: String,
    val displayName: String,
    val email: String? = null,
    val username: String? = null,
    val bio: String = "",
    val avatarMediaId: String? = null,
    val emailVerified: Boolean = false,
    val isBusiness: Boolean = false,
    val twoStepEnabled: Boolean = false,
    val usernameKeyEnabled: Boolean = false,
    val platformRole: String = "user",
    val linkedProviders: List<String> = emptyList(),
)

data class FeatureFlag(
    val key: String,
    val enabled: Boolean,
    val description: String = "",
    val limitLabel: String = "",
)

data class ServerConfig(
    val appName: String = "ديجيتال",
    val serverVersion: String = "1.0.0",
    val brevoConfigured: Boolean = false,
    val googleOAuthConfigured: Boolean = false,
    val googleClientId: String? = null,
    val turnConfigured: Boolean = false,
    val sfuConfigured: Boolean = false,
    val phoneAuthSupported: Boolean = false,
    val latestReleaseVersion: String? = null,
    val flags: Map<String, FeatureFlag> = emptyMap(),
) {
    fun isEnabled(key: String, default: Boolean = true): Boolean = flags[key]?.enabled ?: default
}

data class ConversationItem(
    val id: String,
    val type: String, // direct, group, notes
    val title: String,
    val peerUserId: String? = null,
    val lastPreview: String = "",
    val lastActivityAt: String = "",
    val unreadCount: Int = 0,
    val memberCount: Int = 2,
    val myRole: String = "member",
    val muted: Boolean = false,
    val archived: Boolean = false,
    val pinned: Boolean = false,
    val favorite: Boolean = false,
    val locked: Boolean = false,
    val encrypted: Boolean = true,
    val disappearingHours: Int = 0,
    val restrictedMode: Boolean = false,
)

data class MessageItem(
    val id: String,
    val conversationId: String,
    val senderUserId: String,
    val clientMessageId: String,
    val sequenceNumber: Int = 0,
    val messageType: String = "text", // text, voice, image, video, file, poll, location, contact, video_note
    val text: String = "",
    val encrypted: Boolean = false,
    val ciphertextJson: String? = null,
    val mediaId: String? = null,
    val viewOnce: Boolean = false,
    val replyToMessageId: String? = null,
    val forwarded: Boolean = false,
    val pinned: Boolean = false,
    val starred: Boolean = false,
    val editedAt: String? = null,
    val deleted: Boolean = false,
    val createdAt: String = "",
    val status: String = "sent", // pending, sent, delivered, read, failed
    val reactions: Map<String, Int> = emptyMap(),
)

data class PollItem(
    val id: String,
    val conversationId: String,
    val question: String,
    val anonymous: Boolean = false,
    val allowsMultiple: Boolean = false,
    val options: List<PollOption> = emptyList(),
)

data class PollOption(
    val id: String,
    val text: String,
    val voteCount: Int = 0,
)

data class DeviceItem(
    val id: String,
    val deviceName: String,
    val platform: String,
    val linkedAt: String,
    val lastSeenAt: String,
    val isCurrent: Boolean = false,
)

data class CommunityItem(
    val id: String,
    val name: String,
    val description: String,
    val memberCount: Int = 1,
    val groupCount: Int = 0,
    val joined: Boolean = true,
    val announcements: List<String> = emptyList(),
)

data class ChannelItem(
    val id: String,
    val name: String,
    val category: String,
    val description: String,
    val followerCount: Int = 0,
    val following: Boolean = false,
    val verified: Boolean = false,
    val latestUpdateText: String? = null,
)

data class StatusItem(
    val id: String,
    val ownerName: String,
    val ownerUserId: String,
    val type: String, // text, image, voice
    val text: String,
    val backgroundHex: String = "#0E4D5C",
    val audienceType: String = "contacts",
    val expiresAt: String = "",
    val viewed: Boolean = false,
    val viewCount: Int? = null,
)

data class EventItem(
    val id: String,
    val title: String,
    val description: String,
    val startsAtUtc: String,
    val mode: String = "in_person",
    val location: String = "",
    val myRsvp: String? = null,
    val goingCount: Int = 0,
    val maybeCount: Int = 0,
    val guestLinkCode: String = "",
)

data class CallItem(
    val id: String,
    val title: String,
    val callType: String, // audio, video
    val state: String,
    val startedAt: String,
    val guestJoinUrl: String? = null,
)

data class BusinessProfile(
    val id: String,
    val name: String,
    val category: String,
    val description: String,
    val address: String = "",
    val hours: String = "",
    val website: String = "",
    val greetingMessage: String = "",
    val awayMessage: String = "",
)

data class CatalogProduct(
    val id: String,
    val name: String,
    val description: String,
    val priceAmount: Double,
    val currency: String = "USD",
    val sku: String = "",
)

data class QuickReplyItem(
    val id: String,
    val shortcut: String,
    val content: String,
)

data class PrivacyPreferences(
    val lastSeenVisibility: String = "contacts",
    val onlineVisibility: String = "contacts",
    val avatarVisibility: String = "everyone",
    val bioVisibility: String = "contacts",
    val statusVisibility: String = "contacts",
    val groupsAddPolicy: String = "everyone",
    val callsPolicy: String = "everyone",
    val readReceipts: Boolean = true,
    val typingIndicator: Boolean = true,
    val silenceUnknownCallers: Boolean = false,
    val strictProtectMode: Boolean = false,
    val defaultDisappearingHours: Int = 0,
)

data class ParentalState(
    val pinConfigured: Boolean = false,
    val allowStrangerMessages: Boolean = false,
    val allowGroupAddsFromUnknown: Boolean = false,
    val allowChannelsDiscovery: Boolean = false,
    val allowAiAssistant: Boolean = false,
)

sealed class UiNotice {
    data class Info(val message: String) : UiNotice()
    data class Success(val message: String) : UiNotice()
    data class Error(val message: String, val requestId: String? = null) : UiNotice()
}
