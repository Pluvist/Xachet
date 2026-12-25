package com.pluvist.sachet.next

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExamTimeTest {
    @Test fun parsesOriginalExamFormat() {
        assertEquals(
            ExamTiming(LocalDate.of(2026, 12, 15).atTime(14, 0), LocalDate.of(2026, 12, 15).atTime(16, 0)),
            ExamPresentation.parse("2026-12-15(14:00-16:00)"),
        )
        assertEquals(
            ExamTiming(LocalDate.of(2026, 12, 23).atTime(9, 0), LocalDate.of(2026, 12, 23).atTime(11, 0)),
            ExamPresentation.parse("2026-12-23(9:00-11:00)"),
        )
    }

    @Test fun acceptsBracketsSpacesAndDashVariants() {
        assertEquals(
            ExamTiming(LocalDate.of(2027, 1, 4).atTime(10, 30), LocalDate.of(2027, 1, 4).atTime(12, 30)),
            ExamPresentation.parse("2027-1-4 （ 10:30 – 12:30 ）"),
        )
        assertEquals(
            ExamTiming(LocalDate.of(2026, 12, 1).atTime(9, 0), LocalDate.of(2026, 12, 1).atTime(11, 0)),
            ExamPresentation.parse("2026-12-01 09:00–11:00"),
        )
        assertEquals(
            ExamTiming(LocalDate.of(2026, 12, 1).atTime(9, 0), LocalDate.of(2026, 12, 1).atTime(11, 0)),
            ExamPresentation.parse("2026-12-01【09:00—11:00】"),
        )
        assertEquals(
            ExamTiming(LocalDate.of(2026, 12, 1).atTime(9, 0), LocalDate.of(2026, 12, 1).atTime(11, 0)),
            ExamPresentation.parse("2026-12-01（9：00－11：00）"),
        )
    }

    @Test fun rejectsInvalidOrMissingTimes() {
        assertNull(ExamPresentation.parse("待安排"))
        assertNull(ExamPresentation.parse("2026-02-30(09:00-11:00)"))
        assertNull(ExamPresentation.parse("2026-13-01(09:00-11:00)"))
        assertNull(ExamPresentation.parse("2026-12-15(25:00-26:00)"))
        assertNull(ExamPresentation.parse("2026-12-15(09:60-11:00)"))
        assertNull(ExamPresentation.parse("2026-12-15(16:00-14:00)"))
        assertNull(ExamPresentation.parse("2026-12-15(14:00-14:00)"))
    }
}
