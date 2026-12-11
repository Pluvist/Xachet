package com.pluvist.sachet.next

import org.junit.Assert.*
import org.junit.Test
import java.time.*

class CourseDataTest {
    @Test fun customWeekInputAcceptsMixedSeparatorsAndInclusiveRanges() {
        assertEquals(
            setOf(1, 2, 3, 5, 7, 8, 9, 59, 60),
            CustomCourseCodec.parseWeekInput(" 1~3，5, 7 - 9， 59～60, 2 "),
        )
        assertEquals(setOf(11), CustomCourseCodec.parseWeekInput("11"))
    }

    @Test fun customWeekInputRejectsIncompleteOrOutOfRangeValues() {
        for (invalid in listOf("", "1,", "1,,2", "3-1", "0,2", "60~61", "1/2", "1~", "2--5")) {
            assertEquals(invalid, null, CustomCourseCodec.parseWeekInput(invalid))
        }
    }

    private val zone = ZoneId.of("Asia/Shanghai")
    private val semester = LocalDate.of(2026, 10, 26)
    private val course = Course("1", "高等数学", "逸夫楼101", "教师", 1, 1, 2, setOf(1,2))
    private fun now(time: String) = LocalDateTime.parse("2026-10-26T$time").atZone(zone).toInstant()
    @Test fun buildingChangesDaytimeButNotEvening() {
        assertEquals(LocalTime.of(8,10), course.interval().first)
        assertEquals(LocalTime.of(9,50), course.interval().second)
        assertEquals(LessonTimes.start(9,false), LessonTimes.start(9,true))
        assertEquals(LocalTime.of(8,0), course.copy(routine="normal").interval().first)
    }
    @Test fun classBoundariesAreHalfOpen() {
        assertNotNull(CourseClock.status(listOf(course),semester,now("08:10:00"),zone).current)
        assertNull(CourseClock.status(listOf(course),semester,now("09:50:00"),zone).current)
        assertTrue(CourseClock.status(listOf(course),semester,now("09:50:00"),zone).completed)
    }
    @Test fun emptyDayDoesNotBecomeCompleted() {
        val status = CourseClock.status(emptyList(),semester,now("10:00:00"),zone)
        assertFalse(status.completed); assertNull(status.current); assertNull(status.next)
    }
    @Test fun nextCourseUsesActualBuildingTime() {
        val status = CourseClock.status(listOf(course),semester,now("08:05:00"),zone)
        assertNull(status.current); assertEquals(now("08:10:00"),status.next?.start)
    }
    @Test fun beforeSemesterHasNoFirstWeekLessons() {
        assertEquals(0,CourseClock.week(semester.minusDays(1),semester))
    }
    @Test fun breaksBetweenSectionsAreWaitingNotInClass() {
        val status=CourseClock.status(listOf(course),semester,now("09:00:00"),zone)
        assertNull(status.current);assertEquals(now("09:05:00"),status.next?.start)
        assertEquals(2,status.next?.section)
        assertEquals(now("09:50:00"),status.next?.end)
    }
    @Test fun oddAndEvenWeeks() {
        assertEquals(setOf(1,3,5,8),CourseParser.weeks("1-6周(单),8周"))
        assertEquals(setOf(2,4,6),CourseParser.weeks("1-6(双)"))
    }
    @Test(expected=IllegalArgumentException::class) fun invalidWeeksAreRejected() { CourseParser.weeks("12-1周") }
    @Test fun realServerShapeKeepsSingleSections() {
        val courses = CourseParser.fromServer("""{"kbList":[{"kcmc":"实验","cdmc":"信息科技大楼","xm":"老师","xqj":"1","jc":"2-2节","zcd":"1-2周"}]}""")
        assertEquals(2,courses.single().first); assertEquals(2,courses.single().last)
    }

