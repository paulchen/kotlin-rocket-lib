package at.rueckgr.kotlin.rocketbot.handler.message

import at.rueckgr.kotlin.rocketbot.Bot
import at.rueckgr.kotlin.rocketbot.BotConfiguration
import at.rueckgr.kotlin.rocketbot.EventHandler
import at.rueckgr.kotlin.rocketbot.exception.LoginException
import at.rueckgr.kotlin.rocketbot.exception.loginStep
import at.rueckgr.kotlin.rocketbot.util.Logging
import at.rueckgr.kotlin.rocketbot.util.RestApiClient
import at.rueckgr.kotlin.rocketbot.util.logger
import at.rueckgr.kotlin.rocketbot.websocket.SubscribeMessage
import at.rueckgr.kotlin.rocketbot.websocket.ResumeLoginMessage
import com.fasterxml.jackson.databind.JsonNode

@Suppress("unused")
class ResultMessageHandler(eventHandler: EventHandler, botConfiguration: BotConfiguration)
        : AbstractMessageHandler(eventHandler, botConfiguration), Logging {
    override fun getHandledMessage() = "result"

    override fun handleMessage(data: JsonNode) = when (val id = data.get("id")?.textValue()) {
        ResumeLoginMessage.ID -> handleLoginInitial(data)
        else -> {
            logger().debug("Ignoring message with id {}", id)
            emptyArray()
        }
    }

    private fun handleLoginInitial(data: JsonNode): Array<Any> {
        if (data.has("error")) {
            throw LoginException(data.get("error")?.get("message")?.textValue() ?: "Unknown error")
        }
        val result = data.path("result")
        val userId = result.path("id").textValue()
        val token = result.path("token").textValue()
        if (userId.isNullOrBlank() || token.isNullOrBlank()) {
            throw LoginException("Missing credentials in WebSocket login response")
        }

        Bot.userId = userId
        Bot.authToken = token

        val api = RestApiClient(botConfiguration.host)
        val rooms = loginStep("Failed to load rooms during login") { api.getRooms() }
        val roomSubscriptions = rooms.mapNotNull { room ->
            Bot.subscriptionService.handleSubscription(room.id, room.name, room.type, room.timestamp)
        }
        loginStep("Failed to update status during login") { api.updateStatus() }
        eventHandler.botInitialized()

        return arrayOf(
            SubscribeMessage(id = "subscribe-stream-notify-user-rooms", name = "stream-notify-user", params = arrayOf("$userId/rooms-changed", false)),
            SubscribeMessage(id = "subscribe-stream-notify-user-subscriptions", name = "stream-notify-user", params = arrayOf("$userId/subscriptions-changed", false)),
            *roomSubscriptions.toTypedArray(),
        )
    }
}
