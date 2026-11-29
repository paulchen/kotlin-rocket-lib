package at.rueckgr.kotlin.rocketbot.handler.stream

import at.rueckgr.kotlin.rocketbot.BotConfiguration
import at.rueckgr.kotlin.rocketbot.EventHandler
import at.rueckgr.kotlin.rocketbot.EventHandler.Channel
import at.rueckgr.kotlin.rocketbot.EventHandler.Message
import at.rueckgr.kotlin.rocketbot.EventHandler.MessageAttachment
import at.rueckgr.kotlin.rocketbot.EventHandler.User
import at.rueckgr.kotlin.rocketbot.OutgoingMessage
import com.fasterxml.jackson.databind.ObjectMapper
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class RoomMessageStreamHandlerTest {
    private val eventHandler = RecordingEventHandler()
    private val streamHandler = RoomMessageStreamHandler(
        eventHandler,
        BotConfiguration("chat.example.org", "own-bot", "", emptyList(), "own-id", 0, false),
    )
    private val mapper = ObjectMapper()

    @Test
    fun `each callback receives the ID and attachments of its message in the batch`() {
        // Explicit bot IDs keep bot detection local to the WebSocket payload.
        streamHandler.handleStreamMessage(mapper.readTree("""
            {"fields":{"args":[
                {"_id":"message-1", "rid":"room", "u":{"username":"other-bot"}, "bot":{"i":"other-id"}, "msg":"Files",
                 "attachments":[
                    {"title":"photo.png", "image_url":"/file-upload/photo.png"},
                    null,
                    {"title":"Quote", "attachments":[{"title":"quoted.pdf", "custom":[true,null]}]}
                 ]},
                {"_id":"message-2", "rid":"room", "u":{"username":"own-bot"}, "bot":{"i":"own-id"},
                 "attachments":[{"title":"report.pdf", "title_link":"/file-upload/report.pdf"}]},
                {"_id":"message-3", "rid":"room", "u":{"username":"other-bot"}, "bot":{"i":"other-id"}, "msg":"Text only"}
            ]}}
        """.trimIndent()))

        assertEquals(listOf("Files", "Text only"), eventHandler.roomMessages.map { it.message })
        assertEquals(listOf<String?>("message-1", "message-3"), eventHandler.roomMessages.map { it.id })
        assertEquals(
            listOf(
                MessageAttachment(mapOf("title" to "photo.png", "image_url" to "/file-upload/photo.png")),
                MessageAttachment(mapOf(
                    "title" to "Quote",
                    "attachments" to listOf(mapOf("title" to "quoted.pdf", "custom" to listOf(true, null))),
                )),
            ),
            eventHandler.roomMessages.first().attachments,
        )
        assertTrue(eventHandler.roomMessages.last().attachments.isEmpty())

        val ownMessage = eventHandler.ownMessages.single()
        assertEquals("message-2", ownMessage.id)
        assertEquals("", ownMessage.message)
        assertEquals(
            listOf(MessageAttachment(mapOf("title" to "report.pdf", "title_link" to "/file-upload/report.pdf"))),
            ownMessage.attachments,
        )
    }

    @Test
    fun `callbacks receive empty lists for null empty or malformed attachments`() {
        streamHandler.handleStreamMessage(mapper.readTree("""
            {"fields":{"args":[
                {"_id":"1","rid":"room", "u":{"username":"own-bot"}, "bot":{"i":"own-id"}, "msg":"Null",
                 "attachments":null},
                {"_id":"2","rid":"room", "u":{"username":"own-bot"}, "bot":{"i":"own-id"}, "msg":"Empty",
                 "attachments":[]},
                {"_id":"3","rid":"room", "u":{"username":"other-bot"}, "bot":{"i":"other-id"}, "msg":"Malformed",
                 "attachments":{"title":"Not an array"}}
            ]}}
        """.trimIndent()))

        assertEquals(listOf("Null", "Empty"), eventHandler.ownMessages.map { it.message })
        assertTrue(eventHandler.ownMessages.all { it.attachments.isEmpty() })
        val roomMessage = eventHandler.roomMessages.single()
        assertEquals("Malformed", roomMessage.message)
        assertNotNull(roomMessage.id)
        assertTrue(roomMessage.attachments.isEmpty())
    }

    private class RecordingEventHandler : EventHandler {
        val roomMessages = mutableListOf<Message>()
        val ownMessages = mutableListOf<Message>()

        override fun handleRoomMessage(channel: Channel, user: User, message: Message): List<OutgoingMessage> {
            roomMessages.add(message)
            return emptyList()
        }

        override fun handleOwnMessage(channel: Channel, user: User, message: Message): List<OutgoingMessage> {
            ownMessages.add(message)
            return emptyList()
        }

        override fun botInitialized() = Unit
    }
}
