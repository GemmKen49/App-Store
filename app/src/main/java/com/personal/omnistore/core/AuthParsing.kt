package com.personal.omnistore.core

object AuthParsing {
    /** Finds Google's one-time token in a Cookie header string. */
    fun oauthToken(cookies: String?): String? = cookies
        ?.split(';')
        ?.map { it.trim() }
        ?.firstOrNull { it.startsWith("oauth_token=") }
        ?.substringAfter('=')
        ?.takeIf { it.startsWith("oauth2_4/") }

    /** Google's auth endpoint answers with one key=value pair per line. */
    fun keyValues(body: String): Map<String, String> = body
        .lineSequence()
        .filter { '=' in it }
        .associate { it.substringBefore('=').trim() to it.substringAfter('=').trim() }
}
