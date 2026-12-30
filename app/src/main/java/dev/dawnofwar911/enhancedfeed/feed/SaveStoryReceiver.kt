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
package dev.dawnofwar911.enhancedfeed.ui.settings
package dev.dawnofwar911.enhancedfeed.feed

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.browser.customtabs.CustomTabsIntent
import dev.dawnofwar911.enhancedfeed.R
import org.json.JSONObject

/**
 * "Save story" in a story's tab (its Custom Tab menu): saves the story and counts the save in the
 * learning, as the card menu's Save does ([FeedLearning.saved]). The story travels in the
 * PendingIntent as its JSON, so it works however the tab was opened (reader or -1 page).
 */
class SaveStoryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val item = runCatching { FeedItem.fromJson(JSONObject(intent.getStringExtra(EXTRA_ITEM).orEmpty())) }.getOrNull() ?: return
        val store = FeedStore.get(context.applicationContext)
        val added = FeedLearning.saved(store, item)
        Toast.makeText(
            context.applicationContext,
            if (added) R.string.feed_saved_done else R.string.feed_saved_already,
            Toast.LENGTH_SHORT,
        ).show()
    }

    companion object {
        private const val EXTRA_ITEM = "item"

        fun pendingIntent(context: Context, item: FeedItem): PendingIntent {
            val intent = Intent(context, SaveStoryReceiver::class.java)
                .setPackage(context.packageName)
                .putExtra(EXTRA_ITEM, item.toJson().toString())
            return PendingIntent.getBroadcast(
                context,
                item.id.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        /** Adds "Save story" to a story's Custom Tab menu. */
        fun addMenuItem(context: Context, builder: CustomTabsIntent.Builder, item: FeedItem): CustomTabsIntent.Builder =
            builder.addMenuItem(context.getString(R.string.feed_save_story), pendingIntent(context, item))
    }
}
