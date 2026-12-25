package com.pluvist.sachet.next

import androidx.compose.runtime.Immutable
import java.time.LocalTime

/**
 * Only compress time that is free in the union of the normal and staggered schedules.
 * Keeping every possible lesson interval at 1:1 makes both axes and course bars share
 * one monotonic coordinate system, including courses in different buildings.
 */
private data class EmptyTeachingGap(val start:Int,val end:Int,val displayMinutes:Int)

private val emptyTeachingGaps=listOf(
    EmptyTeachingGap(9*60+50,10*60+20,10),
    EmptyTeachingGap(12*60+10,14*60,14),
    EmptyTeachingGap(15*60+50,16*60+20,10),
    EmptyTeachingGap(18*60+10,19*60+15,14),
    EmptyTeachingGap(20*60,20*60+10,6),
    EmptyTeachingGap(20*60+55,21*60+5,6),
)

internal fun axisMinute(time:LocalTime):Float {
    val minute=time.hour*60+time.minute
    var coordinate=(minute-8*60).toFloat()
    for(gap in emptyTeachingGaps) {
        val elapsed=(minute-gap.start).coerceIn(0,gap.end-gap.start)
        coordinate-=elapsed*(1f-gap.displayMinutes.toFloat()/(gap.end-gap.start))
    }
    return coordinate
}

private const val ExamMinimumHeightMinutes=24f
private val ExamAxisBottomMinute=axisMinute(LessonTimes.end(11,false))+24f
private const val OverlapEpsilon=0.001f

@Immutable internal data class WeekCourseBlock(
    val course:Course,
    val topMinute:Float,
    val heightMinutes:Float,
    val lane:Int=0,
    val laneCount:Int=1,
)
@Immutable internal data class WeekCoursePage(val days:List<List<WeekCourseBlock>>)

private fun prepareBlock(course:Course):WeekCourseBlock {
    val (start,end)=course.interval()
    val rawTop=axisMinute(start)
    val rawBottom=axisMinute(end)
    if(course.exam==null)return WeekCourseBlock(course,rawTop,rawBottom-rawTop)
    val top=rawTop.coerceIn(0f,ExamAxisBottomMinute-ExamMinimumHeightMinutes)
    val height=(rawBottom.coerceAtMost(ExamAxisBottomMinute)-top).coerceAtLeast(ExamMinimumHeightMinutes)
    return WeekCourseBlock(course,top,height)
}

private fun WeekCourseBlock.bottomMinute()=topMinute+heightMinutes

/**
 * Split only overlapping connected groups that contain an exam. Other groups,
 * including every event on a day without exams, stay full width in input order.
 */
private fun layoutExamGroups(blocks:List<WeekCourseBlock>):List<WeekCourseBlock> {
    if(blocks.size<2||blocks.none{it.course.exam!=null})return blocks
    val ordered=blocks.indices.sortedWith(compareBy<Int>{blocks[it].topMinute}.thenBy{it})
    var laidOut:MutableList<WeekCourseBlock>?=null
    var groupStart=0
    while(groupStart<ordered.size) {
        var groupEnd=groupStart+1
        var groupBottom=blocks[ordered[groupStart]].bottomMinute()
        while(groupEnd<ordered.size&&blocks[ordered[groupEnd]].topMinute<groupBottom-OverlapEpsilon) {
            val bottom=blocks[ordered[groupEnd]].bottomMinute()
            if(bottom>groupBottom)groupBottom=bottom
            groupEnd++
        }
        val containsExam=(groupStart until groupEnd).any{blocks[ordered[it]].course.exam!=null}
        if(groupEnd-groupStart>=2&&containsExam) {
            val target=laidOut?:blocks.toMutableList().also{laidOut=it}
            val laneEnds=ArrayList<Float>()
            val lanes=IntArray(groupEnd-groupStart)
            for(position in groupStart until groupEnd) {
                val block=blocks[ordered[position]]
                val bottom=block.bottomMinute()
                var lane=laneEnds.indexOfFirst{block.topMinute>=it-OverlapEpsilon}
                if(lane<0) {
                    lane=laneEnds.size
                    laneEnds.add(bottom)
                } else {
                    laneEnds[lane]=bottom
                }
                lanes[position-groupStart]=lane
            }
            val laneCount=laneEnds.size
            for(position in groupStart until groupEnd) {
                val index=ordered[position]
                target[index]=blocks[index].copy(lane=lanes[position-groupStart],laneCount=laneCount)
            }
        }
        groupStart=groupEnd
    }
    return laidOut?:blocks
}

/** Build once per schedule revision, rather than filtering/parsing during a pager drag. */
internal class WeekCourseIndex(courses:List<Course>) {
    private val pages:List<WeekCoursePage> = run {
        val buckets=Array(60){arrayOfNulls<MutableList<WeekCourseBlock>>(7)}
        // Visit each scheduled occurrence once, retaining the input order and
        // sharing the same prepared block between all of its teaching weeks.
        courses.forEach { course ->
            val block=prepareBlock(course)
            if(course.weekday in 1..7)course.weeks.forEach { week ->
                if(week in 1..60) {
                    val days=buckets[week-1]
                    val day=course.weekday-1
                    val entries=days[day]?:ArrayList<WeekCourseBlock>().also{days[day]=it}
                    entries.add(block)
                }
            }
        }
        List(60){week->WeekCoursePage(List(7){day->
            buckets[week][day]?.let(::layoutExamGroups) ?: emptyList()
        })}
    }
    operator fun get(week:Int)=pages[week-1]
}
