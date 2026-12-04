package com.jackderganove.drift.search

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class InputResolverTest {
    private val resolver = InputResolver(language = "de")

    private fun url(input: String) = resolver.resolve(input)!!.url

    @Test
    fun `plain domains become https urls`() {
        assertEquals("https://example.com", url("example.com"))
        assertEquals("https://github.com/jackderganove-sudo", url("github.com/jackderganove-sudo"))
        assertEquals("https://sub.domain.co.uk/a?b=c#d", url("sub.domain.co.uk/a?b=c#d"))
        assertEquals("https://example.com:8443/x", url("example.com:8443/x"))
    }

    @Test
    fun `local addresses use http`() {
        assertEquals("http://localhost:8080", url("localhost:8080"))
        assertEquals("http://192.168.1.10/admin", url("192.168.1.10/admin"))
    }

    @Test
    fun `explicit schemes are kept`() {
        assertEquals("http://example.com", url("http://example.com"))
        assertEquals("about:config", url("about:config"))
        assertEquals("moz-extension://abc/dashboard.html", url("moz-extension://abc/dashboard.html"))
    }

    @Test
    fun `everything else is a search with the default engine`() {
        val r = resolver.resolve("wie wird das wetter")
        assertIs<Resolution.Search>(r)
        assertEquals("https://duckduckgo.com/?q=wie%20wird%20das%20wetter", r.url)
        assertIs<Resolution.Search>(resolver.resolve("kotlin"))
        assertIs<Resolution.Search>(resolver.resolve("foo.bar123"))
        assertIs<Resolution.Search>(resolver.resolve("999.1.1.1"))
        assertIs<Resolution.Search>(resolver.resolve("c++"))
    }

    @Test
    fun `search engine is configurable`() {
        val google = InputResolver(engine = SearchEngine.byId("google"))
        assertEquals("https://www.google.com/search?q=a%26b", google.resolve("a&b")!!.url)
    }

    @Test
    fun `bangs resolve offline at start or end`() {
        assertEquals("https://www.youtube.com/results?search_query=lofi%20beats", url("!yt lofi beats"))
        assertEquals("https://www.youtube.com/results?search_query=lofi%20beats", url("lofi beats !yt"))
        assertEquals("https://de.wikipedia.org/w/index.php?search=Berlin", url("!w Berlin"))
        assertEquals("https://github.com/search?q=geckoview", url("!GH geckoview"))
    }

    @Test
    fun `required bangs exist`() {
        for (t in listOf("g", "w", "yt", "gh", "r", "a", "maps", "dd")) {
            assertIs<Resolution.BangSearch>(resolver.resolve("!$t test"), "!$t missing")
        }
    }

    @Test
    fun `bare bang opens the home page`() {
        assertEquals("https://github.com/", url("!gh"))
    }

    @Test
    fun `unknown bang is a normal search`() {
        assertIs<Resolution.Search>(resolver.resolve("!doesnotexist test"))
    }

    @Test
    fun `custom bangs override and extend`() {
        val custom = InputResolver(
            bangs = BangRegistry(listOf(Bang("g", "Mein G", "https://g.example/?q={q}", "https://g.example/"),
                Bang("drift", "Drift", "https://d.example/{q}", "https://d.example/"))),
        )
        assertEquals("https://g.example/?q=x", custom.resolve("!g x")!!.url)
        assertEquals("https://d.example/hi", custom.resolve("!drift hi")!!.url)
    }

    @Test
    fun `pending bang hint`() {
        assertEquals("YouTube", resolver.pendingBang("!yt ")?.name)
        assertNull(resolver.pendingBang("youtube"))
    }

    @Test
    fun `blank input resolves to nothing`() {
        assertNull(resolver.resolve("   "))
    }
}
