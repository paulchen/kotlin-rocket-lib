package at.rueckgr.kotlin.rocketbot

import org.apache.logging.log4j.Level
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.core.LogEvent
import org.apache.logging.log4j.core.Logger
import org.apache.logging.log4j.core.appender.AbstractAppender
import org.apache.logging.log4j.core.config.Property
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class WebserviceBindAddressTest {
    private val validator = object : WebserviceUserValidator {
        override fun validate(username: String, password: String) = false
    }

    @Test
    fun `old constructors default to IPv4 loopback without warning`() {
        val config = BotConfiguration("chat.example.org", "bot", "", emptyList(), "bot-id", 0, false)
        assertEquals("127.0.0.1", config.webserviceBindAddress)
        val events = startupEvents(Webservice(0, validator, StatusService()))
        assertTrue(events.any { it.message.formattedMessage.contains("127.0.0.1") })
        assertTrue(events.none { it.level == Level.WARN })
    }

    @Test
    fun `wildcard binding warns about Basic credentials`() {
        val events = startupEvents(Webservice(0, validator, StatusService(), "0.0.0.0"))
        val warning = events.single { it.level == Level.WARN }.message.formattedMessage
        assertTrue(warning.contains("0.0.0.0"))
        assertTrue(warning.contains("Basic credentials"))
    }

    @Test
    fun `blank bind address is rejected`() {
        assertFailsWith<IllegalArgumentException> { Webservice(0, validator, StatusService(), " ").start() }
    }

    private fun startupEvents(server: Webservice): List<LogEvent> {
        val events = mutableListOf<LogEvent>()
        val appender = object : AbstractAppender("webservice-test", null, null, false, Property.EMPTY_ARRAY) {
            override fun append(event: LogEvent) {
                events += event.toImmutable()
            }
        }
        val logger = LogManager.getLogger(Webservice::class.java) as Logger
        val previousLevel = logger.level
        appender.start()
        logger.addAppender(appender)
        logger.level = Level.INFO
        try {
            server.start()
            return events.toList()
        } finally {
            logger.removeAppender(appender)
            logger.level = previousLevel
            appender.stop()
            server.stop()
        }
    }
}
