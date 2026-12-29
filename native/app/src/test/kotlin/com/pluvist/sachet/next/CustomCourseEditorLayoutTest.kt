package com.pluvist.sachet.next

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomCourseEditorLayoutTest {
    @Test fun courseEditorKeepsActionsVisibleUnlessTheyWouldCrowdTheForm() {
        assertEquals(false, courseEditorScrollsAsPage(720.dp, 1f))
        assertEquals(false, courseEditorScrollsAsPage(360.dp, 1f))
        assertEquals(true, courseEditorScrollsAsPage(320.dp, 1f))
        assertEquals(true, courseEditorScrollsAsPage(420.dp, 1.5f))
        assertEquals(false, courseEditorScrollsAsPage(720.dp, 1.5f))
    }

    @Test fun locationCardReservesBothInsetsAndTheGapBetweenFields() {
        // Two 16 dp insets per side, a 12 dp gap and fields of 160 and 130 dp.
        assertEquals(null, courseRoomWidth(365.dp, 96.dp, 98.dp))
        assertEquals(130.dp, courseRoomWidth(366.dp, 96.dp, 98.dp))
    }

    @Test fun courseLocationFieldsStackBeforeLabelsAreClipped() {
        assertEquals(130.dp, courseRoomWidth(386.dp, 96.dp, 98.dp))
        assertEquals(null, courseRoomWidth(316.dp, 80.dp, 98.dp))
        assertEquals(null, courseRoomWidth(386.dp, 192.dp, 98.dp))
        assertEquals(null, courseRoomWidth(356.dp, 104.dp, 130.dp))
        for (width in 240..520) {
            for (building in listOf(64, 96, 112, 140, 190)) {
                val room = courseRoomWidth(width.dp, building.dp, 105.dp) ?: continue
                assertTrue(room >= 137.dp)
                assertTrue(width.dp - 64.dp - 12.dp - room >= building.dp + 64.dp)
            }
        }
    }
}
