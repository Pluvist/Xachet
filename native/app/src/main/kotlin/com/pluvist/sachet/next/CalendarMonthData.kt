package com.pluvist.sachet.next

import java.time.LocalDate
import java.time.YearMonth

/** Counts lesson sections without allocating instants and per-section lesson objects per cell. */
internal object CalendarMonthData {
    fun counts(weekIndex:WeekCourseIndex,semester:LocalDate,month:YearMonth):Map<Int,Int> = buildMap {
        for(day in 1..month.lengthOfMonth()) {
            val date=month.atDay(day)
            val week=CourseClock.week(date,semester)
            if (week !in 1..60) continue
            val count = weekIndex[week].days[date.dayOfWeek.value - 1].sumOf { it.course.last - it.course.first + 1 }
            if(count>0)put(day,count)
        }
    }
}
