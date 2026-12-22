package at.rueckgr.kotlin.rocketbot

import at.rueckgr.kotlin.rocketbot.exception.LoginException
import at.rueckgr.kotlin.rocketbot.handler.message.AbstractMessageHandler
import at.rueckgr.kotlin.rocketbot.util.Logging
import at.rueckgr.kotlin.rocketbot.util.ReconnectWaitService
import at.rueckgr.kotlin.rocketbot.util.RestApiClient
import at.rueckgr.kotlin.rocketbot.util.logger
import at.rueckgr.kotlin.rocketbot.websocket.ConnectMessage
import at.rueckgr.kotlin.rocketbot.websocket.ResumeLoginMessage
import com.fasterxml.jackson.databind.ObjectMapper
import io.ktor.client.*
import io.ktor.client.engine.cio.*
import io.ktor.client.plugins.logging.*
import io.ktor.client.plugins.websocket.*
import io.ktor.http.*
import io.ktor.websocket.*
import kotlinx.coroutines.*
import org.reflections.Reflections
import java.time.LocalDateTime
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.time.measureTime


class Bot(private val botConfiguration: BotConfiguration,
          private val eventHandler: EventHandler,
          private val webserviceUserValidator: WebserviceUserValidator,
          private val healthChecker: HealthChecker) : Logging {
    companion object {
        val outgoingMessageQueue = ArrayBlockingQueue<MessageQueueItem>(10)
        val subscriptionService = SubscriptionService()
        val statusService = StatusService()
        var userId: String? = null
        var authToken: String? = null
        var host: String = ""
    }

    fun start() {
        statusService.healthChecker = this.healthChecker
        statusService.startDate = LocalDateTime.now()

        host = botConfiguration.host

        logger().info(
            "Configuration: host={}, username={}, ignoredChannels={}, webservicePort={}",
            botConfiguration.host, botConfiguration.username, botConfiguration.ignoredChannels, botConfiguration.webservicePort
        )

        val webservice = Webservice(
            botConfiguration.webservicePort, webserviceUserValidator, statusService,
            bindAddress = botConfiguration.webserviceBindAddress,
        )
        try {
            webservice.start()
        }
        catch (e: Exception) {
            logger().error("Error while creating webservice", e)
            return
        }
        runBlocking { runWebsocketClient() }

        logger().debug("Shutting down bot")
        webservice.stop()
    }

    private suspend fun runWebsocketClient() {
        while (true) {
            try {
                val client = HttpClient(CIO) {
                    install(WebSockets)
                    if (botConfiguration.logRequests) {
                        install(Logging) {
                            logger = Logger.DEFAULT
                            level = LogLevel.INFO
                        }
                    }
                }
                client.wss(
                    method = HttpMethod.Get,
                    host = botConfiguration.host,
                    path = "/websocket"
                ) {
                    try {
                        val messageOutputRoutine = async { receiveMessages() }
                        val userInputRoutine = async { sendMessage(ConnectMessage()) }
                        val webserviceMessageRoutine = async { waitForWebserviceInput() }

                        userInputRoutine.await()
                        messageOutputRoutine.await()
                        webserviceMessageRoutine.cancelAndJoin()
                    }
                    catch (e: CancellationException) {
                        throw e
                    }
                    catch (e: Exception) {
                        logger().error("Websocket error", e)
                    }
                }
            }
            catch (e: CancellationException) {
                throw e
            }
            catch (e: Exception) {
                logger().error("Error during (re)connect", e)
            }

            ReconnectWaitService.instance.wait()

            logger().info("Websocket closed, trying to reconnect")

            // we must clear the list of all channels
            // to ensure that upon reconnect, the bot
            // will properly re-subscribe to all channels
            subscriptionService.reset()
        }
    }

    private suspend fun DefaultClientWebSocketSession.waitForWebserviceInput() {
        withContext(Dispatchers.IO) {
            val api = RestApiClient(botConfiguration.host)
            while (isActive) {
                val outgoingMessage = outgoingMessageQueue.poll(5, TimeUnit.SECONDS) ?: continue
                api.sendMessage(outgoingMessage)

                Thread.sleep(1000L)
            }
        }
    }

    private suspend fun DefaultClientWebSocketSession.sendMessage(message: Any) {
        // TODO implement token refresh

        val jsonMessage = ObjectMapper().writeValueAsString(message)
        if (message is ResumeLoginMessage) {
            logger().debug("Sending WebSocket login")
        }
        else {
            logger().debug("Outgoing message: {}", jsonMessage)
        }
        send(Frame.Text(jsonMessage))
    }

    private suspend fun DefaultClientWebSocketSession.receiveMessages() {
        val handlers = Reflections(AbstractMessageHandler::class.java.packageName)
            .getSubTypesOf(AbstractMessageHandler::class.java)
            .map {
                it
                    .getDeclaredConstructor(EventHandler::class.java, BotConfiguration::class.java)
                    .newInstance(eventHandler, botConfiguration)
            }
            .associateBy { it.getHandledMessage() }


        try {
            for (message in incoming) {
                launch {
                    val duration = measureTime {
                        if (message !is Frame.Text) {
                            return@measureTime
                        }
                        val text = message.readText()
                        val data = ObjectMapper().readTree(text)
                        if (data.path("id").asText() == ResumeLoginMessage.ID) {
                            logger().debug("Received WebSocket login response")
                        }
                        else {
                            logger().debug("Incoming message: {}", text)
                        }
                        val messageType = data.get("msg")?.textValue() ?: return@measureTime
                        if (messageType !in handlers) {
                            logger().info("Unknown message type \"{}\", ignoring message", messageType)
                            return@measureTime
                        }

                        try {
                            handlers[messageType]
                                ?.handleMessage(data)
                                ?.forEach { sendMessage(it) }
                        }
                        catch (e: CancellationException) {
                            throw e
                        }
                        catch (e: LoginException) {
                            logger().error(e.message, e)
                            close(CloseReason(CloseReason.Codes.NORMAL, "Bot initialization failed"))
                        }
                        catch (e: Exception) {
                            logger().error(e.message, e)
                        }
                    }
                    logger().info("Elapsed time for processing incoming message: {} ms", duration.inWholeMilliseconds)
                }
            }

            logger().info("Websocket closed by server")
        }
        catch (e: CancellationException) {
            throw e
        }
        catch (e: Exception) {
            logger().error("Error while receiving", e)
        }
    }
}

data class MessageQueueItem(
    val roomId: String?,
    val roomName: String?,
    val message: String,
    val parentMessageId: String? = null,
    val emoji: String? = null,
    val username: String? = null
)
