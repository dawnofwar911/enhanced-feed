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
package dev.dawnofwar911.enhancedfeed.setup

/**
 * Whether the first-run setup shows (pure, FirstRunTest). Decided once, at the first start of a
 * version that has the setup, and stored: a fresh install gets [State.PENDING] (the setup opens on
 * the first launch of the reader); an install that already has feed data or was updated in place
 * gets [State.EXISTING] and never sees it unless "Run setup again" (About) opens it.
 */
object FirstRun {
    enum class State(val key: String) {
        PENDING("pending"),
        DONE("done"),
        EXISTING("existing"),
        ;

        companion object {
            fun fromKey(key: String?): State? = entries.firstOrNull { it.key == key }
        }
    }

    /** Updated in place when the last update is later than the install by more than this. */
    const val UPDATE_SLACK_MS = 1_000L

    /**
     * [stored] wins when there is one. Otherwise: feed data on the device ([hasFeedData]) or an
     * install that has been updated (lastUpdateTime after firstInstallTime) is an existing user.
     */
    fun decide(stored: String?, hasFeedData: Boolean, firstInstallTime: Long, lastUpdateTime: Long): State {
        State.fromKey(stored)?.let { return it }
        val updated = firstInstallTime > 0 && lastUpdateTime - firstInstallTime > UPDATE_SLACK_MS
        return if (hasFeedData || updated) State.EXISTING else State.PENDING
    }

    fun shouldShow(state: State): Boolean = state == State.PENDING
}

/**
 * Whether "What's new" opens after an update (pure, FirstRunTest). [lastSeen] is the build whose
 * notes were last shown or skipped; a fresh install starts at its own build, so it never sees the
 * sheet, and an install from before this existed starts at 0, so it sees it once. A local build
 * (build 0) never does. With the switch off nothing shows (the build still counts as seen).
 */
object WhatsNewGate {
    fun initialLastSeen(state: FirstRun.State, installed: Int): Int = if (state == FirstRun.State.PENDING) installed else 0

    fun shouldShow(enabled: Boolean, lastSeen: Int, installed: Int): Boolean =
        enabled && installed > 0 && lastSeen < installed
}

/**
 * Which sheet opens after an update (pure, FirstRunTest), at most one. A nightly or main build shows
 * the Updates sheet of commits since the build last seen ([Sheet.CHANGES], Origami's layout); the
 * release-notes sheet ([Sheet.NOTES]) is only for a stable release whose notes weren't shown yet
 * ([lastNotesVersion] is the stable version whose notes were last shown). Nightly 195 showed the
 * old notes sheet (with a stale stable release's notes) after a nightly update instead.
 */
object AfterUpdate {
    enum class Sheet { NONE, CHANGES, NOTES }

    fun decide(
        enabled: Boolean,
        setupPending: Boolean,
        lastSeen: Int,
        installed: dev.dawnofwar911.enhancedfeed.update.UpdateVersion.BuildId,
        lastNotesVersion: String?,
    ): Sheet = when {
        setupPending || !WhatsNewGate.shouldShow(enabled, lastSeen, installed.build) -> Sheet.NONE
        installed.isStable -> if (installed.version != lastNotesVersion) Sheet.NOTES else Sheet.NONE
        else -> Sheet.CHANGES
    }
}

/**
 * The feed-nightly release body CI writes: a first line, then the merged pull requests since the
 * previous nightly as "- " lines. [items] returns those lines; a body without any is shown whole.
 */
object ReleaseNotes {
    fun items(body: String?): List<String> = body.orEmpty().lines()
        .map { it.trim() }
        .filter { it.startsWith("- ") || it.startsWith("* ") }
        .map { it.drop(2).trim() }
        .filter { it.isNotEmpty() }

    /** The body without bullet lines, headings or the install hint, for a body without items. */
    fun text(body: String?): String = body.orEmpty().lines()
        .map { it.trim() }
        .filterNot { it.startsWith("#") }
        .joinToString("\n")
        .trim()
}
