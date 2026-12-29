/*
 * Copyright (c) 2026 dawnofwar911 (Enhanced Feed)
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

package dev.dawnofwar911.enhancedfeed.overlay

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.browser.customtabs.CustomTabsCallback
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsServiceConnection
import androidx.browser.customtabs.CustomTabsSession
import dev.dawnofwar911.enhancedfeed.feed.FeedDiagnostics
import dev.dawnofwar911.enhancedfeed.feed.FeedDiagnostics.FEED_TAG

/**
 * The connection to the default browser's Custom Tabs service, shared by the process. It is held
 * while the feed shows on the -1 page ([acquire] / [release]), so the browser is warmed up and a
 * [CustomTabsSession] is ready when a story opens (its callback reports the tab's layout to the
 * log and the debug report). Chrome shows a partial tab ([StoryTab]) when it has either a session
 * or a startActivityForResult start (StoryTabActivity always does the latter), so a story tapped
 * before the session is ready still keeps the launcher visible. The binding waives priority
 * (CustomTabsClient.bindCustomTabsService), so the browser isn't kept alive at the launcher's
 * importance. Main thread only.
 */
internal object StoryTabs {
    private val main = Handler(Looper.getMainLooper())
    private var connection: CustomTabsServiceConnection? = null
    private var users = 0

    /** The bound session, or null before the browser answered (or without a provider). */
    var session: CustomTabsSession? = null
        private set

    /**
     * Called when a story's tab finished: the overlay that opened it counts the
     * dwell then, if the launcher's resume hasn't already (pop-up view, or a launcher that stayed
     * resumed under the translucent tab).
     */
    var onClosed: (() -> Unit)? = null

    /** The default browser's package when it handles Custom Tabs, else null (the plain browser opens). */
    fun provider(context: Context): String? = runCatching { CustomTabsClient.getPackageName(context, null) }.getOrNull()

    /** One more user (a -1 page showing its feed); binds on the first. */
    fun acquire(context: Context) {
        users++
        bind(context.applicationContext)
    }

    /** One user fewer; unbinds once none is left. */
    fun release(context: Context) {
        if (users > 0) users--
        val app = context.applicationContext
        if (users == 0) main.post { if (users == 0) unbind(app) }
    }

    /** Logs how the browser laid the story's tab out: partial (launcher stays visible) or an ordinary opaque tab. */
    private val layoutCallback = object : CustomTabsCallback() {
        override fun onActivityLayout(left: Int, top: Int, right: Int, bottom: Int, state: Int, extras: Bundle) {
            val text = StoryTab.layoutName(state) + " (" + left + "," + top + " - " + right + "," + bottom + ")"
            FeedDiagnostics.storyTabLayout = text
            Log.i(FEED_TAG, "overlay: story tab layout: " + text)
        }
    }

    private fun bind(app: Context) {
        if (connection != null) return
        val pkg = provider(app) ?: return
        val conn = object : CustomTabsServiceConnection() {
            override fun onCustomTabsServiceConnected(name: ComponentName, client: CustomTabsClient) {
                main.post {
                    if (connection !== this) return@post
                    runCatching { client.warmup(0L) }
                    session = runCatching { client.newSession(layoutCallback) }.getOrNull()
                    Log.i(FEED_TAG, "overlay: Custom Tabs session with $pkg " + if (session != null) "ready" else "refused")
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                main.post {
                    if (connection !== this) return@post
                    session = null
                    connection = null
                }
            }
        }
        val bound = runCatching { CustomTabsClient.bindCustomTabsService(app, pkg, conn) }.getOrDefault(false)
        if (bound) {
            connection = conn
        } else {
            Log.w(FEED_TAG, "overlay: couldn't bind the Custom Tabs service of $pkg")
            runCatching { app.unbindService(conn) }
        }
    }

    private fun unbind(app: Context) {
        val conn = connection ?: return
        connection = null
        session = null
        runCatching { app.unbindService(conn) }
    }
}
