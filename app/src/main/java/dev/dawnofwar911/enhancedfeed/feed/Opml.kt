/*
 * Copyright (c) 2026 dawnofwar911 (Origami / Enhanced Feed changes)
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

import java.net.URI

/**
 * Settings › Your feed › Publications › OPML: the publications (RSS/Atom sources) as an OPML 2.0 file
 * other readers import, and an OPML file's feeds read back with duplicates found before anything is
 * added. Pure Kotlin (no XML parser, so it runs the same on the JVM), unit tested in OpmlTest.
 */
object Opml {
    data class Entry(val title: String, val xmlUrl: String, val htmlUrl: String?, val category: String?)

    data class Preview(
        /** Feeds that aren't in the publications yet, in file order, one per feed. */
        val added: List<Entry>,
        /** Feeds already in the publications (switched on or off) or listed twice in the file. */
        val duplicates: Int,
        /** Outlines without a usable http(s) feed link. */
        val invalid: Int,
    )

    private val OUTLINE = Regex("""<outline\b([^>]*)>""", setOf(RegexOption.IGNORE_CASE))
    private val ATTR = Regex("""([A-Za-z_:][-A-Za-z0-9_:.]*)\s*=\s*("([^"]*)"|'([^']*)')""")

    /** OPML 2.0 with one outline per publication (RSS kind only; topics are Google News searches). */
    fun export(sources: List<FeedSource>, title: String, createdRfc822: String): String = buildString {
        appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        appendLine("""<opml version="2.0">""")
        appendLine("  <head>")
        appendLine("    <title>${esc(title)}</title>")
        appendLine("    <dateCreated>${esc(createdRfc822)}</dateCreated>")
        appendLine("  </head>")
        appendLine("  <body>")
        for (s in publications(sources)) {
            append("""    <outline type="rss" text="${esc(s.title)}" title="${esc(s.title)}" xmlUrl="${esc(s.url)}"""")
            s.siteUrl?.takeIf { it.isNotBlank() }?.let { append(""" htmlUrl="${esc(it)}"""") }
            if (s.topic.isNotBlank()) append(""" category="${esc(s.topic)}"""")
            appendLine("/>")
        }
        appendLine("  </body>")
        appendLine("</opml>")
    }

    /** The publications an export writes: switched-on RSS/Atom sources, one per feed URL. */
    fun publications(sources: List<FeedSource>): List<FeedSource> =
        sources.filter { it.kind == FeedSource.Kind.RSS && it.enabled }.distinctBy { key(it.url) }

    /** Every outline with a feed link (`xmlUrl`), at any depth; a parent outline's text is the category. */
    fun parse(text: String): Pair<List<Entry>, Int> {
        if (!text.contains("<opml", ignoreCase = true)) return emptyList<Entry>() to 0
        val out = ArrayList<Entry>()
        var invalid = 0
        val parents = ArrayDeque<String?>()
        var i = 0
        val tags = Regex("""<outline\b[^>]*>|</outline\s*>""", RegexOption.IGNORE_CASE).findAll(text)
        for (m in tags) {
            val tag = m.value
            if (tag.startsWith("</")) {
                parents.removeLastOrNull()
                continue
            }
            val attrs = attrs(tag)
            val selfClosing = tag.trimEnd('>').trimEnd().endsWith("/")
            val label = (attrs["title"] ?: attrs["text"])?.trim()?.takeIf { it.isNotEmpty() }
            val xml = attrs["xmlurl"]?.trim()
            if (xml != null) {
                if (isHttp(xml)) {
                    out += Entry(
                        title = label ?: hostOf(xml) ?: xml,
                        xmlUrl = xml,
                        htmlUrl = attrs["htmlurl"]?.trim()?.takeIf { isHttp(it) },
                        category = attrs["category"]?.trim()?.takeIf { it.isNotEmpty() && !it.startsWith("/") } ?: parents.lastOrNull { it != null },
                    )
                } else {
                    invalid++
                }
            } else if (attrs["type"]?.equals("rss", ignoreCase = true) == true) {
                invalid++
            }
            if (!selfClosing) parents.addLast(if (xml == null) label else null)
            i++
        }
        return out to invalid
    }

    /** What an import would add, given the publications there are now. */
    fun preview(text: String, existing: List<FeedSource>): Preview {
        val (entries, invalid) = parse(text)
        val seen = existing.map { key(it.url) }.toMutableSet()
        val added = ArrayList<Entry>()
        var dupes = 0
        for (e in entries) {
            if (seen.add(key(e.xmlUrl))) added += e else dupes++
        }
        return Preview(added, dupes, invalid)
    }

    /** The source an imported feed becomes (its title as topic, like Add by link). */
    fun toSource(e: Entry): FeedSource = FeedSource.rss(url = e.xmlUrl, title = e.title, topic = e.category ?: e.title, siteUrl = e.htmlUrl ?: e.xmlUrl)

    /** A feed URL for comparing: scheme and host lower-cased, "www." and a trailing slash dropped, http = https. */
    fun key(url: String): String {
        val u = url.trim()
        return runCatching {
            val uri = URI(u)
            val host = uri.host?.lowercase()?.removePrefix("www.") ?: return u.lowercase()
            val port = if (uri.port == -1) "" else ":${uri.port}"
            val path = (uri.rawPath ?: "").trimEnd('/')
            val query = uri.rawQuery?.let { "?$it" } ?: ""
            "$host$port$path$query"
        }.getOrDefault(u.lowercase().trimEnd('/'))
    }

    private fun attrs(tag: String): Map<String, String> = ATTR.findAll(tag).associate { m ->
        m.groupValues[1].lowercase() to unesc(m.groups[3]?.value ?: m.groups[4]?.value ?: "")
    }

    private fun isHttp(s: String) = (s.startsWith("http://", true) || s.startsWith("https://", true)) && hostOf(s) != null

    private fun hostOf(s: String): String? = runCatching { URI(s.trim()).host }.getOrNull()?.removePrefix("www.")?.takeIf { it.isNotBlank() }

    fun esc(s: String): String = buildString(s.length) {
        for (c in s) {
            when (c) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> if (c < ' ' && c != '\t' && c != '\n' && c != '\r') append(' ') else append(c)
            }
        }
    }

    fun unesc(s: String): String = Regex("""&(#x[0-9a-fA-F]+|#[0-9]+|amp|lt|gt|quot|apos);""").replace(s) { m ->
        when (val e = m.groupValues[1]) {
            "amp" -> "&"
            "lt" -> "<"
            "gt" -> ">"
            "quot" -> "\""
            "apos" -> "'"
            else -> {
                val code = if (e.startsWith("#x")) e.drop(2).toIntOrNull(16) else e.drop(1).toIntOrNull()
                code?.let { runCatching { String(Character.toChars(it)) }.getOrNull() } ?: m.value
            }
        }
    }
}
