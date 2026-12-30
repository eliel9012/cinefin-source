package meulab.cinelume.core

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

object ServerAddress {
    /**
     * Turns what a person types into base URLs to try, best first. Without a scheme we try https,
     * then http on Jellyfin's default port, then plain http.
     */
    fun candidates(input: String): List<String> {
        val text = input.trim().trimEnd('/')
        if (text.isEmpty() || text.any { it.isWhitespace() }) return emptyList()
        val lower = text.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://")) return listOfNotNull(clean(text))
        if ("://" in text) return emptyList()
        val https = clean("https://$text")
        val http = clean("http://$text")
        val hasPort = Regex("^(\\[[^]]+]|[^:/]+):\\d+").containsMatchIn(text)
        val defaultPort = if (hasPort) null else http?.toHttpUrlOrNull()?.newBuilder()?.port(8096)?.build()?.toString()?.trimEnd('/')
        return listOfNotNull(https, defaultPort, http).distinct()
    }

    fun isCleartext(server: String) = server.startsWith("http://")

    private fun clean(url: String): String? {
        val parsed = url.toHttpUrlOrNull() ?: return null
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return null
        return parsed.newBuilder().query(null).fragment(null).build().toString().trimEnd('/').removeSuffix("/web")
    }
}
