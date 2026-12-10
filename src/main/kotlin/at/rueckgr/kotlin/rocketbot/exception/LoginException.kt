package at.rueckgr.kotlin.rocketbot.exception

import kotlinx.coroutines.CancellationException

class LoginException(message: String) : Exception(message)

internal inline fun <T> loginStep(description: String, action: () -> T): T {
    try {
        return action()
    }
    catch (e: CancellationException) {
        throw e
    }
    catch (e: LoginException) {
        throw e
    }
    catch (e: Exception) {
        // HTTP and decoding exceptions can contain sensitive response data.
        throw LoginException("$description (${e.javaClass.simpleName})")
    }
}
