package dev.bikram.obtainnext.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class AdaptiveTopAppBarObstructionTest {
    @Test
    fun expandedOrZeroWidthCapsuleReturnsUnspecified() {
        assertEquals(
            Dp.Unspecified,
            resolveCenterObstructionStart(
                railExpanded = true,
                railCollapsedStart = 480.dp,
                railCollapsedWidth = 290.dp,
                railViewportStartX = 0.dp,
                barWindowStartX = 0.dp,
                barWidth = 1250.dp,
            ),
        )
        assertEquals(
            Dp.Unspecified,
            resolveCenterObstructionStart(
                railExpanded = false,
                railCollapsedStart = 480.dp,
                railCollapsedWidth = 0.dp,
                railViewportStartX = 0.dp,
                barWindowStartX = 0.dp,
                barWidth = 1250.dp,
            ),
        )
    }

    @Test
    fun singlePaneWideScreenUsesExactLocalOffsetEvenForLongTitles() {
        val result = resolveCenterObstructionStart(
            railExpanded = false,
            railCollapsedStart = 480.dp,
            railCollapsedWidth = 290.dp,
            railViewportStartX = 0.dp,
            barWindowStartX = 0.dp,
            barWidth = 1250.dp,
        )
        assertEquals(480.dp, result)

        // Even with tight room, an expandable bar keeps its local offset (largeTitle unaffected).
        assertEquals(
            480.dp,
            resolveCenterObstructionStart(
                railExpanded = false,
                railCollapsedStart = 480.dp,
                railCollapsedWidth = 290.dp,
                railViewportStartX = 0.dp,
                barWindowStartX = 0.dp,
                barWidth = 1250.dp,
                expandable = true,
            ),
        )
    }

    @Test
    fun twoPaneLeftListPaneOnlyAvoidsWhenIntersecting() {
        // 1250dp tablet: 420dp list pane, capsule starts at 480dp -> no intersection.
        assertEquals(
            Dp.Unspecified,
            resolveCenterObstructionStart(
                railExpanded = false,
                railCollapsedStart = 480.dp,
                railCollapsedWidth = 290.dp,
                railViewportStartX = 0.dp,
                barWindowStartX = 0.dp,
                barWidth = 420.dp,
            ),
        )

        // 840dp tablet: 302.4dp list pane slightly intersects capsule at 280dp with ample room.
        assertEquals(
            280.dp,
            resolveCenterObstructionStart(
                railExpanded = false,
                railCollapsedStart = 280.dp,
                railCollapsedWidth = 280.dp,
                railViewportStartX = 0.dp,
                barWindowStartX = 0.dp,
                barWidth = 302.4.dp,
            ),
        )

        // Capsule entirely to the left of a right-hand pane -> no intersection.
        assertEquals(
            Dp.Unspecified,
            resolveCenterObstructionStart(
                railExpanded = false,
                railCollapsedStart = 100.dp,
                railCollapsedWidth = 280.dp,
                railViewportStartX = 0.dp,
                barWindowStartX = 500.dp,
                barWidth = 400.dp,
            ),
        )
    }

    @Test
    fun twoPaneRightDetailPaneHidesWhenTightAndAvoidsWhenWideEnough() {
        // Detail pane starts at 421dp, capsule starts at 480dp -> 59dp local start, too tight.
        assertEquals(
            0.dp,
            resolveCenterObstructionStart(
                railExpanded = false,
                railCollapsedStart = 480.dp,
                railCollapsedWidth = 290.dp,
                railViewportStartX = 0.dp,
                barWindowStartX = 421.dp,
                barWidth = 829.dp,
            ),
        )

        // Capsule left edge overlaps or passes the bar's leading origin -> 0.dp.
        assertEquals(
            0.dp,
            resolveCenterObstructionStart(
                railExpanded = false,
                railCollapsedStart = 280.dp,
                railCollapsedWidth = 280.dp,
                railViewportStartX = 0.dp,
                barWindowStartX = 303.4.dp,
                barWidth = 536.6.dp,
            ),
        )

        // Wider gap (240dp local start -> 192dp available) keeps title left-aligned beside capsule.
        assertEquals(
            240.dp,
            resolveCenterObstructionStart(
                railExpanded = false,
                railCollapsedStart = 540.dp,
                railCollapsedWidth = 290.dp,
                railViewportStartX = 0.dp,
                barWindowStartX = 300.dp,
                barWidth = 950.dp,
            ),
        )
    }

    @Test
    fun horizontalSafeAreaInsetsAreIncludedInLocalConversion() {
        // Rail viewport is pushed 24dp by a display cutout; bar content also has 24dp internal left inset.
        // Window capsule start = 24 + 480 = 504; bar inner content start = 0 + 24 = 24 -> local = 480.
        assertEquals(
            480.dp,
            resolveCenterObstructionStart(
                railExpanded = false,
                railCollapsedStart = 480.dp,
                railCollapsedWidth = 290.dp,
                railViewportStartX = 24.dp,
                barWindowStartX = 0.dp,
                barStartInsetPadding = 24.dp,
                barWidth = 1250.dp,
            ),
        )
        // Bar itself starts at 24dp window X and adds 24dp inner padding -> local = 504 - 48 = 456.
        assertEquals(
            456.dp,
            resolveCenterObstructionStart(
                railExpanded = false,
                railCollapsedStart = 480.dp,
                railCollapsedWidth = 290.dp,
                railViewportStartX = 24.dp,
                barWindowStartX = 24.dp,
                barStartInsetPadding = 24.dp,
                barWidth = 1226.dp,
            ),
        )
    }

    @Test
    fun rtlHidesCompactTitleWhenIntersectingWithoutMisplacingIt() {
        assertEquals(
            0.dp,
            resolveCenterObstructionStart(
                railExpanded = false,
                railCollapsedStart = 480.dp,
                railCollapsedWidth = 290.dp,
                railViewportStartX = 0.dp,
                barWindowStartX = 0.dp,
                barWidth = 1250.dp,
                layoutDirection = LayoutDirection.Rtl,
            ),
        )
        assertEquals(
            Dp.Unspecified,
            resolveCenterObstructionStart(
                railExpanded = false,
                railCollapsedStart = 480.dp,
                railCollapsedWidth = 290.dp,
                railViewportStartX = 0.dp,
                barWindowStartX = 0.dp,
                barWidth = 420.dp,
                layoutDirection = LayoutDirection.Rtl,
            ),
        )
    }

    @Test
    fun expandableCompactRowUsesExactOffsetInsteadOfTightHide() {
        assertEquals(
            80.dp,
            resolveCenterObstructionStart(
                railExpanded = false,
                railCollapsedStart = 500.dp,
                railCollapsedWidth = 290.dp,
                railViewportStartX = 0.dp,
                barWindowStartX = 420.dp,
                barWidth = 830.dp,
                expandable = true,
            ),
        )
    }
}
