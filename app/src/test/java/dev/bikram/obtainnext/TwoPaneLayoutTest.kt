package dev.bikram.obtainnext

import dev.bikram.obtainnext.ui.*
import org.junit.Assert.*
import org.junit.Test

class TwoPaneLayoutTest {
    @Test fun expandedBreakpoint() {
        assertFalse(shouldUseTwoPane(599f))
        assertFalse(shouldUseTwoPane(839.99f))
        assertTrue(shouldUseTwoPane(840f))
        assertTrue(shouldUseTwoPane(1280f))
    }

    @Test fun listWidthIsBoundedAndMonotone() {
        assertEquals(302.4f, listPaneWidthDp(840f), 0.001f)
        assertEquals(324f, listPaneWidthDp(900f), 0.001f)
        assertEquals(420f, listPaneWidthDp(1280f), 0f)
        for (i in 0..2000) {
            val width = listPaneWidthDp(i.toFloat())
            assertTrue(width in 300f..420f && width <= listPaneWidthDp(i + 1f))
        }
    }

    @Test fun backUnwindsPagesBeforeSelection() {
        assertEquals(TwoPaneBackAction.CLOSE_APPEARANCE, twoPaneBackAction(true, 3, "a"))
        for (tab in 1..3) assertEquals(TwoPaneBackAction.OPEN_APPS_TAB, twoPaneBackAction(false, tab, "a"))
        assertEquals(TwoPaneBackAction.CLEAR_DETAIL, twoPaneBackAction(false, 0, "a"))
        assertEquals(TwoPaneBackAction.EXIT_SYSTEM, twoPaneBackAction(false, 0, null))
    }

    @Test fun autoSelectOnlyOnFreshExpandedList() {
        assertTrue(shouldAutoSelect(true, 0, null, false))
        assertFalse(shouldAutoSelect(true, 0, null, true))
        assertFalse(shouldAutoSelect(false, 0, null, false))
        assertFalse(shouldAutoSelect(true, 1, null, false))
        assertFalse(shouldAutoSelect(true, 0, "a", false))
    }
}
