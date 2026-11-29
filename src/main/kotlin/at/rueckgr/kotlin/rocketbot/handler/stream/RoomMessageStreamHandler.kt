package at.rueckgr.kotlin.rocketbot.handler.stream

import at.rueckgr.kotlin.rocketbot.Bot
import at.rueckgr.kotlin.rocketbot.BotConfiguration
import at.rueckgr.kotlin.rocketbot.EventHandler
import at.rueckgr.kotlin.rocketbot.EventHandler.MessageAttachment
import at.rueckgr.kotlin.rocketbot.MessageQueueItem
import at.rueckgr.kotlin.rocketbot.util.BotDetectionService
import at.rueckgr.kotlin.rocketbot.util.Logging
import at.rueckgr.kotlin.rocketbot.util.logger
import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.apache.commons.lang3.StringUtils

@Suppress("unused")
class RoomMessageStreamHandler(eventHandler: EventHandler, botConfiguration: BotConfiguration)
    : AbstractStreamHandler(eventHandler, botConfiguration), Logging {
    override fun getHandledStream() = "stream-room-messages"

    override fun handleStreamMessage(data: JsonNode): List<List<Any>> {
        val args = data.get("fields")?.get("args") ?: emptyList()

        args
            .filter { !isIgnoredRoom(it) }
            .forEach { handleStreamMessageItem(it) }

        return emptyList()
    }

    private fun getRoomName(item: JsonNode): String? {
        val roomId = item.get("rid").textValue()

        return Bot.subscriptionService.getChannelNameById(roomId)
    }

    private fun isIgnoredRoom(item: JsonNode): Boolean {
        val roomName = getRoomName(item)
        if (roomName != null && botConfiguration.ignoredChannels.contains(roomName)) {
            logger().info("Message comes from ignored channel {}, ignoring", roomName)
            return true
        }
        return false
    }

    private fun checkForBot(messageNode: JsonNode): Boolean {
        val i = messageNode.get("bot")?.get("i")?.textValue() ?: ""
        val botMessage = StringUtils.isNotBlank(i)
        if (botMessage) {
            logger().debug("Message comes from self-declared bot")
            return true
        }

        val userId = messageNode.get("u")?.get("_id")?.textValue() ?: ""
        if (BotDetectionService(this.botConfiguration).isBot(userId)) {
            logger().debug("Message comes from user in group 'bot'")
            return true
        }

        return false
    }

    private fun handleStreamMessageItem(messageNode: JsonNode) {
        val attachments = readAttachments(messageNode)
        val messageText = messageNode.get("msg")?.textValue()?.trim()
            ?: if (attachments.isNotEmpty()) "" else return
        val parentMessageId = messageNode.get("tmid")?.textValue()?.trim()
        val roomId = messageNode.get("rid").textValue()
        val roomName = getRoomName(messageNode)
        val timestamp = messageNode.get("ts")?.get("\$date")?.asLong()

        if (isOldMessage(timestamp, roomId)) {
            return
        }

        val botMessage = checkForBot(messageNode)

        val username = messageNode.get("u")?.get("username")?.textValue() ?: ""
        val userId = messageNode.get("u")?.get("_id")?.textValue() ?: ""

        val channelType = Bot.subscriptionService.getRoomType(roomId) ?: EventHandler.ChannelType.OTHER
        val channel = EventHandler.Channel(roomId, roomName, channelType)
        val user = EventHandler.User(userId, username)
        val messageId = messageNode.get("_id")!!.textValue()
        val message = EventHandler.Message(messageId, messageText, botMessage, attachments)

        val outgoingMessages = if(username == botConfiguration.username) {
            logger().debug("Message comes from myself")
            eventHandler.handleOwnMessage(channel, user, message)
        }
        else {
            eventHandler.handleRoomMessage(channel, user, message)
        }
        outgoingMessages.forEach {
            val message = MessageQueueItem(roomId, null, it.message, parentMessageId, it.emoji, it.username)
            Bot.outgoingMessageQueue.add(message)
        }
    }

    private fun readAttachments(messageNode: JsonNode): List<MessageAttachment> {
        val attachments = messageNode.get("attachments")
        if (attachments == null || !attachments.isArray) {
            return emptyList()
        }

        return attachments.filter { it.isObject }.map {
            MessageAttachment(attachmentMapper.convertValue(it, attachmentMapType))
        }
    }

    private fun isOldMessage(timestamp: Long?, roomId: String): Boolean {
        if (timestamp != null) {
            // There may be multiple Websocket events for the same message in a very short timeframe
            // e.g. in case some other bot automatically adds multiple reactions to the most recent message.
            // To avoid the message being processed multiple times, we need to synchronize here.
            synchronized(this) {
                val newestTimestampSeen = Bot.subscriptionService.getNewestTimestampSeen(roomId)
                if (newestTimestampSeen != null && timestamp <= newestTimestampSeen) {
                    logger().debug("Timestamp of message ({}) is not newer than newest timestamp seen ({}), ignoring", timestamp, newestTimestampSeen)
                    return true
                }
                logger().debug("Updating newest timestamp seen from {} to {}", newestTimestampSeen, timestamp)
                Bot.subscriptionService.updateNewestTimestampSeen(roomId, timestamp)
            }
        }

        return false
    }

    private companion object {
        val attachmentMapper = ObjectMapper()
        val attachmentMapType = object : TypeReference<Map<String, Any?>>() {}
    }
}
