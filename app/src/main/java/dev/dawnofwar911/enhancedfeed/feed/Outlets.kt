/*
 * Copyright (C) 2027 dawnofwar911
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.dawnofwar911.enhancedfeed.feed

import dev.dawnofwar911.enhancedfeed.learning.InterestKeys
import dev.dawnofwar911.enhancedfeed.learning.InterestModel

/**
 * Outlets, not websites (docs/SETTINGS.md, "Muting an outlet"). "Don't show stories from X" mutes
 * the outlet a story came from. Most websites are one outlet, so the outlet is its name plus its
 * whole website. Some websites carry several distinct outlets or sections (BBC News and BBC Sport
 * on bbc.co.uk, The Guardian's Football and UK news sections): on those the outlet is its name plus
 * the website's first meaningful path section ("bbc.co.uk/news"), so muting BBC News keeps BBC
 * Sport. You mute another section separately; there is no "whole website" option.
 *
 * A website counts as multi-outlet when it is on [BUILT_IN_MULTI], or the data says so: your
 * publications on it have different names or sections, or stories from it arrive under distinct
 * outlet names ("BBC News" and "BBC Sport", not "BBC" and "BBC News"). Pure Kotlin, unit tested
 * (OutletsTest).
 */
object Outlets {

    /** Well-known websites that host several outlets or sections. */
    val BUILT_IN_MULTI: Set<String> = setOf(
        "bbc.co.uk", "bbc.com", "theguardian.com", "telegraph.co.uk", "independent.co.uk",
        "thetimes.co.uk", "dailymail.co.uk", "nytimes.com", "cnn.com",
    )

    /** Path parts that are an edition or a format, not a section ("theguardian.com/uk/film" is Film). */
    private val NOT_SECTIONS = setOf(
        "uk", "us", "au", "ca", "in", "ie", "en", "en-gb", "en-us", "international", "intl", "global",
        "edition", "amp", "index.html", "home", "rss", "feed", "feeds",
    )

    /** Two-part public suffixes, so "bbc.co.uk"'s brand is "bbc". */
    private val TWO_PART_SUFFIXES = setOf(
        "co.uk", "org.uk", "ac.uk", "gov.uk", "me.uk", "com.au", "net.au", "org.au", "co.nz", "co.in",
        "co.jp", "co.za", "com.br", "com.mx", "com.ar", "com.tr", "co.kr",
    )

    /** Websites seen carrying distinct outlets: from your publications and the stories fetched. */
    @Volatile private var fromSources: Set<String> = emptySet()
    @Volatile private var fromStories: Set<String> = emptySet()

    /**
     * The publisher's own article address for a story when the app knows it (a Google News link
     * resolved by FeedImages), else null. Set once by the app; null in unit tests.
     */
    @Volatile var articleUrl: (FeedItem) -> String? = { null }

    /** One outlet: its name, website host, and section on a multi-outlet website. */
    data class Outlet(val name: String, val host: String?, val section: String?, val multi: Boolean)

    fun host(url: String?): String? = ReadingAdds.host(url)?.takeIf { it.isNotBlank() }

    private fun isGoogle(host: String?) = host != null && (host == "google.com" || host.endsWith(".google.com"))

    /** The first meaningful path section of [url] ("news" for bbc.co.uk/news/articles/x), else null. */
    fun section(url: String?): String? = runCatching {
        val path = java.net.URI(url?.trim() ?: return null).rawPath ?: return null
        path.split('/').asSequence()
            .map { it.lowercase() }
            .filter { it.isNotBlank() && it !in NOT_SECTIONS }
            .firstOrNull()
            ?.takeIf { p -> p.length in 2..40 && p.any { it.isLetter() } && p.all { it.isLetterOrDigit() || it == '-' || it == '_' } && !p.contains('.') }
    }.getOrNull()

    /** A website's brand: "bbc" for bbc.co.uk, "theguardian" for theguardian.com. */
    fun brand(host: String): String {
        val labels = host.lowercase().removePrefix("www.").split('.').filter { it.isNotBlank() }
        if (labels.size < 2) return labels.firstOrNull().orEmpty()
        val lastTwo = labels.takeLast(2).joinToString(".")
        val drop = if (labels.size >= 3 && lastTwo in TWO_PART_SUFFIXES) 2 else 1
        return labels[labels.size - 1 - drop]
    }

