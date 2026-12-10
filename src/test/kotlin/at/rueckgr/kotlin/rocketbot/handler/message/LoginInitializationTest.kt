package at.rueckgr.kotlin.rocketbot.handler.message

import at.rueckgr.kotlin.rocketbot.Bot
import at.rueckgr.kotlin.rocketbot.BotConfiguration
import at.rueckgr.kotlin.rocketbot.EventHandler
import at.rueckgr.kotlin.rocketbot.exception.LoginException
import at.rueckgr.kotlin.rocketbot.exception.loginStep
import com.fasterxml.jackson.databind.ObjectMapper
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

class LoginInitializationTest {
    @Test
    fun `incomplete resume response preserves both credentials`() {
        val events = object : EventHandler {
            override fun handleRoomMessage(channel: EventHandler.Channel, user: EventHandler.User, message: EventHandler.Message) = error("Unexpected message")
            override fun handleOwnMessage(channel: EventHandler.Channel, user: EventHandler.User, message: EventHandler.Message) = error("Unexpected message")
            override fun botInitialized() = error("Unexpected initialization")
        }
        val config = BotConfiguration("chat.example.org", "bot", "", emptyList(), "bot-id", 0, false)
        val handler = ResultMessageHandler(events, config)
        val oldUserId = Bot.userId
        val oldToken = Bot.authToken
        try {
            val response = ObjectMapper().readTree("""{"id":"login-initial","result":{"id":"new-user","token":" "}}""")
            assertFailsWith<LoginException> { handler.handleMessage(response) }
            assertEquals(oldUserId, Bot.userId)
            assertEquals(oldToken, Bot.authToken)
        }
        finally {
            Bot.userId = oldUserId
            Bot.authToken = oldToken
        }
    }

    @Test
    fun `startup request failures trigger login recovery while cancellation propagates`() {
        assertFailsWith<LoginException> { loginStep("REST login failed") { throw IOException() } }
        val cancellation = CancellationException("Test cancelled")
        assertSame(cancellation, assertFailsWith<CancellationException> {
            loginStep("Failed to load rooms during login") { throw cancellation }
        })
    }
}
