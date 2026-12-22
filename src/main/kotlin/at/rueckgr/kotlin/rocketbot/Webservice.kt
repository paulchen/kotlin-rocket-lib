package at.rueckgr.kotlin.rocketbot

import at.rueckgr.kotlin.rocketbot.util.Logging
import at.rueckgr.kotlin.rocketbot.util.MessageHelper
import at.rueckgr.kotlin.rocketbot.util.logger
import com.fasterxml.jackson.databind.SerializationFeature
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.http.*
import io.ktor.serialization.jackson.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import org.apache.commons.lang3.StringUtils
import java.net.InetAddress


@Suppress("ExtractKtorModule")
class Webservice @JvmOverloads constructor(
    private val webserverPort: Int,
    private val webserviceUserValidator: WebserviceUserValidator,
    private val statusService: StatusService,
    private val bindAddress: String = BotConfiguration.DEFAULT_WEBSERVICE_BIND_ADDRESS,
) : Logging {
    private var engine: EmbeddedServer<NettyApplicationEngine, NettyApplicationEngine.Configuration>? = null

    fun start() {
        require(bindAddress.isNotBlank()) { "Webservice bind address must not be blank" }
        val address = InetAddress.getByName(bindAddress)
        logger().info("Starting webserver on {} port {}", address.hostAddress, webserverPort)
        if (!address.isLoopbackAddress) {
            logger().warn(
                "Binding HTTP webservice to non-loopback address {} on port {}. " +
                    "Restrict network access and use a TLS reverse proxy to protect Basic credentials.",
                address.hostAddress, webserverPort,
            )
        }

        engine = embeddedServer(Netty, port = webserverPort, host = address.hostAddress) {
            install(ContentNegotiation) {
                jackson {
                    findAndRegisterModules()
                    configure(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS, false)
                }
            }
            install(Authentication) {
                basic(name = "basic-auth") {
                    realm = "kotlin-rocket-bot"
                    validate { credentials -> verifyCredentials(credentials) }
                }
            }
            routing {
                route("/status") {
                    get {
                        call.respond(statusService.getStatus())
                    }
                }
                authenticate("basic-auth") {
                    route("/message") {
                        post {
                            val message = call.receive<MessageQueueItem>()

                            logger().debug("Received message via webservice: {}", message)
                            val (validationMessage, validatedMessage) = MessageHelper.instance.validateMessage(message)
                            if (StringUtils.isNotBlank(validationMessage)) {
                                call.respondText(validationMessage, status = HttpStatusCode.BadRequest)
                            }
                            else {
                                Bot.outgoingMessageQueue.add(validatedMessage)
                                call.respondText("Message submitted successfully", status = HttpStatusCode.Created)
                            }
                        }
                    }
                }
            }
        }.start(wait = false)
    }

    fun stop() {
        logger().info("Stopping webserver")

        engine?.stop(100L, 100L)
    }

    private fun verifyCredentials(credentials: UserPasswordCredential): UserIdPrincipal? =
        when (webserviceUserValidator.validate(credentials.name, credentials.password)) {
            true -> UserIdPrincipal(credentials.name)
            false -> null
        }
}