    @Test fun customCoursePersistsAndDrivesHomeStatusTimelineAndReminders() {
        val custom = Course(
            id = "custom-test-1",
            title = "自定义实验课",
            place = "逸夫楼305",
            teacher = "王老师",
            weekday = 1,
            first = 3,
            last = 4,
            weeks = setOf(1, 3),
        )
        assertTrue(custom.isCustom)
        assertTrue(custom.staggered)
        assertEquals("逸夫楼", extractBuildingName(custom.place))
        assertTrue(resolveAvailableBuildings(listOf(custom, Course("2", "普通课", "明德楼101", "", 2, 1, 2, setOf(1)))).contains("明德楼"))

        val roundTrip = CustomCourseCodec.parse(CustomCourseCodec.serialize(listOf(custom))).single()
        assertEquals(custom, roundTrip)

        // Feeds Home Current & Next Course cards identically to synced courses
        val beforeClass = CourseClock.status(listOf(roundTrip), semester, now("10:00:00"), zone)
        assertNull(beforeClass.current)
        assertEquals("自定义实验课", beforeClass.next?.course?.title)
        assertEquals(now("10:30:00"), beforeClass.next?.start)

        val duringClass = CourseClock.status(listOf(roundTrip), semester, now("10:45:00"), zone)
        assertEquals("自定义实验课", duringClass.current?.course?.title)
        assertEquals("逸夫楼305", duringClass.current?.course?.place)

        // Feeds the live activity pipeline via remainingTerm -> LiveLesson
        val remaining = CourseClock.remainingTerm(listOf(roundTrip), semester, semester, zone)
        val liveLessons = remaining.map {
            LiveLesson(it.course.title, it.course.place, it.start.toEpochMilli(), it.end.toEpochMilli(), it.section, it.course.id)
        }
        val state = CourseTimeline.resolve(now("10:45:00").toEpochMilli(), liveLessons, java.util.TimeZone.getTimeZone(zone))
        assertEquals(LiveCoursePhase.IN_CLASS, state.phase)
        assertEquals("自定义实验课", state.current?.title)
    }

    @Test fun experimentServerParserHandlesUpstreamFormatsAndEdgeCases() {
        val body = """
            {
              "items": [
                {
                  "kcmc": "焊接工程实验",
                  "jsxm": "李老师",
                  "xmmc": "机器人焊接基础",
                  "syfzmc": "A1组",
                  "xmz_id": "exp-row-1",
                  "sksjdd": "星期二 [5-6节 2周,11周] 机械楼101-焊接机器人实验室 ,星期一 [3-8节 11周] 机械楼101-焊接机器人实验室 "
                },
                {
                  "kcmc": "材料加工实验",
                  "jsxm": null,
                  "xmmc": "金属备料",
                  "syfzmc": null,
                  "sksjdd": "星期一 [3-4节, 7-8节 8周] 焊接楼111-备料室 ,"
                },
                {
                  "kcmc": "基础电工实验",
                  "jsxm": "张老师",
                  "xmmc": "仪器认识",
                  "syfzmc": "第2组",
                  "sksjdd": "星期天 [1节 1-2周] 实验楼 B201"
                }
              ]
            }
        """.trimIndent()
        val parsed = CourseParser.fromExperimentServer(body)
        assertEquals(5, parsed.size)

        val tue = parsed[0]
        assertEquals("焊接工程实验", tue.title)
        assertEquals("李老师", tue.teacher)
        assertEquals("机械楼101-焊接机器人实验室", tue.place)
        assertEquals(2, tue.weekday)
        assertEquals(5, tue.first)
        assertEquals(6, tue.last)
        assertEquals(setOf(2, 11), tue.weeks)
        assertTrue(tue.isExperiment)
        assertEquals("机器人焊接基础", tue.experimentName)
        assertEquals("A1组", tue.experimentGroupName)

        val monLong = parsed[1]
        assertEquals(1, monLong.weekday)
        assertEquals(3, monLong.first)
        assertEquals(8, monLong.last)
        assertEquals(setOf(11), monLong.weeks)

        val splitFirst = parsed[2]
        val splitSecond = parsed[3]
        assertEquals("", splitFirst.teacher)
        assertEquals("", splitFirst.experimentGroupName)
        assertEquals(1, splitFirst.weekday)
        assertEquals(3, splitFirst.first)
        assertEquals(4, splitFirst.last)
        assertEquals(setOf(8), splitFirst.weeks)
        assertEquals(7, splitSecond.first)
        assertEquals(8, splitSecond.last)
        assertNotEquals(splitFirst.id, splitSecond.id)

        val sunSingle = parsed[4]
        assertEquals(7, sunSingle.weekday)
        assertEquals(1, sunSingle.first)
        assertEquals(1, sunSingle.last)
        assertEquals("实验楼 B201", sunSingle.place)
        assertEquals(setOf(1, 2), sunSingle.weeks)

        assertTrue(CourseParser.fromExperimentServer("""{"items":[]}""").isEmpty())
        assertTrue(CourseParser.fromExperimentServer("""{}""").isEmpty())
    }

