package at.rueckgr.kotlin.rocketbot.handler.message

import at.rueckgr.kotlin.rocketbot.BotConfiguration
import at.rueckgr.kotlin.rocketbot.EventHandler
import at.rueckgr.kotlin.rocketbot.exception.loginStep
import at.rueckgr.kotlin.rocketbot.util.ReconnectWaitService
import at.rueckgr.kotlin.rocketbot.util.RestApiClient
import at.rueckgr.kotlin.rocketbot.websocket.ResumeLoginMessage
import com.fasterxml.jackson.databind.JsonNode

@Suppress("unused")
class ConnectedMessageHandler(eventHandler: EventHandler, botConfiguration: BotConfiguration)
        : AbstractMessageHandler(eventHandler, botConfiguration) {
    override fun getHandledMessage() = "connected"

    override fun handleMessage(data: JsonNode): Array<Any> {
        ReconnectWaitService.instance.resetWaitingTime()
        PingMessageHandler.updateLastPing()

        val login = loginStep("REST login failed") {
            RestApiClient(botConfiguration.host).login(botConfiguration.username, botConfiguration.password)
        }
        return arrayOf(ResumeLoginMessage(login.authToken))
    }
}
