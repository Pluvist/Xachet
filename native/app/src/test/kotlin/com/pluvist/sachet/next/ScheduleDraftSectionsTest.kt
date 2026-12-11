package com.pluvist.sachet.next

import org.junit.Assert.assertEquals
import org.junit.Test

class ScheduleDraftSectionsTest {
    private fun start(section: Int) = ScheduleDraftSections.start(section, false)
    private fun end(section: Int) = ScheduleDraftSections.end(section, false)
    private fun center(section: Int) = (start(section) + end(section)) / 2f

    @Test fun stationaryHoldSelectsOneSectionEvenInTheLunchGap() {
        assertEquals(1..1, ScheduleDraftSections.range(center(1), center(1)))
        val nearAfternoon = start(5) - 5f
        assertEquals(5..5, ScheduleDraftSections.range(nearAfternoon, nearAfternoon))
    }

    @Test fun draggingSnapsToTheBoundaryOnTheDraggedSide() {
        assertEquals(3..7, ScheduleDraftSections.range(center(3), end(7) + 2f))
        assertEquals(2..7, ScheduleDraftSections.range(center(7), start(2) - 2f))
    }

    @Test fun draggingPastEitherEndKeepsTheSelectionWithinTheTimetable() {
        assertEquals(1..6, ScheduleDraftSections.range(center(6), -1000f))
        assertEquals(6..11, ScheduleDraftSections.range(center(6), 10000f))
    }

    @Test fun newCourseRejectsOverlapInAnIntersectingWeekAndAllowsAdjacentTimes() {
        val existing = Course("server", "已有课程", "第一教学楼201", "", 2, 1, 2, setOf(1, 3))
        val sameTime = existing.copy(id = "custom-new", title = "新课程", weeks = setOf(2, 3))
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            requireAvailableCourseTime(sameTime, listOf(existing))
        }
        requireAvailableCourseTime(sameTime.copy(weeks = setOf(2)), listOf(existing))
        requireAvailableCourseTime(sameTime.copy(first = 3, last = 4), listOf(existing))
        requireAvailableCourseTime(sameTime.copy(weekday = 3), listOf(existing))
        requireAvailableCourseTime(existing.copy(title = "同一课程编辑"), listOf(existing))
    }

    @Test fun savedStaggeredCourseReturnsToTheStaggeredTimeBand() {
        val geometry = ScheduleDraftGeometry(androidx.compose.ui.geometry.Offset(25f, 50f), 30f, 2f)
        val slot = ScheduleDraftSlot(1, 1, 1, 2)
        val regular = geometry.snapped(slot)
        val staggered = geometry.snapped(slot, staggered = true)
        assertEquals(20f, staggered.top - regular.top, 0.001f)
        assertEquals(20f, staggered.bottom - regular.bottom, 0.001f)
    }

    @Test fun automaticRoutineUsesTheBuildingRatherThanTheRoomNumber() {
        val course = Course("custom-room", "自定义课程", "第一教学楼204", "", 2, 1, 2, setOf(1))
        assertEquals(java.time.LocalTime.of(8, 0), course.interval().first)
        for (building in listOf("逸夫楼", "信息科技大楼", "信科楼")) {
            val staggered = course.copy(place = "${building}204")
            assertEquals(java.time.LocalTime.of(8, 10), staggered.interval().first)
            assertEquals(java.time.LocalTime.of(8, 0), staggered.copy(routine = "normal").interval().first)
        }
    }
}
