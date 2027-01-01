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

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.Base64

/**
 * Enhanced Feed: Google News links (`news.google.com/rss/articles/<id>`) and the publisher article
 * behind them. Pure Kotlin, unit tested (GoogleNewsLinksTest); the network side is in [FeedImages].
 *
 * Google News topic feeds (Top stories and its sections) carry no pictures, and their links are
 * Google redirect pages, so the og:image lookup has to reach the publisher first:
 * 1. [borrow]: before any network, a story from a publisher feed with the same headline lends its
 *    picture and link ([headlineKey]).
 * 2. [oldStyleUrl]: older ids are base64 of a small protobuf holding the publisher URL itself.
 * 3. Newer ids hold an opaque "AU_yqL…" token: the article page's signature and timestamp
 *    ([signature]) go to the public batchexecute call `Fbv4je` (`garturlreq`) that Google News's
 *    own web page makes ([batchBody]), which answers `garturlres` with the URL ([parseBatch]).
 * Answers are kept per id on disk ([LinkCache]); a failure waits with backoff and is tried again
 * later (never cached for good), and meanwhile leaves the story as a text card.
 */
object GoogleNewsLinks {

    fun isGoogleNews(link: String?): Boolean =
        link != null && runCatching { URI(link).host }.getOrNull()?.let { it == "news.google.com" || it.endsWith(".news.google.com") } == true

    /** The article id of a news.google.com `/rss/articles/<id>` (or `/articles/<id>`, `/read/<id>`) link, or null. */
    fun articleId(link: String?): String? {
        if (!isGoogleNews(link)) return null
        val path = runCatching { URI(link).rawPath }.getOrNull() ?: return null
        val id = listOf("/articles/", "/read/").firstNotNullOfOrNull { m ->
            path.substringAfter(m, "").takeIf { it.isNotEmpty() }
        } ?: return null
        return id.substringBefore('/').takeIf { ID.matches(it) }
    }

    private val ID = Regex("[A-Za-z0-9_-]{8,}={0,2}")

    /**
     * The publisher URL inside an older id: base64url of 0x08 <type> 0x22 <varint length> <URL>
     * (optionally followed by more fields). Null for newer ids (the payload is an "AU_yqL…" token)
     * or anything that doesn't decode.
     */
    fun oldStyleUrl(id: String): String? {
        val bytes = runCatching { Base64.getUrlDecoder().decode(id.trimEnd('=')) }.getOrNull() ?: return null
        if (bytes.size < 4 || bytes[0] != 0x08.toByte() || bytes[2] != 0x22.toByte()) return null
        var i = 3
        var len = 0
        var shift = 0
        while (i < bytes.size && shift < 28) {
            val b = bytes[i++].toInt() and 0xFF
            len = len or ((b and 0x7F) shl shift)
            if (b and 0x80 == 0) break
            shift += 7
        }
        if (len <= 0 || i + len > bytes.size) return null
        val text = String(bytes, i, len, Charsets.UTF_8)
        return text.takeIf { (it.startsWith("https://") || it.startsWith("http://")) && it.none(Char::isWhitespace) }
    }

    /** Whether an id needs the batchexecute lookup (it decoded to no URL). */
    fun needsLookup(id: String): Boolean = oldStyleUrl(id) == null

    /** The article page's `data-n-a-ts` and `data-n-a-sg` (timestamp, signature), or null. */
    fun signature(page: String): Pair<String, String>? {
        val sig = SIG.find(page)?.groupValues?.get(1) ?: return null
        val ts = TS.find(page)?.groupValues?.get(1)?.takeIf { it.all(Char::isDigit) } ?: return null
        return ts to sig
    }

