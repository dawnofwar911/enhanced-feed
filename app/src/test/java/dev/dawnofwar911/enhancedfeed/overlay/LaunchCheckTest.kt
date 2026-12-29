package dev.dawnofwar911.enhancedfeed.overlay

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    @Test
    fun nothingHappenedIsBlocked() = assertTrue(LaunchCheck.blocked(before, after()))

    @Test
    fun fullScreenStartPausesTheLauncher() {
        assertFalse(LaunchCheck.blocked(before, after(resumed = false)))
        // Paused and resumed again within the check (a quick round trip) still counts.
        assertFalse(LaunchCheck.blocked(before, after(pauses = 4)))
    }

    @Test
    fun splitScreenOrPopUpTakesFocusWhileTheLauncherStaysResumed() {
        assertFalse(LaunchCheck.blocked(before, after(focusLosses = 6, hasFocus = false)))
        // Focus came back already (pop-up closed quickly): the loss still shows it opened.
        assertFalse(LaunchCheck.blocked(before, after(focusLosses = 6, hasFocus = true)))
    }

    @Test
    fun ownActivityRunning() = assertFalse(LaunchCheck.blocked(before, after(own = true)))

    @Test
    fun detachedMeanwhileIsNotReported() = assertFalse(LaunchCheck.blocked(before, after(attached = false)))

    @Test
    fun withoutFocusToWatchOnlyThePauseCounts() {
        val noFocus = before.copy(hadFocus = false)
        assertTrue(LaunchCheck.blocked(noFocus, after(hasFocus = false)))
        assertFalse(LaunchCheck.blocked(noFocus, after(resumed = false)))
    }
}