    /**
     * Whether [name] is only the website's brand ("The Guardian" on theguardian.com, "BBC" on
     * bbc.co.uk): on a multi-outlet website such a name covers every section, so it is never muted
     * by itself when the section is known.
     */
    fun isBrandOnly(name: String, host: String): Boolean {
        val n = InterestKeys.outletName(name).replace(" ", "")
        if (n.isEmpty()) return true
        val b = brand(host)
        return n == b || n == b.removePrefix("the") || "the$n" == b
    }

    /** Whether [names] hold two distinct outlets: neither name is the other plus words ("BBC" and "BBC News" are one). */
    fun distinctOutlets(names: Collection<String>): Boolean {
        val canon = names.map { InterestKeys.outletName(it) }.filter { it.isNotEmpty() }.distinct()
        for (i in canon.indices) for (j in i + 1 until canon.size) {
            val a = canon[i]
            val b = canon[j]
            if (!a.startsWith("$b ") && !b.startsWith("$a ")) return true
        }
        return false
    }

    /** Websites your publications show to be multi-outlet: several names, or several sections, on one host. */
    fun multiFromSources(sources: List<FeedSource>): Set<String> =
        sources.asSequence()
            .filter { it.kind == FeedSource.Kind.RSS }
            .mapNotNull { s -> host(s.siteUrl)?.let { it to s } }
            .groupBy({ it.first }, { it.second })
            .filter { (_, feeds) ->
                distinctOutlets(feeds.map { it.title.substringBefore(" · ") }) ||
                    feeds.mapNotNull { section(it.siteUrl) }.distinct().size >= 2
            }
            .keys

    /** Websites stories arrived from under distinct outlet names (Google News gives each its own name). */
    fun multiFromStories(items: List<FeedItem>): Set<String> =
        items.asSequence()
            .mapNotNull { i -> host(i.publisherSite)?.takeUnless(::isGoogle)?.let { it to i.publisher } }
            .groupBy({ it.first }, { it.second })
            .filter { (_, names) -> distinctOutlets(names.distinct()) }
            .keys

    /** Keeps what your publications say ([FeedStore] calls this whenever they change). */
    fun noteSources(sources: List<FeedSource>) {
        fromSources = multiFromSources(sources)
    }

    /** Keeps what the latest stories say (added to, never shrunk, while the app runs). */
    fun noteStories(items: List<FeedItem>) {
        val found = multiFromStories(items)
        if (!fromStories.containsAll(found)) fromStories = fromStories + found
    }

    /** Every website known to be multi-outlet now. */
    fun multi(): Set<String> = BUILT_IN_MULTI + fromSources + fromStories

    /** [multi] plus what [sources] say (for a store change that hasn't reached [noteSources] yet). */
    fun multiHosts(sources: List<FeedSource>): Set<String> = multi() + multiFromSources(sources)

    /**
     * The outlet behind a story or feed: [name] plus the website from [urls] (the first that isn't
     * Google's). On a multi-outlet website the section comes from the first of [urls] that has one
     * on a multi-outlet website.
     */
    fun of(name: String, urls: List<String?>, multi: Set<String> = multi()): Outlet {
        val hosts = urls.mapNotNull { u -> host(u)?.takeUnless(::isGoogle)?.let { it to u } }
        val sectioned = hosts.firstOrNull { (h, u) -> h in multi && section(u) != null }
        if (sectioned != null) return Outlet(name.trim(), sectioned.first, section(sectioned.second), multi = true)
        val host = hosts.firstOrNull()?.first
        return Outlet(name.trim(), host, null, multi = host != null && host in multi)
    }

    /** A feed's outlet: its name (before " · ") and its website. */
    fun ofFeed(feed: FeedSource, multi: Set<String> = multi()): Outlet =
        of(feed.title.substringBefore(" · ").trim(), listOf(feed.siteUrl), multi)

    /**
     * The keys muting [outlet] sets. A single-outlet website: its name and its whole website. A
     * multi-outlet website: its section ("w:bbc.co.uk/news") and its name unless the name is only the
     * brand; with no section known, only its name (never the whole website).
     */
    fun muteKeys(outlet: Outlet): List<String> {
        val nameKey = outlet.name.takeIf { it.isNotBlank() }?.let { InterestKeys.publisher(it) }
        val host = outlet.host
        if (host == null || !outlet.multi) return listOfNotNull(nameKey, host?.let { InterestKeys.site(it) })
        val section = outlet.section ?: return listOfNotNull(nameKey)
        val keepName = nameKey != null && !isBrandOnly(outlet.name, host)
        return listOfNotNull(nameKey?.takeIf { keepName }, InterestKeys.site("$host/$section"))
    }

