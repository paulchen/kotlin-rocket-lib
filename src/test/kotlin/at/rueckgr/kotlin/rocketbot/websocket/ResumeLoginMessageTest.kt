package at.rueckgr.kotlin.rocketbot.websocket

import com.fasterxml.jackson.databind.ObjectMapper
import kotlin.test.Test
import kotlin.test.assertEquals

class ResumeLoginMessageTest {
    @Test
    fun `websocket login resumes with the REST token`() {
        val mapper = ObjectMapper()
        val frame = mapper.writeValueAsString(ResumeLoginMessage("test-token"))
        assertEquals(
            mapper.readTree("""{"msg":"method","method":"login","id":"login-initial","params":[{"resume":"test-token"}]}"""),
            mapper.readTree(frame),
        )
    }
}
