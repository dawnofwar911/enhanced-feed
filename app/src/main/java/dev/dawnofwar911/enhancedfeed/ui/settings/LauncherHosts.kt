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

/**
 * What Settings › Launcher says for the phone's home app (pure Kotlin, LauncherHostsTest): which
 * kind of launcher it is, and whether it is the one using Enhanced Feed as its -1 page.
 */
object LauncherHosts {
    enum class Kind {
        /** Origami: Show feed, then Feed provider › Enhanced Feed. */
        ORIGAMI,
        /**
         * Lawnchair: a feed provider picker, but it lists only providers on its built-in signature
         * whitelist (app.lawnchair.FeedBridge), which doesn't have Enhanced Feed; its debug menu's
         * pref_ignoreFeedWhitelist turns that check off.
         */
        LAWNCHAIR,
        /** Neo Launcher: a feed provider picker that lists every WINDOW_OVERLAY provider. */
        NEO,
        /** A launcher that can't show a third-party -1 page (One UI Home, Pixel Launcher, …). */
        NO_THIRD_PARTY_FEED,
        /** Any other launcher: maybe a picker of its own, else the AIDL Bridge app. */
        OTHER,
        /** No home app chosen (the system's chooser). */
        NONE,
    }

    enum class State {
        /** The home app is the launcher that last bound the feed (or nothing to compare): the usual status. */
        USING,
        /** The home app is a different launcher, or nothing has bound the feed yet: "<Home> isn't using Enhanced Feed". */
        HOME_NOT_USING,
    }

    private val ORIGAMI = listOf("dev.dawnofwar911.foldlauncher")
    private val LAWNCHAIR = listOf("app.lawnchair", "ch.deletescape.lawnchair")
    private val NEO = listOf("com.saggitt.omega", "com.neoapps.neolauncher")

    /** Launchers known to have no way to host a third-party -1 page. */
    private val NO_THIRD_PARTY_FEED = setOf(
        "com.sec.android.app.launcher", // Samsung One UI Home
        "com.google.android.apps.nexuslauncher", // Pixel Launcher
        "com.android.launcher3", // AOSP Launcher3 and many OEM builds of it
        "com.google.android.apps.launcher", // Pixel Launcher (older)
        "com.miui.home", // Xiaomi
        "com.mi.android.globallauncher", // POCO
        "com.huawei.android.launcher", // Huawei
        "com.hihonor.android.launcher", // Honor
        "com.oppo.launcher", // OPPO / realme
        "com.coloros.launcher",
        "net.oneplus.launcher", // OnePlus
        "com.motorola.launcher3", // Motorola
        "com.nothing.launcher", // Nothing
        "com.microsoft.launcher", // Microsoft Launcher (its own feed only)
        "com.sonymobile.home", // Sony
        "com.vivo.launcher", "com.bbk.launcher2", // vivo
    )

    private fun matches(pkg: String, prefixes: List<String>) =
        prefixes.any { pkg == it || pkg.startsWith("$it.") }

    fun classify(homePackage: String?): Kind {
        val pkg = homePackage?.trim().orEmpty()
        return when {
            pkg.isEmpty() || pkg == "android" -> Kind.NONE
            matches(pkg, ORIGAMI) -> Kind.ORIGAMI
            matches(pkg, LAWNCHAIR) -> Kind.LAWNCHAIR
            matches(pkg, NEO) -> Kind.NEO
            pkg in NO_THIRD_PARTY_FEED -> Kind.NO_THIRD_PARTY_FEED
            else -> Kind.OTHER
        }
    }

    /**
     * [USING][State.USING] when the home app is the launcher that last bound the overlay, or when
     * there is no home app to compare; otherwise [HOME_NOT_USING][State.HOME_NOT_USING].
     */
    fun state(homePackage: String?, lastBoundPackage: String?): State {
        val home = homePackage?.trim().orEmpty()
        if (home.isEmpty() || home == "android") return State.USING
        return if (home == lastBoundPackage?.trim()) State.USING else State.HOME_NOT_USING
    }

    /** The setup rows: the one for this home app first (shown), the rest under "Other launchers". */
    enum class Setup { ORIGAMI, LAWNCHAIR, PICKER, BRIDGE }

    fun primarySetup(kind: Kind): Setup = when (kind) {
        Kind.ORIGAMI -> Setup.ORIGAMI
        Kind.LAWNCHAIR -> Setup.LAWNCHAIR
        Kind.NEO -> Setup.PICKER
        Kind.NO_THIRD_PARTY_FEED, Kind.OTHER, Kind.NONE -> Setup.BRIDGE
    }

    fun otherSetups(kind: Kind): List<Setup> = Setup.entries - primarySetup(kind)
}
