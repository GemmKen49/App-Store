package com.personal.omnistore.data

import com.personal.omnistore.core.AuthParsing
import java.io.IOException
import java.net.URL
import java.net.URLEncoder
import java.security.SecureRandom
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Exchanges the one-time token from Google's sign-in page for a long-lived AAS token.
 * No Google services are needed on the phone. Parameters follow the open-source gpsoauth project.
 */
class GoogleAuth {
    suspend fun exchange(email: String, oauthToken: String): String = withContext(Dispatchers.IO) {
        val form = mapOf(
            "accountType" to "HOSTED_OR_GOOGLE",
            "Email" to email,
            "has_permission" to "1",
            "add_account" to "1",
            "ACCESS_TOKEN" to "1",
            "Token" to oauthToken,
            "service" to "ac2dm",
            "source" to "android",
            "androidId" to randomAndroidId(),
            "device_country" to "us",
            "operatorCountry" to "us",
            "lang" to "en",
            "sdk_version" to "17",
            "google_play_services_version" to "240913000",
            "client_sig" to CLIENT_SIGNATURE,
            "callerSig" to CLIENT_SIGNATURE,
            "droidguard_results" to "dummy123",
        ).entries.joinToString("&") { (name, value) -> "$name=${URLEncoder.encode(value, "UTF-8")}" }

        val connection = URL(ENDPOINT).openConnection() as HttpsURLConnection
        try {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.connectTimeout = 20_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            connection.setRequestProperty("Accept-Encoding", "identity")
            connection.setRequestProperty("User-Agent", "GoogleAuth/1.4")
            connection.outputStream.use { it.write(form.toByteArray()) }
            val code = connection.responseCode
            val stream = if (code < 400) connection.inputStream else connection.errorStream
            val values = AuthParsing.keyValues(stream?.bufferedReader()?.use { it.readText() }.orEmpty())
            // The body holds secrets, so only Google's error code is ever shown.
            values["Token"] ?: throw IOException(
                "Google refused the sign-in (${values["Error"] ?: "HTTP $code"}). Check the email and try again.",
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun randomAndroidId(): String {
        val bytes = ByteArray(8).also { SecureRandom().nextBytes(it) }
        return bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private companion object {
        const val ENDPOINT = "https://android.clients.google.com/auth"
        const val CLIENT_SIGNATURE = "38918a453d07199354f8b19af05ec6562ced5788"
    }
}
