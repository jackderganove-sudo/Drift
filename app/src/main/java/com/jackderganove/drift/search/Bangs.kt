package com.jackderganove.drift.search

import kotlinx.serialization.Serializable

/**
 * A !bang shortcut, resolved fully offline (no request to DuckDuckGo or anyone else).
 *
 * [template] contains `{q}` for the URL-encoded query; [home] is opened for a bare bang ("!gh").
 * `{lang}` in either is replaced by the device language (e.g. "de").
 */
@Serializable
data class Bang(
    val trigger: String,
    val name: String,
    val template: String,
    val home: String,
)

object BuiltInBangs {
    val all: List<Bang> = listOf(
        // Required set
        Bang("g", "Google", "https://www.google.com/search?q={q}", "https://www.google.com/"),
        Bang("w", "Wikipedia", "https://{lang}.wikipedia.org/w/index.php?search={q}", "https://{lang}.wikipedia.org/"),
        Bang("yt", "YouTube", "https://www.youtube.com/results?search_query={q}", "https://www.youtube.com/"),
        Bang("gh", "GitHub", "https://github.com/search?q={q}", "https://github.com/"),
        Bang("r", "Reddit", "https://www.reddit.com/search/?q={q}", "https://www.reddit.com/"),
        Bang("a", "Amazon", "https://www.amazon.de/s?k={q}", "https://www.amazon.de/"),
        Bang("maps", "Google Maps", "https://www.google.com/maps/search/{q}", "https://www.google.com/maps"),
        Bang("dd", "DuckDuckGo", "https://duckduckgo.com/?q={q}", "https://duckduckgo.com/"),
        // Search engines
        Bang("ddg", "DuckDuckGo", "https://duckduckgo.com/?q={q}", "https://duckduckgo.com/"),
        Bang("gi", "Google Bilder", "https://www.google.com/search?tbm=isch&q={q}", "https://images.google.com/"),
        Bang("b", "Bing", "https://www.bing.com/search?q={q}", "https://www.bing.com/"),
        Bang("sp", "Startpage", "https://www.startpage.com/do/search?q={q}", "https://www.startpage.com/"),
        Bang("brave", "Brave Search", "https://search.brave.com/search?q={q}", "https://search.brave.com/"),
        Bang("eco", "Ecosia", "https://www.ecosia.org/search?q={q}", "https://www.ecosia.org/"),
        Bang("k", "Kagi", "https://kagi.com/search?q={q}", "https://kagi.com/"),
        // Knowledge & language
        Bang("wen", "Wikipedia (EN)", "https://en.wikipedia.org/w/index.php?search={q}", "https://en.wikipedia.org/"),
        Bang("wde", "Wikipedia (DE)", "https://de.wikipedia.org/w/index.php?search={q}", "https://de.wikipedia.org/"),
        Bang("wa", "Wolfram Alpha", "https://www.wolframalpha.com/input?i={q}", "https://www.wolframalpha.com/"),
        Bang("tr", "Google Übersetzer", "https://translate.google.com/?sl=auto&tl={lang}&text={q}", "https://translate.google.com/"),
        Bang("deepl", "DeepL", "https://www.deepl.com/translator#auto/{lang}/{q}", "https://www.deepl.com/translator"),
        Bang("leo", "LEO", "https://dict.leo.org/englisch-deutsch/{q}", "https://dict.leo.org/"),
        Bang("dict", "dict.cc", "https://www.dict.cc/?s={q}", "https://www.dict.cc/"),
        // Dev
        Bang("so", "Stack Overflow", "https://stackoverflow.com/search?q={q}", "https://stackoverflow.com/"),
        Bang("mdn", "MDN", "https://developer.mozilla.org/search?q={q}", "https://developer.mozilla.org/"),
        Bang("npm", "npm", "https://www.npmjs.com/search?q={q}", "https://www.npmjs.com/"),
        Bang("pypi", "PyPI", "https://pypi.org/search/?q={q}", "https://pypi.org/"),
        Bang("crates", "crates.io", "https://crates.io/search?q={q}", "https://crates.io/"),
        Bang("mvn", "Maven Central", "https://central.sonatype.com/search?q={q}", "https://central.sonatype.com/"),
        Bang("aw", "ArchWiki", "https://wiki.archlinux.org/index.php?search={q}", "https://wiki.archlinux.org/"),
        Bang("aur", "AUR", "https://aur.archlinux.org/packages?K={q}", "https://aur.archlinux.org/"),
        Bang("hn", "Hacker News", "https://hn.algolia.com/?q={q}", "https://news.ycombinator.com/"),
        Bang("android", "Android Developers", "https://developer.android.com/s/results?q={q}", "https://developer.android.com/"),
        // Media & shopping
        Bang("ytm", "YouTube Music", "https://music.youtube.com/search?q={q}", "https://music.youtube.com/"),
        Bang("imdb", "IMDb", "https://www.imdb.com/find/?q={q}", "https://www.imdb.com/"),
        Bang("twitch", "Twitch", "https://www.twitch.tv/search?term={q}", "https://www.twitch.tv/"),
        Bang("gp", "Google Play", "https://play.google.com/store/search?q={q}", "https://play.google.com/store"),
        Bang("ebay", "eBay", "https://www.ebay.de/sch/i.html?_nkw={q}", "https://www.ebay.de/"),
        Bang("idealo", "idealo", "https://www.idealo.de/preisvergleich/MainSearchProductCategory.html?q={q}", "https://www.idealo.de/"),
        Bang("gz", "Geizhals", "https://geizhals.de/?fs={q}", "https://geizhals.de/"),
        // Maps
        Bang("osm", "OpenStreetMap", "https://www.openstreetmap.org/search?query={q}", "https://www.openstreetmap.org/"),
        Bang("gmaps", "Google Maps", "https://www.google.com/maps/search/{q}", "https://www.google.com/maps"),
        // AI
        Bang("claude", "Claude", "https://claude.ai/new?q={q}", "https://claude.ai/"),
    )
}

/** Lookup table: user-defined bangs override built-in ones with the same trigger. */
class BangRegistry(custom: List<Bang> = emptyList()) {
    private val byTrigger: Map<String, Bang> =
        (BuiltInBangs.all + custom).associateBy { it.trigger.lowercase() }

    val all: List<Bang> get() = byTrigger.values.sortedBy { it.trigger }

    fun find(trigger: String): Bang? = byTrigger[trigger.lowercase().removePrefix("!")]
}
