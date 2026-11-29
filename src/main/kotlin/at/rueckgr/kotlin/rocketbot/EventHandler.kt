package at.rueckgr.kotlin.rocketbot

interface EventHandler {
    fun handleRoomMessage(channel: Channel, user: User, message: Message): List<OutgoingMessage>

    fun handleOwnMessage(channel: Channel, user: User, message: Message): List<OutgoingMessage>

    fun botInitialized()

    data class Channel(val id: String, val name: String?, val type: ChannelType)

    data class User(val id: String, val username: String)

    data class Message @JvmOverloads constructor(
        val id: String,
        val message: String,
        val botMessage: Boolean,
        val attachments: List<MessageAttachment> = emptyList(),
    )

    data class MessageAttachment(val raw: Map<String, Any?>) {
        val type: String? get() = raw["type"] as? String
        val title: String? get() = raw["title"] as? String
        val text: String? get() = raw["text"] as? String
        val description: String? get() = raw["description"] as? String
        val titleLink: String? get() = raw["title_link"] as? String
        val titleLinkDownload: Boolean? get() = raw["title_link_download"] as? Boolean
        val imageUrl: String? get() = raw["image_url"] as? String
        val audioUrl: String? get() = raw["audio_url"] as? String
        val videoUrl: String? get() = raw["video_url"] as? String
        val thumbUrl: String? get() = raw["thumb_url"] as? String
        val messageLink: String? get() = raw["message_link"] as? String
    }

    enum class ChannelType {
        CHANNEL,
        DIRECT,
        OTHER
    }
}