    @Test fun duplicateExperimentEntriesReceiveDistinctIdsAndRejectMalformedInput() {
        val dupBody = """
            {
              "items": [
                {"kcmc": "实验A", "sksjdd": "星期一 [1-2节 1周] 逸夫楼101"},
                {"kcmc": "实验A", "sksjdd": "星期一 [1-2节 1周] 逸夫楼101"}
              ]
            }
        """.trimIndent()
        val dupCourses = CourseParser.fromExperimentServer(dupBody)
        assertEquals(2, dupCourses.size)
        assertNotEquals(dupCourses[0].id, dupCourses[1].id)

        val malformed = """
            {
              "items": [
                {"kcmc": "正常实验", "sksjdd": "星期一 [1-2节 1周] 逸夫楼101"},
                {"kcmc": "异常实验", "sksjdd": "待安排"}
              ]
            }
        """.trimIndent()
        try {
            CourseParser.fromExperimentServer(malformed)
            fail("Expected malformed experiment schedule to throw")
        } catch (_: IllegalArgumentException) {
            // Expected: atomic rejection avoids partial experiment data.
        }
    }

    @Test fun persistedExperimentCoursesRoundTripAndDriveScheduleClockAndTimeline() {
        val expBody = """
            {
              "items": [
                {
                  "kcmc": "数字电路实验",
                  "jsxm": "赵老师",
                  "xmmc": "触发器测试",
                  "syfzmc": "二班一组",
                  "sksjdd": "星期一 [3-4节 1周] 信息科技大楼402"
                }
              ]
            }
        """.trimIndent()
        val expCourses = CourseParser.fromExperimentServer(expBody)
        val combinedJson = org.json.JSONObject("""{"kbList":[{"jxb_id":"th-1","kcmc":"数字电路","cdmc":"一教101","xm":"钱老师","xqj":"2","jc":"1-2节","zcd":"1周"}]}""")
            .put(CourseParser.EXPERIMENT_COURSES_KEY, CourseParser.serializeExperimentCourses(expCourses))
            .toString()

        val restored = CourseParser.fromServer(combinedJson)
        assertEquals(2, restored.size)
        assertFalse(restored[0].isExperiment)
        val restoredExp = restored[1]
        assertTrue(restoredExp.isExperiment)
        assertEquals("触发器测试", restoredExp.experimentName)
        assertEquals("二班一组", restoredExp.experimentGroupName)
        assertTrue(restoredExp.staggered)

        val status = CourseClock.status(restored, semester, now("10:45:00"), zone)
        assertEquals("数字电路实验", status.current?.course?.title)
        assertTrue(status.current?.course?.isExperiment == true)

        val index = WeekCourseIndex(restored)
        assertEquals(listOf("数字电路实验"), index[1].days[0].map { it.course.title })

        val remaining = CourseClock.remainingTerm(listOf(restoredExp), semester, semester, zone)
        val liveLessons = remaining.map {
            LiveLesson(it.course.title, it.course.place, it.start.toEpochMilli(), it.end.toEpochMilli(), it.section, it.course.id)
        }

        // Upstream Sachet v0.12.0 legacy array JSON compatibility
        val legacyJson = """[[{"item":1,"title":"旧版实验","instructor":"陈老师","place":"南山实验室","length":2,"weeks":[2],"isExperimentCourse":true,"experimentName":"实验一","experimentGroupName":"甲组"}],[]]"""
        val legacy = CourseParser.fromLegacy(legacyJson)
        assertEquals(1, legacy.size)
        assertTrue(legacy[0].isExperiment)
        assertEquals("实验一", legacy[0].experimentName)
        assertEquals("甲组", legacy[0].experimentGroupName)
        assertEquals(3, legacy[0].first)
        assertEquals(4, legacy[0].last)
    }
}
