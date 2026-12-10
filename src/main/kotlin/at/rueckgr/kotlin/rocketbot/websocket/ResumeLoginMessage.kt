package at.rueckgr.kotlin.rocketbot.websocket

internal class ResumeLoginMessage(token: String) {
    val msg = "method"
    val method = "login"
    val id = ID
    val params = listOf(mapOf("resume" to token))

    companion object {
        const val ID = "login-initial"
    }
}
