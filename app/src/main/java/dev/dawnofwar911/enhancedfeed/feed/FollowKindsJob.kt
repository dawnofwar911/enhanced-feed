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

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import dev.dawnofwar911.enhancedfeed.BuildConfig
import dev.dawnofwar911.enhancedfeed.feed.FollowKinds.Trigger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Enhanced Feed: sorts the topics you follow ahead of time (FollowKinds), so Topics, people & teams
 * never has to look anything up when it opens. A one-off JobScheduler job (like the daily update
 * check) after an update or the first launch ([onAppStart]), and for names a refresh left waiting:
 * [FollowKinds.jobsFor] says which (Wi-Fi straight away, and after an update also any network a
 * little later). [FollowKindsRunner] does the lookups.
 */
class FollowKindsJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters): Boolean {
        val app = applicationContext
        val trigger = if (params.jobId == JOB_ANY_NETWORK) Trigger.INSTALL else Trigger.REFRESH
        scope.launch {
            var outcome = FollowKindsRunner.Outcome.MORE
            try {
                // The Wi-Fi job is on an unmetered network, so it gets a batch either way.
                outcome = FollowKindsRunner.run(app, FeedStore.get(app), trigger)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w(FeedDiagnostics.FEED_TAG, "follow kinds job failed", t)
            } finally {
                // All sorted: the other job has nothing to do.
                if (outcome == FollowKindsRunner.Outcome.DONE) {
                    runCatching {
                        app.getSystemService(JobScheduler::class.java)
                            ?.cancel(if (params.jobId == JOB_UNMETERED) JOB_ANY_NETWORK else JOB_UNMETERED)
                    }
                }
                jobFinished(params, outcome == FollowKindsRunner.Outcome.MORE)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true

    companion object {
        const val JOB_UNMETERED = 2102
        const val JOB_ANY_NETWORK = 2103
        private const val BACKOFF_MS = 10 * 60_000L
        private const val PREFS = "follow_kinds_job"
        private const val KEY_VERSION = "scheduled_for_version"

        /** After an update or the first launch (a build not seen yet): schedules the one-off sort. Cheap; safe on every start. */
        fun onAppStart(context: Context) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val version = BuildConfig.VERSION_CODE.toLong()
            if (prefs.getLong(KEY_VERSION, -1L) == version) return
            schedule(context, Trigger.INSTALL)
            prefs.edit().putLong(KEY_VERSION, version).apply()
        }

        /** Schedules [FollowKinds.jobsFor] [trigger]'s jobs; one already pending is left as it is. */
        fun schedule(context: Context, trigger: Trigger) {
            runCatching {
                val jobs = context.getSystemService(JobScheduler::class.java) ?: return
                for (plan in FollowKinds.jobsFor(trigger)) {
                    val id = if (plan.unmeteredOnly) JOB_UNMETERED else JOB_ANY_NETWORK
                    if (jobs.getPendingJob(id) != null) continue
                    val builder = JobInfo.Builder(id, ComponentName(context, FollowKindsJob::class.java))
                        .setRequiredNetworkType(if (plan.unmeteredOnly) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY)
                        .setBackoffCriteria(BACKOFF_MS, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                    if (plan.delayMs > 0) builder.setMinimumLatency(plan.delayMs)
                    jobs.schedule(builder.build())
                }
            }.onFailure { Log.w(FeedDiagnostics.FEED_TAG, "couldn't schedule follow kinds", it) }
        }
    }
}

/** Right after an update (MY_PACKAGE_REPLACED), without waiting for the app to be opened: schedules the one-off sort. */
class FollowKindsUpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) FollowKindsJob.onAppStart(context.applicationContext)
    }
}
