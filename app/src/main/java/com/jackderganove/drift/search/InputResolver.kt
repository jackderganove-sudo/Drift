package com.jackderganove.drift.search

import java.net.URLEncoder

data class SearchEngine(val id: String, val name: String, val template: String) {
    fun urlFor(query: String): String = template.replace("{q}", encode(query))

    companion object {
        val DuckDuckGo = SearchEngine("duckduckgo", "DuckDuckGo", "https://duckduckgo.com/?q={q}")
        val builtIn = listOf(
            DuckDuckGo,
            SearchEngine("google", "Google", "https://www.google.com/search?q={q}"),
            SearchEngine("startpage", "Startpage", "https://www.startpage.com/do/search?q={q}"),
            SearchEngine("brave", "Brave Search", "https://search.brave.com/search?q={q}"),
            SearchEngine("ecosia", "Ecosia", "https://www.ecosia.org/search?q={q}"),
            SearchEngine("kagi", "Kagi", "https://kagi.com/search?q={q}"),
            SearchEngine("bing", "Bing", "https://www.bing.com/search?q={q}"),
        )

        fun byId(id: String): SearchEngine = builtIn.firstOrNull { it.id == id } ?: DuckDuckGo
    }
}

internal fun encode(text: String): String = URLEncoder.encode(text, Charsets.UTF_8).replace("+", "%20")

/** What the address bar should do with the typed text. */
sealed interface Resolution {
    val url: String

    data class Url(override val url: String) : Resolution
    data class Search(override val url: String, val engine: String) : Resolution
    data class BangSearch(override val url: String, val bang: Bang, val query: String) : Resolution
}

/**
 * Decides "URL or search?" and resolves !bangs – all locally, without any network request.
 */
class InputResolver(
    private val engine: SearchEngine = SearchEngine.DuckDuckGo,
    private val bangs: BangRegistry = BangRegistry(),
    private val language: String = "en",
) {
    fun resolve(rawInput: String): Resolution? {
        val input = rawInput.trim()
        if (input.isEmpty()) return null

        resolveBang(input)?.let { return it }
        looksLikeUrl(input)?.let { return Resolution.Url(it) }
        return Resolution.Search(engine.urlFor(input), engine.name)
    }

    /** The bang the user is currently typing, for the hint chip in the address bar. */
    fun pendingBang(rawInput: String): Bang? = findBangToken(rawInput.trim())?.first

    private fun findBangToken(input: String): Pair<Bang, String>? {
        val tokens = input.split(Regex("\\s+"))
        // Helium/DDG style: the bang may be the first or the last word ("!yt cats", "cats !yt")
        val candidates = listOfNotNull(tokens.firstOrNull(), tokens.lastOrNull().takeIf { tokens.size > 1 })
        for (token in candidates) {
            if (token.length < 2 || !token.startsWith("!")) continue
            val bang = bangs.find(token.substring(1)) ?: continue
            val query = input.replaceFirst(token, "").trim().replace(Regex("\\s+"), " ")
            return bang to query
        }
        return null
    }

    private fun resolveBang(input: String): Resolution.BangSearch? {
        val (bang, query) = findBangToken(input) ?: return null
        val url = if (query.isEmpty()) {
            bang.home
        } else {
            bang.template.replace("{q}", encode(query))
        }.replace("{lang}", language)
        return Resolution.BangSearch(url, bang, query)
    }

    companion object {
        private val SCHEME = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")
        private val KNOWN_SCHEMES = setOf(
            "http", "https", "about", "file", "data", "moz-extension", "view-source", "resource", "blob",
        )
        private val IPV4 = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")
        private val HOST_LABEL = Regex("^[a-zA-Z0-9]([a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?$")
        private val TLD = Regex("^(xn--[a-zA-Z0-9-]{2,59}|[a-zA-Z]{2,24})$")

        /** Returns a loadable URL if [input] is meant as an address, otherwise null. */
        fun looksLikeUrl(input: String): String? {
            if (input.any { it.isWhitespace() }) return null

            val schemeMatch = SCHEME.find(input)
            if (schemeMatch != null) {
                val scheme = schemeMatch.value.dropLast(1).lowercase()
                if (scheme in KNOWN_SCHEMES) return input
                // "localhost:8080" or "example.com:443/path" parse as a scheme – fall through to host check
            }

            val hostPart = input.substringBefore('/').substringBefore('?').substringBefore('#')
            val host = hostPart.substringAfterLast('@').let { h ->
                // strip port
                val colon = h.lastIndexOf(':')
                if (colon > 0 && h.substring(colon + 1).all(Char::isDigit)) h.substring(0, colon) else h
            }
            if (hostPart.contains(':') && !hostPart.substringAfterLast(':').all(Char::isDigit)) return null

            val isHost = when {
                host.equals("localhost", ignoreCase = true) -> true
                IPV4.matches(host) -> host.split('.').all { it.toInt() in 0..255 }
                else -> {
                    val labels = host.split('.')
                    labels.size >= 2 && labels.all { HOST_LABEL.matches(it) } && TLD.matches(labels.last())
                }
            }
            if (!isHost) return null
            val scheme = if (host.equals("localhost", true) || IPV4.matches(host)) "http" else "https"
            return "$scheme://$input"
        }
    }
}