    /** "The Guardian · Film" for a brand-only name on a section; the outlet's name otherwise. */
    fun label(outlet: Outlet): String {
        val host = outlet.host
        val section = outlet.section
        val name = outlet.name.ifBlank { listOfNotNull(host, section).joinToString("/") }
        return if (outlet.multi && host != null && section != null && isBrandOnly(outlet.name, host)) "$name · ${sectionLabel(section)}" else name
    }

    /** "uk-news" → "UK news", "football" → "Football". */
    fun sectionLabel(section: String): String =
        section.split('-', '_').filter { it.isNotBlank() }.mapIndexed { i, w ->
            when {
                w.length == 2 -> w.uppercase()
                i == 0 -> w.replaceFirstChar { it.titlecase() }
                else -> w
            }
        }.joinToString(" ")

    /** The sections a story sits under ("bbc.co.uk/sport"), from any of [urls] on a multi-outlet website. */
    fun storySections(urls: List<String?>, multi: Set<String> = multi()): List<String> =
        urls.mapNotNull { u ->
            val h = host(u)?.takeIf { it in multi } ?: return@mapNotNull null
            section(u)?.let { "$h/$it" }
        }.distinct()

    private fun sameName(a: String, b: String) =
        a.isNotBlank() && b.isNotBlank() && InterestKeys.outletName(a) == InterestKeys.outletName(b)

    /**
     * Whether [feed] belongs to [outlet]: on a multi-outlet website the same section (or, with no
     * section to go by, the same distinct name); elsewhere the same name or the same website.
     */
    fun sameOutlet(feed: FeedSource, outlet: Outlet, multi: Set<String> = multi()): Boolean {
        val f = ofFeed(feed, multi)
        val host = outlet.host
        val nameMatch = sameName(f.name, outlet.name)
        if (host == null || !outlet.multi) return nameMatch || (host != null && f.host == host)
        val distinctName = nameMatch && !isBrandOnly(outlet.name, host)
        if (f.host != host) return distinctName
        if (outlet.section != null && f.section != null) return f.section == outlet.section
        return distinctName
    }

    /** What [migrate] changes: the learning and the publications muted from a story. */
    data class Migration(val model: InterestModel, val storyOff: Map<String, List<String>>)

    /**
     * Once, after the update that made mutes outlet-level: a whole-website mute (Enhanced Feed
     * 1.1.x, "w:bbc.co.uk") on a website now known to be multi-outlet becomes the outlet it was muted
     * from, where that is known: from the publication the mute switched off, or from the outlet's
     * own name (muted alongside it). Otherwise it stays exactly as it was.
     */
    fun migrate(
        model: InterestModel,
        storyOff: Map<String, List<String>>,
        sources: List<FeedSource>,
        multi: Set<String>,
        now: Long,
    ): Migration {
        var m = model
        var off = storyOff
        val legacy = model.interests.filter { (key, i) ->
            i.muted && InterestKeys.kind(key) == InterestKeys.Kind.SITE && '/' !in key.removePrefix(InterestKeys.SITE) &&
                key.removePrefix(InterestKeys.SITE) in multi
        }
        for ((siteKey, i) in legacy) {
            val host = siteKey.removePrefix(InterestKeys.SITE)
            // The outlet's own name, muted with it.
            val nameKeys = m.interests.filter { (k, n) ->
                n.muted && InterestKeys.kind(k) == InterestKeys.Kind.PUBLISHER && sameName(n.label.ifBlank { k.removePrefix(InterestKeys.PUBLISHER) }, i.label)
            }.keys
            val feeds = off.filterValues { siteKey in it }.keys.mapNotNull { id -> sources.firstOrNull { it.id == id } }
            if (feeds.isNotEmpty()) {
                val old = nameKeys + siteKey
                val perFeed = feeds.associate { f -> val o = ofFeed(f, multi); f.id to (o to muteKeys(o)) }
                val added = perFeed.values.flatMap { it.second }.toSet()
                old.filter { it !in added }.forEach { k -> m = m.mute(k, false, now) }
                perFeed.values.forEach { (o, keys) -> keys.forEach { k -> m = m.mute(k, true, now, label(o), fromStory = i.fromStory) } }
                off = off.mapValues { (id, keys) ->
                    perFeed[id]?.second?.let { (keys - old + it).distinct() } ?: if (keys.any { it in old }) (keys - old + added).distinct() else keys
                }
            } else if (nameKeys.isNotEmpty() && !isBrandOnly(i.label, host)) {
                // Muted by name too, and the name is that outlet's own: the name is the outlet.
                m = m.mute(siteKey, false, now)
                off = off.mapValues { (_, keys) -> keys - siteKey }
            }
        }
        return Migration(m, off)
    }
}
