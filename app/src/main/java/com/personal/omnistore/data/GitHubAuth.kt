package com.personal.omnistore.data

import com.google.gson.JsonParser
import java.io.IOException
import kotlinx.coroutines.delay

/** GitHub's device flow: the user types a short code on github.com and the app receives a token. */
class GitHubAuth(private val http: Http) {
    data class DeviceCode(
        val clientId: String,
        val deviceCode: String,
        val userCode: String,
        val verificationUrl: String,
        val expiresAt: Long,
        val intervalSeconds: Long,
    )

    private suspend fun post(url: String, form: Map<String, String>): Map<String, String> {
        val reply = http.reply(url, mapOf("Accept" to "application/json"), form)
        val json = runCatching { JsonParser.parseString(reply.body).asJsonObject }.getOrNull()
            ?: throw IOException("GitHub sign-in failed (HTTP ${reply.code}). Check the client ID.")
        return json.entrySet().filter { it.value.isJsonPrimitive }.associate { it.key to it.value.asString }
    }

    suspend fun start(clientId: String): DeviceCode {
        val reply = post("https://github.com/login/device/code", mapOf("client_id" to clientId))
        val deviceCode = reply["device_code"] ?: throw IOException(explain(reply["error"]))
        return DeviceCode(
            clientId = clientId,
            deviceCode = deviceCode,
            userCode = requireNotNull(reply["user_code"]),
            verificationUrl = reply["verification_uri"] ?: "https://github.com/login/device",
            expiresAt = System.currentTimeMillis() + (reply["expires_in"]?.toLongOrNull() ?: 900L) * 1000,
            intervalSeconds = reply["interval"]?.toLongOrNull() ?: 5L,
        )
    }

    /** Waits until the user approves the code, then returns the access token. */
    suspend fun awaitToken(code: DeviceCode): String {
        var interval = code.intervalSeconds
        while (System.currentTimeMillis() < code.expiresAt) {
            delay(interval * 1000)
            val reply = try {
                post(
                    "https://github.com/login/oauth/access_token",
                    mapOf(
                        "client_id" to code.clientId,
                        "device_code" to code.deviceCode,
                        "grant_type" to "urn:ietf:params:oauth:grant-type:device_code",
                    ),
                )
            } catch (_: IOException) {
                // The network often drops briefly while switching to the browser.
                continue
            }
            reply["access_token"]?.let { return it }
            when (val error = reply["error"]) {
                "authorization_pending" -> Unit
                "slow_down" -> interval += 5
                else -> throw IOException(explain(error))
            }
        }
        throw IOException(explain("expired_token"))
    }

    private fun explain(error: String?): String = when (error) {
        "device_flow_disabled" -> "Tick \"Enable Device Flow\" in your GitHub OAuth app settings"
        "incorrect_client_credentials", "Not Found" -> "GitHub does not recognise that client ID"
        "access_denied" -> "GitHub sign-in was cancelled"
        "expired_token" -> "The code expired. Start the sign-in again."
        else -> "GitHub sign-in failed: ${error ?: "unknown error"}"
    }
}
