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

import android.content.Context
import java.io.File
import org.json.JSONObject

/**
 * The approximate place (two decimals, about a kilometre) of the last location fix the weather
 * used, so the weather still loads where Android withholds the location ([WeatherRules]). Kept in
 * the no-backup folder: never in Android's cloud backup, Backup & restore or a debug report, and
 * forgotten as soon as the location permission is gone.
 */
object WeatherPlace {
    private const val FILE = "weather_place.json"

    @Volatile private var memory: Triple<Double, Double, Long>? = null

    private fun file(context: Context) = File(context.noBackupFilesDir, FILE)

    fun save(context: Context, place: Pair<Double, Double>, now: Long) {
        val previous = memory
        memory = Triple(place.first, place.second, now)
        // Written at most every 10 minutes for the same place.
        if (previous != null && previous.first == place.first && previous.second == place.second && now - previous.third in 0L until 10 * 60_000L) return
        runCatching {
            file(context).writeText(JSONObject().put("a", place.first).put("b", place.second).put("at", now).toString())
        }
    }

    /** The remembered place if it is younger than [maxAgeMs], else null. */
    fun read(context: Context, now: Long, maxAgeMs: Long): Pair<Double, Double>? {
        val saved = memory ?: runCatching {
            val f = file(context)
            if (!f.exists()) return null
            val o = JSONObject(f.readText())
            Triple(o.getDouble("a"), o.getDouble("b"), o.getLong("at"))
        }.getOrNull()?.also { memory = it } ?: return null
        return if (WeatherRules.savedPlaceUsable(saved.third, now, maxAgeMs)) saved.first to saved.second else null
    }

    fun forget(context: Context) {
        memory = null
        runCatching { file(context).delete() }
    }
}
