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

import android.Manifest
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.BatteryManager
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat
import dev.dawnofwar911.enhancedfeed.feed.FeedPrefetch.Trigger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Enhanced Feed: the background refresh ([FeedPrefetch]). JobScheduler jobs like the daily update
 * check: a periodic one about every 2 hours ([sync], from the app's start), a one-off after an
 * unlock ([listenForUnlock]: a receiver registered while the process runs, no service of its own),
 * and a one-off when your topics or publications change ([soon]). Each checks [FeedPrefetch.decide]
 * and then runs [FeedRepository.prefetch]; the last run and its result show in Developer options.
 */
class FeedPrefetchJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters): Boolean {
        val app = applicationContext
        val trigger = when (params.jobId) {
            JOB_UNLOCK -> Trigger.UNLOCK
            JOB_SOURCES -> Trigger.SOURCES
            else -> Trigger.PERIODIC
        }
        scope.launch {
            var retry = false
            try {
                val repo = withContext(Dispatchers.Main) { FeedRepository.get(app) }
                val decision = FeedPrefetch.decide(trigger, conditions(app, repo))
                if (decision != FeedPrefetch.Decision.RUN) {
                    retry = FeedPrefetch.retryLater(trigger, decision)
                    note(app, trigger, "skipped: ${decision.label}")
                } else {
                    val result = repo.prefetch()
                    // The feed opened just as it started: a change of sources tries again later.
                    if (result == FeedRepository.SKIPPED_ON_SCREEN) retry = FeedPrefetch.retryLater(trigger, FeedPrefetch.Decision.VISIBLE)
                    note(app, trigger, result)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w(FeedDiagnostics.FEED_TAG, "background refresh failed", t)
                note(app, trigger, "failed: ${t.javaClass.simpleName}")
            } finally {
                jobFinished(params, retry)
            }
        }
        return true
    }

    // Stopped by Android (the network went, the battery got low): the next periodic run or unlock tries again.
    override fun onStopJob(params: JobParameters): Boolean = params.jobId == JOB_SOURCES

