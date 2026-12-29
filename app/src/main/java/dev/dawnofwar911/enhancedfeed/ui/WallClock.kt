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

package dev.dawnofwar911.enhancedfeed.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import java.time.LocalDateTime
import kotlinx.coroutines.delay

/**
 * The current local date and time, updated at every full hour, on DATE_CHANGED / TIME_SET /
 * TIMEZONE_CHANGED (a delay counts uptime, which stops while the phone sleeps, so the broadcast
 * catches a midnight slept through), and whenever [shown] changes (each time the feed opens).
 */
@Composable
internal fun rememberWallClock(shown: Boolean): LocalDateTime {
    val context = LocalContext.current
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(shown) { now = LocalDateTime.now() }
    LaunchedEffect(Unit) {
        while (true) {
            delay(FeedClock.millisUntilNextHour(LocalDateTime.now()))
            now = LocalDateTime.now()
        }
    }
    DisposableEffect(context) {
        val app = context.applicationContext
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                now = LocalDateTime.now()
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        // System broadcasts reach a non-exported receiver.
        val registered = runCatching { ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED) }.isSuccess
        onDispose { if (registered) runCatching { app.unregisterReceiver(receiver) } }
    }
    return now
}
