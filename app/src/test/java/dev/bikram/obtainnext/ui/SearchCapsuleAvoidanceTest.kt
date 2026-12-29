package dev.bikram.obtainnext.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchCapsuleAvoidanceTest {
    @Test
    fun capsuleIntersectionMatchesWideAndMediumTwoPaneGeometry() {
        // 1250dp tablet: left list pane 0..420dp, capsule centered at 480..770dp -> no overlap.
        assertFalse(
            doesCollapsedCapsuleIntersectHorizontally(
                railCollapsedStart = 480.dp,
                railCollapsedWidth = 290.dp,
                railViewportStartX = 0.dp,
                targetWindowStartX = 0.dp,
                targetWidth = 420.dp,
            ),
        )
        // Same 1250dp tablet: right detail pane 421..1250dp contains the capsule -> overlap.
        assertTrue(
            doesCollapsedCapsuleIntersectHorizontally(
                railCollapsedStart = 480.dp,
                railCollapsedWidth = 290.dp,
                railViewportStartX = 0.dp,
                targetWindowStartX = 421.dp,
                targetWidth = 829.dp,
            ),
        )
        // 840dp tablet: left list pane 0..302.4dp intersects capsule starting at 280dp.
        assertTrue(
            doesCollapsedCapsuleIntersectHorizontally(
                railCollapsedStart = 280.dp,
                railCollapsedWidth = 280.dp,
                railViewportStartX = 0.dp,
                targetWindowStartX = 0.dp,
                targetWidth = 302.4.dp,
            ),
        )
        // Non-zero rail viewport start (e.g. left display cutout shifts rail right by 24dp).
        assertFalse(
            doesCollapsedCapsuleIntersectHorizontally(
                railCollapsedStart = 260.dp,
                railCollapsedWidth = 80.dp,
                railViewportStartX = 24.dp, // capsule window X = 284..364
                targetWindowStartX = 0.dp,
                targetWidth = 280.dp,
            ),
        )
        assertTrue(
            doesCollapsedCapsuleIntersectHorizontally(
                railCollapsedStart = 260.dp,
                railCollapsedWidth = 80.dp,
                railViewportStartX = 24.dp,
                targetWindowStartX = 280.dp,
                targetWidth = 300.dp,
            ),
        )
    }

    @Test
    fun capsuleIntersectionTreatsTouchingEdgesAndInvalidSizesAsNonIntersecting() {
        // Capsule ends exactly where target starts.
        assertFalse(
            doesCollapsedCapsuleIntersectHorizontally(
                railCollapsedStart = 400.dp,
                railCollapsedWidth = 80.dp, // capsule 400..480
                railViewportStartX = 0.dp,
                targetWindowStartX = 480.dp,
                targetWidth = 400.dp,
            ),
        )
        // Capsule starts exactly where target ends.
        assertFalse(
            doesCollapsedCapsuleIntersectHorizontally(
                railCollapsedStart = 420.dp,
                railCollapsedWidth = 80.dp, // capsule 420..500
                railViewportStartX = 0.dp,
                targetWindowStartX = 0.dp,
                targetWidth = 420.dp,
            ),
        )
        assertFalse(
            doesCollapsedCapsuleIntersectHorizontally(
                railCollapsedStart = 100.dp,
                railCollapsedWidth = 0.dp,
                railViewportStartX = 0.dp,
                targetWindowStartX = 0.dp,
                targetWidth = 420.dp,
            ),
        )
        assertFalse(
            doesCollapsedCapsuleIntersectHorizontally(
                railCollapsedStart = 100.dp,
                railCollapsedWidth = 80.dp,
                railViewportStartX = 0.dp,
                targetWindowStartX = 0.dp,
                targetWidth = 0.dp,
            ),
        )
    }

    @Test
    fun searchTopPaddingOnlyAvoidsIntersectingContainersAndScalesWithMorphProgress() {
        val clearance = 52.dp
        // 1250dp left list pane: capsule at 480..770 does not intersect -> 0.dp even when collapsed
        // (no unconditional ~52-56dp blank strip above search field).
        assertEquals(
            0.dp,
            resolveSearchTopPaddingAvoidance(
                railCollapsedStart = 480.dp,
                railCollapsedWidth = 290.dp,
                railViewportStartX = 0.dp,
                containerWindowStartX = 0.dp,
                containerWidth = 420.dp,
                capsuleClearance = clearance,
                railProgress = 0f,
            ),
        )
        // Intersecting container (840dp left pane, or single pane): full avoidance when collapsed,
        // proportional avoidance during morph, zero when fully expanded.
        assertEquals(
            52.dp,
            resolveSearchTopPaddingAvoidance(
                railCollapsedStart = 280.dp,
                railCollapsedWidth = 280.dp,
                railViewportStartX = 0.dp,
                containerWindowStartX = 0.dp,
                containerWidth = 302.4.dp,
                capsuleClearance = clearance,
                railProgress = 0f,
            ),
        )
        assertEquals(
            26.dp,
            resolveSearchTopPaddingAvoidance(
                railCollapsedStart = 280.dp,
                railCollapsedWidth = 280.dp,
                railViewportStartX = 0.dp,
                containerWindowStartX = 0.dp,
                containerWidth = 302.4.dp,
                capsuleClearance = clearance,
                railProgress = 0.5f,
            ),
        )
        assertEquals(
            0.dp,
            resolveSearchTopPaddingAvoidance(
                railCollapsedStart = 280.dp,
                railCollapsedWidth = 280.dp,
                railViewportStartX = 0.dp,
                containerWindowStartX = 0.dp,
                containerWidth = 302.4.dp,
                capsuleClearance = clearance,
                railProgress = 1f,
            ),
        )
    }

    @Test
    fun remainingStartInsetUsesUnionAndExcludesAncestorConsumedInsets() {
        val density = Density(1f)
        // Cutout 24dp + nav bar 16dp on left: union is max(24,16)=24, NOT sum(24+16=40).
        assertEquals(
            24,
            remainingWindowStartInset(
                displayCutout = WindowInsets(left = 24, top = 0, right = 0, bottom = 0),
                navigationBars = WindowInsets(left = 16, top = 0, right = 16, bottom = 0),
                consumedInsets = WindowInsets(0, 0, 0, 0),
                density = density,
                layoutDirection = LayoutDirection.Ltr,
            ),
        )
        // Navigation bar wider than cutout.
        assertEquals(
            32,
            remainingWindowStartInset(
                displayCutout = WindowInsets(left = 12, top = 0, right = 12, bottom = 0),
                navigationBars = WindowInsets(left = 32, top = 0, right = 32, bottom = 0),
                consumedInsets = WindowInsets(0, 0, 0, 0),
                density = density,
                layoutDirection = LayoutDirection.Ltr,
            ),
        )
        // TwoPaneLayout already consumed all horizontal cutout/navbar insets -> 0dp left in bar.
        assertEquals(
            0,
            remainingWindowStartInset(
                displayCutout = WindowInsets(left = 24, top = 0, right = 24, bottom = 0),
                navigationBars = WindowInsets(left = 16, top = 0, right = 16, bottom = 0),
                consumedInsets = WindowInsets(left = 24, top = 0, right = 24, bottom = 0),
                density = density,
                layoutDirection = LayoutDirection.Ltr,
            ),
        )
        // Partial consumption (only 10dp consumed horizontally) -> exact remaining difference.
        assertEquals(
            14,
            remainingWindowStartInset(
                displayCutout = WindowInsets(left = 24, top = 0, right = 24, bottom = 0),
                navigationBars = WindowInsets(left = 16, top = 0, right = 16, bottom = 0),
                consumedInsets = WindowInsets(left = 10, top = 0, right = 10, bottom = 0),
                density = density,
                layoutDirection = LayoutDirection.Ltr,
            ),
        )
        // Over-consumption clamps at 0.
        assertEquals(
            0,
            remainingWindowStartInset(
                displayCutout = WindowInsets(left = 12, top = 0, right = 12, bottom = 0),
                navigationBars = WindowInsets(0, 0, 0, 0),
                consumedInsets = WindowInsets(left = 20, top = 0, right = 20, bottom = 0),
                density = density,
                layoutDirection = LayoutDirection.Ltr,
            ),
        )
    }
}