    companion object {
        const val JOB_PERIODIC = 2104
        const val JOB_UNLOCK = 2105
        const val JOB_SOURCES = 2106
        private const val BACKOFF_MS = 10 * 60_000L
        private const val PREFS = "feed_prefetch"
        private const val KEY_LAST_AT = "last_run_at"
        private const val KEY_LAST_RESULT = "last_result"
        private const val KEY_LAST_FETCH = "last_fetch_at"
        private const val KEY_LAST_UNLOCK = "last_unlock_at"
        private const val LOW_BATTERY_PERCENT = 15

        private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        /** Schedules the periodic refresh if it isn't yet. Cheap; safe on every start. */
        fun sync(context: Context) {
            runCatching {
                val jobs = context.getSystemService(JobScheduler::class.java) ?: return
                if (jobs.getPendingJob(JOB_PERIODIC) != null) return
                jobs.schedule(
                    builder(context, JOB_PERIODIC)
                        .setPeriodic(FeedPrefetch.PERIOD_MS, FeedPrefetch.FLEX_MS)
                        .setPersisted(persisted(context))
                        .build(),
                )
            }.onFailure { Log.w(FeedDiagnostics.FEED_TAG, "couldn't schedule the background refresh", it) }
        }

        /** Topics or publications changed: one fetch as soon as there is a network (and the feed isn't on screen). */
        fun soon(context: Context) = oneOff(context, JOB_SOURCES)

        private fun oneOff(context: Context, id: Int) {
            runCatching {
                val jobs = context.getSystemService(JobScheduler::class.java) ?: return
                if (jobs.getPendingJob(id) != null) return
                jobs.schedule(builder(context, id).setBackoffCriteria(BACKOFF_MS, JobInfo.BACKOFF_POLICY_LINEAR).build())
            }.onFailure { Log.w(FeedDiagnostics.FEED_TAG, "couldn't schedule a background refresh", it) }
        }

        private fun builder(context: Context, id: Int) = JobInfo.Builder(id, ComponentName(context, FeedPrefetchJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setRequiresBatteryNotLow(true)

        private fun persisted(context: Context) =
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECEIVE_BOOT_COMPLETED) == PackageManager.PERMISSION_GRANTED

        @Volatile private var unlockReceiver: BroadcastReceiver? = null

        /**
         * While the process runs (the launcher keeps the feed's overlay bound): the screen turning on
         * or the phone unlocking schedules one fetch when [FeedPrefetch.unlockDue]. Nothing runs when
         * the process isn't alive; the periodic job covers that.
         */
        fun listenForUnlock(context: Context) {
            if (unlockReceiver != null) return
            val app = context.applicationContext
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(c: Context, intent: Intent) {
                    val now = System.currentTimeMillis()
                    val p = prefs(app)
                    if (!FeedPrefetch.unlockDue(now, p.getLong(KEY_LAST_FETCH, 0L), p.getLong(KEY_LAST_UNLOCK, 0L))) return
                    p.edit().putLong(KEY_LAST_UNLOCK, now).apply()
                    oneOff(app, JOB_UNLOCK)
                }
            }
            runCatching {
                val filter = IntentFilter().apply {
                    addAction(Intent.ACTION_USER_PRESENT)
                    addAction(Intent.ACTION_SCREEN_ON)
                }
                ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
                unlockReceiver = receiver
            }.onFailure { Log.w(FeedDiagnostics.FEED_TAG, "couldn't listen for unlocks", it) }
        }

        /** Stories were fetched (any way: a pull, the first open, a background refresh). */
        fun noteFetched(context: Context, at: Long = System.currentTimeMillis()) {
            prefs(context).edit().putLong(KEY_LAST_FETCH, at).apply()
        }

        private fun note(context: Context, trigger: Trigger, result: String) {
            val line = "(${trigger.name.lowercase()}) $result"
            Log.i(FeedDiagnostics.FEED_TAG, "background refresh: $line")
            prefs(context).edit().putLong(KEY_LAST_AT, System.currentTimeMillis()).putString(KEY_LAST_RESULT, line).apply()
        }

        /** Developer options and the diagnostics: the last background refresh, when and how it went; null before the first. */
        fun lastRun(context: Context): Pair<Long, String>? {
            val p = prefs(context)
            val at = p.getLong(KEY_LAST_AT, 0L)
            if (at <= 0L) return null
            return at to p.getString(KEY_LAST_RESULT, "").orEmpty()
        }

        /** "Sat 2 Jan, 12:43 · (periodic) 312 stories from 40 sources", or null before the first run. */
        fun lastRunLine(context: Context): String? = lastRun(context)?.let { (at, result) ->
            SimpleDateFormat("EEE d MMM, HH:mm", Locale.UK).format(Date(at)) + " · " + result
        }

        private fun conditions(context: Context, repo: FeedRepository): FeedPrefetch.Conditions {
            val p = prefs(context)
            val store = FeedStore.get(context)
            val battery = context.getSystemService(BatteryManager::class.java)
            val level = battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: 100
            val cm = context.getSystemService(ConnectivityManager::class.java)
            val dataSaver = cm != null && cm.isActiveNetworkMetered &&
                cm.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
            return FeedPrefetch.Conditions(
                now = System.currentTimeMillis(),
                lastFetchAt = p.getLong(KEY_LAST_FETCH, 0L),
                // The unlock job was scheduled because the unlock was due; its own time isn't a reason to skip it.
                lastUnlockAt = 0L,
                visible = repo.viewLock.onScreen,
                batteryLow = level in 0..LOW_BATTERY_PERCENT && battery?.isCharging != true,
                powerSave = context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true,
                dataSaver = dataSaver,
                hasSources = store.sources.value.any { it.enabled } || store.topStories.value,
            )
        }
    }
}