    private val SIG = Regex("""data-n-a-sg="([^"]+)"""")
    private val TS = Regex("""data-n-a-ts="([^"]+)"""")

    /** The `f.req` form value (not URL-encoded) that asks batchexecute for the URL behind [id]. */
    fun batchRequest(id: String, ts: String, sig: String): String {
        val inner = "[\"garturlreq\",[[\"X\",\"X\",[\"X\",\"X\"],null,null,1,1,\"US:en\",null,1,null,null,null,null,null,0,1]," +
            "\"X\",\"X\",1,[1,1,1],1,1,null,0,0,null,0],${JSONObject.quote(id)},$ts,${JSONObject.quote(sig)}]"
        return "[[[\"Fbv4je\"," + JSONObject.quote(inner) + ",null,\"generic\"]]]"
    }

    /** The POST body for [batchRequest]. */
    fun batchBody(id: String, ts: String, sig: String): String =
        "f.req=" + java.net.URLEncoder.encode(batchRequest(id, ts, sig), "UTF-8")

    /**
     * The publisher URL in a batchexecute answer (`)]}'` then length-prefixed JSON chunks; the
     * `Fbv4je` entry's payload is the JSON string `["garturlres","<url>",1]`), or null.
     */
    fun parseBatch(response: String): String? {
        for (line in response.lineSequence()) {
            val t = line.trim()
            if (!t.startsWith("[")) continue
            val outer = runCatching { JSONArray(t) }.getOrNull() ?: continue
            for (i in 0 until outer.length()) {
                val entry = outer.optJSONArray(i) ?: continue
                if (entry.optString(1) != "Fbv4je") continue
                val payload = runCatching { JSONArray(entry.optString(2)) }.getOrNull() ?: continue
                if (payload.optString(0) != "garturlres") continue
                val url = payload.optString(1)
                if ((url.startsWith("https://") || url.startsWith("http://")) && !isGoogleNews(url)) return url
            }
        }
        // A reply laid out differently: fall back to the escaped text itself.
        return RESULT.find(response)?.groupValues?.get(1)
            ?.replace("\\u003d", "=")?.replace("\\u0026", "&")?.replace("\\/", "/")
            ?.takeIf { !isGoogleNews(it) }
    }

    // ---- Many ids in one batchexecute call ----

    /**
     * One article's entry in a batched `f.req`: `["Fbv4je", "<garturlreq JSON>", null, "<seq>"]`.
     * [seq] names the row in the answer (Google can answer in another order); [ceid] is the
     * edition's ("GB:en"). The payload is the one github.com/mohamidi74/gnews-decoder sends
     * (measured live, 50 of 50 in one call, September 2026).
     */
    fun batchEntry(id: String, ts: String, sig: String, ceid: String, seq: String): String {
        val inner = "[\"garturlreq\",[[\"X\",\"X\",[\"X\",\"X\"],null,null,1,1,${JSONObject.quote(ceid)},null,1,null,null,null,null,null,0,1]," +
            "\"X\",\"X\",1,[1,1,1],1,1,null,0,0,null,0],${JSONObject.quote(id)},$ts,${JSONObject.quote(sig)}]"
        return "[\"Fbv4je\"," + JSONObject.quote(inner) + ",null," + JSONObject.quote(seq) + "]"
    }

    /**
     * The `f.req` value for many entries: ONE outer array holding ONE array of every entry,
     * `[[e1,e2,e3]]`. `[[e1],[e2],[e3]]` is accepted too, but Google then answers only the first.
     */
    fun batchRequestMany(entries: List<String>): String = "[[" + entries.joinToString(",") + "]]"

    fun batchBodyMany(entries: List<String>): String =
        "f.req=" + java.net.URLEncoder.encode(batchRequestMany(entries), "UTF-8")

    /**
     * The publisher URL for each row of a batched answer, by its seq: rows are
     * `["wrb.fr","Fbv4je","[\"garturlres\",\"<url>\",1]",null,null,null,"<seq>"]`, in
     * `)]}'`-prefixed, length-prefixed JSON chunks. Rows without a URL are left out.
     */
    fun parseBatchMany(response: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (line in response.lineSequence()) {
            val t = line.trim()
            if (!t.startsWith("[")) continue
            val outer = runCatching { JSONArray(t) }.getOrNull() ?: continue
            for (i in 0 until outer.length()) {
                val row = outer.optJSONArray(i) ?: continue
                if (row.optString(0) != "wrb.fr" || row.optString(1) != "Fbv4je") continue
                val seq = row.optString(6).takeIf { it.isNotEmpty() && it != "null" } ?: continue
                val payload = runCatching { JSONArray(row.optString(2)) }.getOrNull() ?: continue
                if (payload.optString(0) != "garturlres") continue
                val url = payload.optString(1)
                if ((url.startsWith("https://") || url.startsWith("http://")) && !isGoogleNews(url)) out[seq] = url
            }
        }
        return out
    }

    /** The `ceid` in Google News parameters ("hl=en-GB&gl=GB&ceid=GB:en" gives "GB:en"), else "US:en". */
    fun ceidOf(params: String): String =
        params.split('&').firstOrNull { it.startsWith("ceid=") }?.removePrefix("ceid=")
            ?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrNull() }?.ifEmpty { null } ?: "US:en"

    private val RESULT = Regex("""garturlres\\",\\"(https?://[^\\"]+)""")

    // ---- Borrowing from publisher feeds ----

    /**
     * A headline reduced for matching: lower case, letters and digits only, Google News's trailing
     * " - Outlet" removed (when [publisher] is given), and quotes and dashes of any style ignored.
     * Null when too short to be a safe match ("Live updates").
     */
    fun headlineKey(title: String, publisher: String? = null): String? {
        var t = title.trim()
        if (!publisher.isNullOrBlank()) {
            for (sep in listOf(" - ", " – ", " — ", " | ")) {
                if (t.endsWith(sep + publisher, ignoreCase = true)) t = t.dropLast(sep.length + publisher.length).trim()
            }
        }
        val key = t.lowercase().filter { it.isLetterOrDigit() }
        return key.takeIf { it.length >= MIN_KEY }
    }

    /** Headlines shorter than this (letters and digits) never match. */
    const val MIN_KEY = 20

    /**
     * Google News stories without a picture take the picture, width and link of a publisher-feed
     * story with the same headline ([headlineKey]); when the Google story names no site of its own
     * (or only Google), the publisher's site too. Keeps ids, so nothing else moves. Cheap: no network.
     */
    fun borrow(items: List<FeedItem>): List<FeedItem> {
        if (items.none { it.fromGoogleNews && it.imageUrl == null }) return items
        val donors = HashMap<String, FeedItem>()
        for (item in items) {
            if (item.fromGoogleNews || item.imageUrl == null || isGoogleNews(item.link)) continue
            val key = headlineKey(item.title) ?: continue
            donors.putIfAbsent(key, item)
        }
        if (donors.isEmpty()) return items
        return items.map { item ->
            if (!item.fromGoogleNews || item.imageUrl != null) return@map item
            val donor = headlineKey(item.title, item.publisher)?.let { donors[it] } ?: return@map item
            item.copy(
                imageUrl = donor.imageUrl,
                imageWidth = donor.imageWidth,
                link = donor.link,
                publisherSite = item.publisherSite?.takeUnless { hostOf(it)?.endsWith("news.google.com") == true }
                    ?: donor.publisherSite ?: origin(donor.link),
            )
        }
    }

    /** The site a story's favicon comes from: its own publisher site, else the resolved article's. */
    fun faviconSite(publisherSite: String?, resolved: String?): String? {
        val own = publisherSite?.takeUnless { hostOf(it)?.endsWith("news.google.com") == true }
        return own ?: resolved?.let(::origin)
    }

    private fun hostOf(url: String): String? = runCatching { URI(url).host }.getOrNull()

    /** "https://host" of a URL, or null. */
    fun origin(url: String): String? = runCatching {
        val u = URI(url)
        val host = u.host ?: return null
        "${u.scheme ?: "https"}://$host"
    }.getOrNull()

    // ---- The per-id cache ----

    /**
     * Publisher URLs per Google News id. A failed lookup is never final: the id waits [retryMs]
     * after its first failure, twice that after the next, and so on up to [maxRetryMs]
     * ([PictureHealth.Backoff]), then is asked again. [maxEntries] keeps the newest. Saved as JSON
     * ([toJson]/[fromJson]); v1 files (1.1.1) held every failure for a fixed 2 h and their failures
     * are dropped on load, so those stories are looked up again.
     */
    class LinkCache(
        private val maxEntries: Int = 800,
        private val retryMs: Long = 15 * 60_000L,
        private val maxRetryMs: Long = 12 * 60 * 60_000L,
    ) {
        sealed interface Answer {
            data class Hit(val url: String) : Answer
            /** Failed recently: show the text card, don't ask again yet. */
            data object Failed : Answer
            /** Not asked yet, or a failure old enough to try again. */
            data object Miss : Answer
        }

        private val urls = LinkedHashMap<String, String>()
        private val failed = PictureHealth.Backoff(retryMs, maxRetryMs, maxEntries)

        @Synchronized
        fun lookup(id: String, now: Long): Answer {
            urls[id]?.let { return Answer.Hit(it) }
            return if (failed.due(id, now)) Answer.Miss else Answer.Failed
        }

        @Synchronized
        fun put(id: String, url: String) {
            failed.clear(id)
            urls.remove(id)
            urls[id] = url
            while (urls.size > maxEntries) urls.remove(urls.keys.first())
        }

        /** Notes a failed lookup; returns how long the id now waits. */
        @Synchronized
        fun fail(id: String, now: Long): Long {
            if (urls.containsKey(id)) return 0L
            return failed.fail(id, now)
        }

        @Synchronized
        fun size(): Int = urls.size

        @Synchronized
        fun backingOff(): Int = failed.size()

        @Synchronized
        fun toJson(): String = JSONObject()
            .put("v", 2)
            .put("urls", JSONObject().apply { urls.forEach { (k, v) -> put(k, v) } })
            .put("failed", failed.toJson())
            .toString()

        /** Loads a saved cache; anything unreadable is ignored (the cache just starts empty). */
        @Synchronized
        fun fromJson(text: String) {
            val o = runCatching { JSONObject(text) }.getOrNull() ?: return
            val v = o.optInt("v")
            if (v != 1 && v != 2) return
            o.optJSONObject("urls")?.let { u -> u.keys().forEach { k -> u.optString(k).takeIf { it.startsWith("http") }?.let { urls[k] = it } } }
            if (v == 2) failed.fromJson(o.optJSONObject("failed"))
        }
    }
}
