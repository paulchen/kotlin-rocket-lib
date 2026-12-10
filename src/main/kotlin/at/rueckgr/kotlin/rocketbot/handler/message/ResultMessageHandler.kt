package at.rueckgr.kotlin.rocketbot.handler.message

import at.rueckgr.kotlin.rocketbot.Bot
import at.rueckgr.kotlin.rocketbot.BotConfiguration
import at.rueckgr.kotlin.rocketbot.EventHandler
import at.rueckgr.kotlin.rocketbot.exception.LoginException
import at.rueckgr.kotlin.rocketbot.util.Logging
import at.rueckgr.kotlin.rocketbot.util.RestApiClient
import at.rueckgr.kotlin.rocketbot.util.logger
import at.rueckgr.kotlin.rocketbot.websocket.SubscribeMessage
import com.fasterxml.jackson.databind.JsonNode

@Suppress("unused")
class ResultMessageHandler(eventHandler: EventHandler, botConfiguration: BotConfiguration)
        : AbstractMessageHandler(eventHandler, botConfiguration), Logging {
    override fun getHandledMessage() = "result"

    override fun handleMessage(data: JsonNode) = when (val id = data.get("id")?.textValue()) {
        "login-initial" -> handleLoginInitial(data)
        else -> {
            logger().debug("Ignoring message with id {}", id)
            emptyArray()
        }
    }

    private fun handleLoginInitial(data: JsonNode): Array<Any> {
        if (data.has("error")) {
            throw LoginException(data.get("error")?.get("message")?.textValue() ?: "Unknown error")
        }
        val userId = data.get("result").get("id").textValue()

        Bot.userId = userId
        Bot.authToken = data.get("result").get("token").textValue()

        val api = RestApiClient(botConfiguration.host)
        val roomSubscriptions = api.getRooms().mapNotNull { room ->
            Bot.subscriptionService.handleSubscription(room.id, room.name, room.type, room.timestamp)
        }
        api.updateStatus()
        eventHandler.botInitialized()

        return arrayOf(
            SubscribeMessage(id = "subscribe-stream-notify-user-rooms", name = "stream-notify-user", params = arrayOf("$userId/rooms-changed", false)),
            SubscribeMessage(id = "subscribe-stream-notify-user-subscriptions", name = "stream-notify-user", params = arrayOf("$userId/subscriptions-changed", false)),
            *roomSubscriptions.toTypedArray(),
        )
    }
}
