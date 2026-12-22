package at.rueckgr.kotlin.rocketbot

data class BotConfiguration @JvmOverloads constructor(
    val host: String,
    val username: String,
    val password: String,
    val ignoredChannels: List<String>,
    val botId: String,
    val webservicePort: Int,
    val logRequests: Boolean,
    val webserviceBindAddress: String = DEFAULT_WEBSERVICE_BIND_ADDRESS,
) {
    companion object {
        const val DEFAULT_WEBSERVICE_BIND_ADDRESS = "127.0.0.1"
    }
}
