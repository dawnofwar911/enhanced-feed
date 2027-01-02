/*
 * Copyright (c) 2026 dawnofwar911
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
package dev.dawnofwar911.enhancedfeed

import android.app.Application
import dev.dawnofwar911.enhancedfeed.feed.FeedImages
import dev.dawnofwar911.enhancedfeed.feed.FeedPrefetchJob
import dev.dawnofwar911.enhancedfeed.feed.FollowKindsJob
import dev.dawnofwar911.enhancedfeed.feed.LegacyTranslateCleanup
import dev.dawnofwar911.enhancedfeed.feed.Outlets
import dev.dawnofwar911.enhancedfeed.setup.SetupPrefs
import dev.dawnofwar911.enhancedfeed.ui.theme.LauncherColorsReader
import dev.dawnofwar911.enhancedfeed.update.UpdateCheckJob

/**
 * Schedules the daily update check (Settings › About › Updates) whenever the process starts, and
 * decides once whether this install gets the first-run setup (before anything opens the feed store),
 * clears what the old on-device Translate left behind (LegacyTranslateCleanup), and after an update
 * or the first launch schedules the one-off sort of followed topics (FollowKindsJob). Also schedules
 * the feed's background refresh and listens for unlocks while the process runs (FeedPrefetchJob).
 */
class EnhancedFeedApp : Application() {
    override fun onCreate() {
        super.onCreate()
        LauncherColorsReader.install(this)
        SetupPrefs.init(this)
        // Outlet-level mutes read a Google News story's resolved article address (its section).
        Outlets.articleUrl = { FeedImages.knownArticle(it) }
        UpdateCheckJob.sync(this)
        // The feed refreshes in the background, about every 2 hours and after an unlock (FeedPrefetch).
        FeedPrefetchJob.sync(this)
        FeedPrefetchJob.listenForUnlock(this)
        // After an update or the first launch: sort followed topics in the background (FollowKinds), not when Topics opens.
        FollowKindsJob.onAppStart(this)
        // Once after the update that removed ML Kit: its old setting and downloaded models.
        val app = this
        Thread({ LegacyTranslateCleanup.runOnce(app) }, "translate-cleanup").start()
    }
}
