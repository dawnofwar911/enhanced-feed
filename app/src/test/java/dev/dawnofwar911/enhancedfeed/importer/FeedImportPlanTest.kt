package dev.dawnofwar911.enhancedfeed.importer

import dev.dawnofwar911.enhancedfeed.importer.FeedImportPlan.Outcome
import dev.dawnofwar911.enhancedfeed.learning.InterestMigration
import kotlin.math.ln
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedImportPlanTest {
    private val origamiWeights = mapOf("t:formula 1" to 1.8, "p:bbc news" to 0.0, "s:verge" to 0.7)

    @Test fun weightsFillWhatEnhancedFeedHasNotLearned() {
        val report = FeedImportPlan.Report()
        // Enhanced Feed already learned F1 (2.4) and has an untouched (1.0) Verge weight.
        val merged = FeedImportPlan.planWeights(mapOf("t:formula 1" to 2.4, "s:verge" to 1.0, "t:godot" to 1.3), origamiWeights, false, report)!!
        assertEquals(2.4, merged.getValue("t:formula 1"), 0.0)
        assertEquals(0.0, merged.getValue("p:bbc news"), 0.0) // Origami's mute carries over
        assertEquals(0.7, merged.getValue("s:verge"), 0.0)
        assertEquals(1.3, merged.getValue("t:godot"), 0.0)
        assertEquals(2, report.counts["weights.applied"])
        assertEquals(1, report.counts["weights.kept"])
        assertEquals(Outcome.APPLIED, report.outcomes["weights"])
    }

    @Test fun weightsFeedLearningV2() {
        val now = 1_767_225_600_000L
        // Enhanced Feed's v2 model already has Formula 1 (migrated from its own v1 weight 2.4)
        val ours = InterestMigration.fromV1(mapOf("t:formula 1" to 2.4, "s:verge" to 1.0), now)
        val report = FeedImportPlan.Report()
        val merged = FeedImportPlan.planInterests(ours, origamiWeights, false, report, now = now)!!
        assertEquals(2.4, merged.multiplier("t:formula 1", now), 1e-9) // ours kept
        assertTrue(merged.isMuted("p:bbc news")) // Origami's mute carries over
        assertEquals(0.7, merged.multiplier("s:verge", now), 1e-9) // into the long-term layer
        assertEquals(ln(0.7), merged["s:verge"]!!.long, 1e-12)
        assertEquals(2, report.counts["weights.applied"])
        assertEquals(1, report.counts["weights.kept"])
        assertEquals(Outcome.APPLIED, report.outcomes["weights"])
        // The same import again changes nothing
        val again = FeedImportPlan.Report()
        assertNull(FeedImportPlan.planInterests(merged, origamiWeights, false, again, now = now + 60_000))
        assertEquals(Outcome.KEPT, again.outcomes["weights"])
    }

    @Test fun weightsOverwrite() {
        val report = FeedImportPlan.Report()
        val merged = FeedImportPlan.planWeights(mapOf("t:formula 1" to 2.4, "t:godot" to 1.3), origamiWeights, true, report)!!
        assertEquals(1.8, merged.getValue("t:formula 1"), 0.0)
        assertEquals(1.3, merged.getValue("t:godot"), 0.0) // Enhanced Feed's own extra keys stay
    }

    @Test fun weightsImportIsIdempotent() {
        val first = FeedImportPlan.planWeights(emptyMap(), origamiWeights, false, FeedImportPlan.Report())!!
        val report = FeedImportPlan.Report()
        assertNull(FeedImportPlan.planWeights(first, origamiWeights, false, report))
        assertEquals(Outcome.UNCHANGED, report.outcomes["weights"])
        assertNull(FeedImportPlan.planWeights(first, origamiWeights, true, FeedImportPlan.Report()))
    }

    @Test fun badWeightsAreSkipped() {
        val report = FeedImportPlan.Report()
        assertNull(FeedImportPlan.planWeights(emptyMap(), mapOf("t:x" to Double.NaN, "t:y" to -1.0), false, report))
    }

    @Test fun hiddenAndLikedAreUnions() {
        val report = FeedImportPlan.Report()
        val merged = FeedImportPlan.planUnion("hidden", listOf("a", "b"), listOf("b", "c", ""), max = 500, report = report)
        assertEquals(listOf("a", "b", "c"), merged)
        assertEquals(1, report.counts["hidden.applied"])
        assertNull(FeedImportPlan.planUnion("hidden", merged!!, listOf("b", "c"), 500, report))
        assertEquals(listOf("b", "c", "d"), FeedImportPlan.planUnion("liked", listOf("a", "b"), listOf("c", "d"), max = 3, report = report))
    }

    @Test fun plainValuesKeepUserChanges() {
        val report = FeedImportPlan.Report()
        // strip_f1: never set in Enhanced Feed -> Origami's false is written
        assertEquals(false, FeedImportPlan.planValue("strip_f1", null, true, false, false, report))
        // background_opacity: the user set 45 in Enhanced Feed -> kept
        assertNull(FeedImportPlan.planValue("background_opacity", 45, -1, 70, false, report))
        assertEquals(70, FeedImportPlan.planValue("background_opacity2", 45, -1, 70, true, report))
        // equal to what Enhanced Feed uses -> nothing written
        assertNull(FeedImportPlan.planValue("strip_weather", null, true, true, false, report))
        assertEquals(Outcome.APPLIED, report.outcomes["strip_f1"])
        assertEquals(Outcome.KEPT, report.outcomes["background_opacity"])
        assertEquals(Outcome.UNCHANGED, report.outcomes["strip_weather"])
    }

    @Test fun settingsByName() {
        val report = FeedImportPlan.Report()
        val writes = FeedImportPlan.planSettings(
            incoming = mapOf(
                "pref_glassBlurEnabled" to true,
                "pref_glassBlurRadius" to 32.0,
                "smartspace_football_teams" to "[{\"id\":367}]",
                "smartspace_mode" to "enhanced_glance_app",
                "pref_glassBlurStyle" to 3,
            ),
            schema = mapOf(
                "pref_glassBlurEnabled" to false,
                "pref_glassBlurRadius" to 24,
                "pref_glassBlurStyle" to "standard",
                "smartspace_football_teams" to "",
            ),
            stored = mapOf("pref_glassBlurRadius" to 40),
            overwrite = false,
            report = report,
            prefix = "feed_prefs.",
        )
        assertEquals(mapOf("pref_glassBlurEnabled" to true, "smartspace_football_teams" to "[{\"id\":367}]"), writes)
        assertEquals(listOf("feed_prefs.pref_glassBlurRadius"), report.names(Outcome.KEPT))
        assertEquals(listOf("feed_prefs.smartspace_mode"), report.names(Outcome.UNKNOWN))
        assertEquals(listOf("feed_prefs.pref_glassBlurStyle"), report.names(Outcome.INVALID))
    }

    @Test fun trustPinsOrigamisCertificates() {
        val pins = ImportTrust.TRUSTED.getValue(ImportTrust.ORIGAMI_PACKAGE)
        assertTrue(ImportTrust.ORIGAMI_RELEASE_SHA256 in pins)
        assertEquals(ImportTrust.ACCEPT_LEGACY_ORIGAMI_CI_CERT, ImportTrust.ORIGAMI_LEGACY_CI_SHA256 in pins)
        assertEquals(
            ImportTrust.ORIGAMI_RELEASE_SHA256,
            ImportTrust.normalizeSha256("71:16:A6:5A:30:DD:2C:CF:3C:D3:69:6C:65:73:F3:73:C7:A5:B5:FF:46:4D:81:6F:58:47:68:92:A6:DE:0F:FF"),
        )
        assertEquals(32, ImportTrust.bytes(ImportTrust.ORIGAMI_RELEASE_SHA256).size)
        assertArrayEquals(byteArrayOf(0x71, 0x16), ImportTrust.bytes(ImportTrust.ORIGAMI_RELEASE_SHA256).copyOf(2))
        assertNull(ImportTrust.normalizeSha256("not a hash"))
    }
}
