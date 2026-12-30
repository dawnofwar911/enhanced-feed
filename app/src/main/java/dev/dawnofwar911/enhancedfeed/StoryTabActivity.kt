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

package dev.dawnofwar911.enhancedfeed

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import dev.dawnofwar911.enhancedfeed.feed.FeedDiagnostics.FEED_TAG
import dev.dawnofwar911.enhancedfeed.feed.FeedItem
import dev.dawnofwar911.enhancedfeed.feed.SaveStoryReceiver
import org.json.JSONObject
import dev.dawnofwar911.enhancedfeed.overlay.StoryTab
import dev.dawnofwar911.enhancedfeed.overlay.StoryTabs

/**
 * Opens a story from the launcher's -1 page full screen, like Google Discover ([StoryTab]).
 *
 * A normal Custom Tab is opaque: it hid the launcher, and with it the feed's window (a child of
 * the launcher's activity), so coming back was One UI's return-to-home transition: the wallpaper
 * showed alone for a frame and the whole feed zoomed in again (as with feed settings before
 * OverlaySettingsActivity). The tab is now a full-height partial Custom Tab, whose window is
 * translucent over its caller; this invisible, translucent activity is that caller, in its own
 * task above the launcher, so nothing on the way stops the launcher being visible and back just
 * takes the tab away over the feed, which is exactly where it was.
 *
 * It starts the tab with startActivityForResult, which Chrome requires for a partial tab unless a
 * session is bound ([StoryTabs] binds one while the feed shows, passed too when ready), and
 * finishes when the tab does. Its own task affinity keeps it apart from [FeedActivity]'s task;
 * every start clears the task, so a story left open in the background never stacks under a new
 * one. Fold and unfold are handled in place (the browser re-lays the tab out itself), so the tab
 * is never started twice.
 *
 * The intent is pinned to the Custom Tabs browser even before the session is bound
 * ([StoryTab.intent]), so a link another app claims (YouTube, Reddit, BBC) still opens in the tab.
 * Only a story's tab reports its close for the dwell ([EXTRA_TRACK_DWELL]; strip pills open here
 * too), and a result that comes back at once ([StoryTab.isImmediateResult]) isn't reported: the
 * reader never saw the story there, so the launcher's resume counts the time instead.
 */
class StoryTabActivity : ComponentActivity() {

    private var launched = false

    /** SystemClock.elapsedRealtime() at the tab's start (survives recreation: it's since boot). */
    private var launchedAt = 0L

    private val trackDwell get() = intent?.getBooleanExtra(EXTRA_TRACK_DWELL, false) == true

    private val tab = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val elapsed = SystemClock.elapsedRealtime() - launchedAt
        when {
            !trackDwell -> Log.i(FEED_TAG, "overlay: link tab closed after ${elapsed}ms (not a story, no dwell)")
            launchedAt > 0L && StoryTab.isImmediateResult(elapsed) ->
                Log.i(FEED_TAG, "overlay: story tab came back after ${elapsed}ms (another app took the link?), dwell left to the launcher's resume")
            else -> {
                Log.i(FEED_TAG, "overlay: story tab closed after ${elapsed}ms")
                StoryTabs.onClosed?.invoke()
            }
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Nothing under the tab moves: this window is empty, and the launcher stays put.
            overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN, R.anim.story_tab_hold, R.anim.story_tab_hold)
            overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, R.anim.story_tab_hold, R.anim.story_tab_hold)
        }
        super.onCreate(savedInstanceState)
        // Recreated (process death while reading): the tab is still above; its result comes back here.
        launched = savedInstanceState?.getBoolean(KEY_LAUNCHED) == true
        launchedAt = savedInstanceState?.getLong(KEY_LAUNCHED_AT) ?: 0L
        if (launched) return
        val uri = intent?.data
        if (uri == null) {
            finish()
            return
        }
        val bounds = windowManager.currentWindowMetrics.bounds
        val spec = StoryTab.spec(bounds.height())
        val session = StoryTabs.session
        val provider = StoryTabs.provider(this)
        try {
            launchedAt = SystemClock.elapsedRealtime()
            // A story's tab has "Save story" in its menu (SaveStoryReceiver).
            val story = intent?.getStringExtra(EXTRA_STORY)?.let { runCatching { FeedItem.fromJson(JSONObject(it)) }.getOrNull() }
            tab.launch(StoryTab.intent(uri, spec, session, provider) { b -> if (story != null) SaveStoryReceiver.addMenuItem(this, b, story) })
            launched = true
            Log.i(FEED_TAG, "overlay: story opened full screen (window ${bounds.width()}x${bounds.height()}, session ${session != null}, browser $provider)")
        } catch (e: ActivityNotFoundException) {
            Log.w(FEED_TAG, "overlay: no Custom Tab for the story, opening the browser", e)
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            finish()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_LAUNCHED, launched)
        outState.putLong(KEY_LAUNCHED_AT, launchedAt)
    }

    companion object {
        private const val KEY_LAUNCHED = "story_tab_launched"
        private const val KEY_LAUNCHED_AT = "story_tab_launched_at"

        /** True for a story (its close counts the dwell via [StoryTabs.onClosed]); false for other links. */
        private const val EXTRA_TRACK_DWELL = "track_dwell"

        /** The story (FeedItem JSON) for the tab's "Save story" menu item; absent for other links. */
        private const val EXTRA_STORY = "story"

        /** For OverlayActivityStarter, which adds FLAG_ACTIVITY_NEW_TASK. */
        fun intent(context: Context, uri: Uri, trackDwell: Boolean = false, story: FeedItem? = null): Intent =
            Intent(context, StoryTabActivity::class.java)
                .setData(uri)
                .putExtra(EXTRA_TRACK_DWELL, trackDwell)
                .apply { if (story != null) putExtra(EXTRA_STORY, story.toJson().toString()) }
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
    }
}
