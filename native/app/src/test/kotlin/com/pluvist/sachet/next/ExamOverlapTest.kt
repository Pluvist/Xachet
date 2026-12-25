package com.pluvist.sachet.next

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class ExamOverlapTest {
    private val axisBottom=axisMinute(LessonTimes.end(11,false))+24f

    private fun examTiming(weekday:Int,start:LocalTime,end:LocalTime):ExamTiming {
        val date=LocalDate.of(2026,12,14).plusDays((weekday-1).toLong())
        return ExamTiming(LocalDateTime.of(date,start),LocalDateTime.of(date,end))
    }

    private fun course(
        id:String,
        weekday:Int=2,
        first:Int=1,
        last:Int=2,
        weeks: Set<Int> = setOf(1),
        place:String="一教",
        exam:Pair<LocalTime,LocalTime>?=null,
    ):Course {
        val base=Course(id,id,place,"",weekday,first,last,weeks)
        return if(exam==null)base else base.copy(exam=examTiming(weekday,exam.first,exam.second))
    }

    @Test fun normalSessionsAndOrdinaryExamsUseExactAxisCoordinates() {
        val normal=course("normal",weekday=3,first=1,last=2)
        val exam=course("exam",weekday=2,exam=LocalTime.of(14,0) to LocalTime.of(16,0))
        val index=WeekCourseIndex(listOf(normal,exam))
        val normalBlock=index[1].days[2].single()
        assertEquals(axisMinute(LessonTimes.start(1,false)),normalBlock.topMinute,0f)
        assertEquals(
            axisMinute(LessonTimes.end(2,false))-axisMinute(LessonTimes.start(1,false)),
            normalBlock.heightMinutes,
            0f,
        )
        assertEquals(0,normalBlock.lane)
        assertEquals(1,normalBlock.laneCount)
        val examBlock=index[1].days[1].single()
        assertEquals(axisMinute(LocalTime.of(14,0)),examBlock.topMinute,0f)
        assertEquals(
            axisMinute(LocalTime.of(16,0))-axisMinute(LocalTime.of(14,0)),
            examBlock.heightMinutes,
            0f,
        )
        assertEquals(0,examBlock.lane)
        assertEquals(1,examBlock.laneCount)
    }

    @Test fun earlyAndLateExamsAreClampedIntoTheVisibleWeekAxis() {
        val early=course("early",weekday=1,exam=LocalTime.of(7,30) to LocalTime.of(8,30))
        val earlyShort=course("early-short",weekday=2,exam=LocalTime.of(7,50) to LocalTime.of(7,55))
        val earlyWhole=course("early-whole",weekday=3,exam=LocalTime.of(6,30) to LocalTime.of(7,45))
        val late=course("late",weekday=4,exam=LocalTime.of(21,30) to LocalTime.of(23,0))
        val lateShort=course("late-short",weekday=5,exam=LocalTime.of(22,30) to LocalTime.of(23,0))
        val index=WeekCourseIndex(listOf(early,earlyShort,earlyWhole,late,lateShort))

        val earlyBlock=index[1].days[0].single()
        assertEquals(0f,earlyBlock.topMinute,0f)
        assertEquals(axisMinute(LocalTime.of(8,30)),earlyBlock.topMinute+earlyBlock.heightMinutes,0f)
        for(weekday in listOf(2,3)) {
            val block=index[1].days[weekday-1].single()
            assertEquals(0f,block.topMinute,0f)
            assertEquals(24f,block.heightMinutes,0f)
        }

        val lateBlock=index[1].days[3].single()
        assertEquals(axisMinute(LocalTime.of(21,30)),lateBlock.topMinute,0f)
        assertEquals(axisBottom,lateBlock.topMinute+lateBlock.heightMinutes,0f)
        val shortLate=index[1].days[4].single()
        assertEquals(axisBottom-24f,shortLate.topMinute,0f)
        assertEquals(24f,shortLate.heightMinutes,0f)
        assertEquals(axisBottom,shortLate.topMinute+shortLate.heightMinutes,0f)

        for(block in index[1].days.flatten()) {
            assertTrue(block.topMinute>=0f)
            assertTrue(block.topMinute+block.heightMinutes<=axisBottom+0.001f)
        }
    }

    @Test fun shortLunchExamGetsVisibleMinimumHeightAtItsExactStart() {
        val start=LocalTime.of(12,30)
        val end=LocalTime.of(12,40)
        val exam=course("lunch",weekday=2,exam=start to end)
        val block=WeekCourseIndex(listOf(exam))[1].days[1].single()
        assertTrue(axisMinute(end)-axisMinute(start)<24f)
        assertEquals(axisMinute(start),block.topMinute,0f)
        assertEquals(24f,block.heightMinutes,0f)
        assertTrue(block.topMinute+block.heightMinutes<=axisBottom)
    }

    @Test fun onlyOverlappingGroupsContainingExamsSplitIntoLanesAndKeepInputOrder() {
        val morning=course("morning",weekday=2,first=1,last=2)
        val overlap=course("overlap",weekday=2,first=6,last=6)
        val exam=course("exam",weekday=2,exam=LocalTime.of(14,0) to LocalTime.of(16,0))
        val evening=course("evening",weekday=2,first=9,last=10)
        val blocks=WeekCourseIndex(listOf(morning,overlap,exam,evening))[1].days[1]
        assertEquals(listOf("morning","overlap","exam","evening"),blocks.map{it.course.id})
        val byId=blocks.associateBy{it.course.id}

        assertEquals(0,byId.getValue("morning").lane)
        assertEquals(1,byId.getValue("morning").laneCount)
        assertEquals(0,byId.getValue("evening").lane)
        assertEquals(1,byId.getValue("evening").laneCount)

        val examBlock=byId.getValue("exam")
        val overlapBlock=byId.getValue("overlap")
        assertEquals(2,examBlock.laneCount)
        assertEquals(2,overlapBlock.laneCount)
        assertEquals(setOf(0,1),setOf(examBlock.lane,overlapBlock.lane))
        assertEquals(0,examBlock.lane)
        assertEquals(1,overlapBlock.lane)
    }

    @Test fun greedyLanesReuseColumnsAcrossTransitiveExamOverlaps() {
        val first=course("first",weekday=3,first=1,last=1)
        val middle=course("exam",weekday=3,exam=LocalTime.of(8,30) to LocalTime.of(9,30))
        val third=course("third",weekday=3,first=2,last=2)
        val blocks=WeekCourseIndex(listOf(first,middle,third))[1].days[2]
        val byId=blocks.associateBy{it.course.id}
        assertTrue(blocks.all{it.laneCount==2})
        assertEquals(0,byId.getValue("first").lane)
        assertEquals(1,byId.getValue("exam").lane)
        assertEquals(0,byId.getValue("third").lane)
    }

    @Test fun clampedEarlyExamSplitsWithLessonItVisuallyOverlaps() {
        val lesson=course("lesson",weekday=6,first=1,last=1)
        val exam=course("exam",weekday=6,exam=LocalTime.of(7,30) to LocalTime.of(8,20))
        val blocks=WeekCourseIndex(listOf(lesson,exam))[1].days[5]
        assertEquals(listOf("lesson","exam"),blocks.map{it.course.id})
        assertTrue(blocks.all{it.laneCount==2})
        assertEquals(setOf(0,1),blocks.map{it.lane}.toSet())
    }

    @Test fun touchingExamWindowsDoNotCreateFalseOverlap() {
        val first=course("first",weekday=4,exam=LocalTime.of(14,0) to LocalTime.of(15,0))
        val second=course("second",weekday=4,exam=LocalTime.of(15,0) to LocalTime.of(16,0))
        val blocks=WeekCourseIndex(listOf(first,second))[1].days[3]
        assertEquals(listOf("first","second"),blocks.map{it.course.id})
        assertTrue(blocks.all{it.lane==0&&it.laneCount==1})
    }

    @Test fun examLaneCopiesStayPerWeekWhileExamFreeDaysKeepSharedBlocks() {
        val exam=course("exam",weekday=2,weeks=setOf(1,2),exam=LocalTime.of(14,0) to LocalTime.of(16,0))
        val overlap=course("overlap",weekday=2,weeks=setOf(2),first=6,last=6)
        val plainA=course("plain-a",weekday=5,weeks=setOf(1,2),first=5,last=6)
        val plainB=course("plain-b",weekday=5,weeks=setOf(1,2),first=1,last=2)
        val index=WeekCourseIndex(listOf(exam,overlap,plainA,plainB))

        val week1Exam=index[1].days[1].single()
        assertEquals(0,week1Exam.lane)
        assertEquals(1,week1Exam.laneCount)
        val week2Blocks=index[2].days[1]
        assertEquals(listOf("exam","overlap"),week2Blocks.map{it.course.id})
        assertTrue(week2Blocks.all{it.laneCount==2})
        assertEquals(setOf(0,1),week2Blocks.map{it.lane}.toSet())
        assertNotSame(week1Exam,week2Blocks[0])

        val plainWeek1=index[1].days[4]
        val plainWeek2=index[2].days[4]
        assertEquals(listOf("plain-a","plain-b"),plainWeek1.map{it.course.id})
        assertSame(plainWeek1[0],plainWeek2[0])
        assertSame(plainWeek1[1],plainWeek2[1])
        assertTrue(plainWeek1.all{it.lane==0&&it.laneCount==1})
        assertSame(index[1],index[1])
    }
}
