package dev.dawnofwar911.enhancedfeed.overlay

import org.junit.Assert.assertEquals
import org.junit.Test

class LaunchCheckTest {
    private val before = LaunchCheck.Before(launcherPauses = 3, focusLosses = 5, hadFocus = true)

    private fun after(
        attached: Boolean = true,
        resumed: Boolean = true,
        pauses: Int = 3,
        focusLosses: Int = 5,
        hasFocus: Boolean = true,
        own: Boolean = false,
    ) = LaunchCheck.After(attached, resumed, pauses, focusLosses, hasFocus, own)

    /**
     * One table for [LaunchCheck.blocked]: what changed while the check waited, and whether the
     * launch counts as blocked. A fix adds a row here.
     */
    @Test
    fun blockedOnlyWhenNothingShowsTheActivityOpened() {
        val noFocus = before.copy(hadFocus = false)
        val rows = listOf(
            Triple("nothing happened", before to after(), true),
            Triple("full-screen start pauses the launcher", before to after(resumed = false), false),
            // Paused and resumed again within the check (a quick round trip) still counts.
            Triple("paused and resumed again", before to after(pauses = 4), false),
            // Split screen or a pop-up takes focus while the launcher stays resumed.
            Triple("focus lost, still lost", before to after(focusLosses = 6, hasFocus = false), false),
            // Focus came back already (pop-up closed quickly): the loss still shows it opened.
            Triple("focus lost, back already", before to after(focusLosses = 6, hasFocus = true), false),
            Triple("our own activity running", before to after(own = true), false),
            Triple("detached meanwhile is not reported", before to after(attached = false), false),
            // Without focus to watch, only the pause counts.
            Triple("no focus to watch, nothing paused", noFocus to after(hasFocus = false), true),
            Triple("no focus to watch, paused", noFocus to after(resumed = false), false),
        )
        for ((name, input, blocked) in rows) {
            assertEquals(name, blocked, LaunchCheck.blocked(input.first, input.second))
        }
    }
}
