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
import android.util.Log
import android.view.WindowInsets
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import dev.dawnofwar911.enhancedfeed.feed.FeedDiagnostics.FEED_TAG
import dev.dawnofwar911.enhancedfeed.overlay.StorySheet
import dev.dawnofwar911.enhancedfeed.overlay.StoryTabs

/**
 * Opens a story from the launcher's -1 page as a partial Custom Tab ([StorySheet]).
 *
 * A normal Custom Tab is opaque: it hid the launcher, and with it the feed's window (a child of
 * the launcher's activity), so coming back was One UI's return-to-home transition and the whole
 * feed zoomed in again (as with feed settings before OverlaySettingsActivity). A partial tab is a
 * translucent window over its caller; this invisible, translucent activity is that caller, in its
 * own task above the launcher, so nothing on the way stops the launcher being visible: back (or
 * dragging the sheet away) slides the sheet off and the feed is simply there, where it was.
 *
 * It starts the tab with startActivityForResult, which Chrome requires for a partial tab unless a
 * session is bound ([StoryTabs] binds one while the feed shows, and it is passed too when ready),
 * and finishes when the tab does. Its own task affinity keeps it apart from [FeedActivity]'s task;
 * every start clears the task, so a story left open in the background never stacks under a new
 * one. Fold and unfold are handled in place (the browser re-lays the sheet out itself), so the tab
 * is never started twice.
 */
class StoryTabActivity : ComponentActivity() {

    private var launched = false

    private val tab = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        Log.i(FEED_TAG, "overlay: story sheet closed")
        StoryTabs.onClosed?.invoke()
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Nothing under the sheet moves: this window is empty, and the launcher stays put.
            overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN, R.anim.story_tab_hold, R.anim.story_tab_hold)
            overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, R.anim.story_tab_hold, R.anim.story_tab_hold)
        }
        super.onCreate(savedInstanceState)
        // Recreated (process death while reading): the tab is still above; its result comes back here.
        launched = savedInstanceState?.getBoolean(KEY_LAUNCHED) == true
        if (launched) return
        val uri = intent?.data
        if (uri == null) {
            finish()
            return
        }
        val metrics = windowManager.currentWindowMetrics
        val bounds = metrics.bounds
        val top = metrics.windowInsets.getInsets(WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout()).top
        val density = resources.displayMetrics.density
        val spec = StorySheet.spec(bounds.width(), bounds.height(), top, density)
        val session = StoryTabs.session
        try {
            tab.launch(StorySheet.intent(uri, spec, session))
            launched = true
            val shape = if (StorySheet.isSideSheet(bounds.width(), density, spec)) "side sheet ${spec.widthPx}px wide" else "bottom sheet ${spec.heightPx}px high"
            Log.i(FEED_TAG, "overlay: story opened as a $shape (window ${bounds.width()}x${bounds.height()}, session ${session != null})")
        } catch (e: ActivityNotFoundException) {
            Log.w(FEED_TAG, "overlay: no Custom Tab for the story, opening the browser", e)
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            finish()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_LAUNCHED, launched)
    }

    companion object {
        private const val KEY_LAUNCHED = "story_tab_launched"

        /** For OverlayActivityStarter, which adds FLAG_ACTIVITY_NEW_TASK. */
        fun intent(context: Context, uri: Uri): Intent =
            Intent(context, StoryTabActivity::class.java)
                .setData(uri)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
    }
}
