/*
 * Copyright (C) 2026 dawnofwar911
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

package dev.dawnofwar911.enhancedfeed.parity

import dev.dawnofwar911.enhancedfeed.feed.FeedItem
import dev.dawnofwar911.enhancedfeed.feed.FeedRanker
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Runs Origami's shared golden fixtures (Origami fold/parity/fixtures, copied byte for byte to
 * app/src/test/resources; see docs/PARITY.md) through Enhanced Feed's own code. Ported from
 * Origami's fold/parity/test/app/lawnchair/parity/ParityFixtures.kt (PR #36, f509d02) with the
 * package renamed and the Glance sections dropped (they live in Enhanced Glance).
 */
object ParityFixtures {

    fun load(name: String): JsonObject {
        val stream = ParityFixtures::class.java.classLoader?.getResourceAsStream(name)
            ?: error("Fixture $name is not on the test classpath (app/src/test/resources)")
        return Json.parseToJsonElement(stream.bufferedReader(Charsets.UTF_8).use { it.readText() }).jsonObject
    }

    // ---- feed_ranker.json ----

    fun rank(case: JsonObject): JsonElement {
        val items = case["items"]!!.jsonArray.map { e ->
            val o = e.jsonObject
            FeedItem(
                id = o.str("id")!!,
                sourceId = o.str("sourceId")!!,
                topic = o.str("topic").orEmpty(),
                title = o.str("title").orEmpty(),
                link = o.str("link").orEmpty(),
                publisher = o.str("publisher").orEmpty(),
                publisherSite = o.str("publisherSite"),
                publishedAt = o["publishedAt"]!!.jsonPrimitive.longOrNull!!,
                imageUrl = o.str("imageUrl"),
                fromGoogleNews = o.bool("fromGoogleNews"),
                summary = o.str("summary"),
            )
        }
        val weights = case.obj("weights").mapValues { it.value.jsonPrimitive.doubleOrNull!! }
        val hidden = case.strings("hidden").toSet()
        val now = case["now"]!!.jsonPrimitive.longOrNull!!
        val cards = FeedRanker.rank(items, weights, hidden, now)
        return JsonArray(cards.map { c -> JsonArray((listOf(c.lead) + c.others).map { JsonPrimitive(it.id) }) })
    }

    // ---- helpers ----

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
    private fun JsonObject.bool(key: String): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull ?: false
    private fun JsonObject.obj(key: String): JsonObject = this[key]?.jsonObject ?: JsonObject(emptyMap())
    private fun JsonObject.strings(key: String): List<String> =
        (this[key] as? JsonArray)?.map { it.jsonPrimitive.content } ?: emptyList()
}
