package com.pluvist.sachet.next

import android.Manifest
import android.app.Activity
import android.app.Instrumentation
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.service.notification.StatusBarNotification
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

/** Framework-only live activity checks using the isolated benchmark app and synthetic courses. */
class NotificationDeliveryProbe : Instrumentation() {
    @Volatile private var phase = "created"
    @Volatile private var probeThread: Thread? = null
    private val finished = AtomicBoolean(false)
    private val finishReturned = AtomicBoolean(false)
    private var caseName = "startup"

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        // Self-instrumentation should not leave adb waiting forever if an OEM
        // framework Binder call or a shared-preference load fails to return.
        Thread({
            SystemClock.sleep(25_000)
            if (!finished.get() && BuildConfig.APPLICATION_ID.endsWith(".benchmark")) {
                // Emit the last known phase before any stack collection, Binder
                // status report, or finish call which might itself be stalled.
                Log.e(PROBE_TAG, "watchdog.timeout phase=$phase")
                // Arm escape before stack collection/status IPC as either may be
                // involved in the framework stall being investigated.
                Thread({
                    SystemClock.sleep(2_000)
                    if (!finishReturned.get()) android.os.Process.killProcess(android.os.Process.myPid())
                }, "CourseProbeFinishEscape").apply { isDaemon = true; start() }
                val result = Bundle().apply {
                    putBoolean("success", false)
                    putBoolean("case_cleanup", false)
                    putBoolean("watchdogTimedOut", true)
                    putString("watchdogPhase", phase)
                    putString("ownThreadStates", ownThreadStates())
                    putString("failure", "Probe exceeded 25 seconds; force-stop the isolated benchmark if cleanup is required")
                }
                Log.e(PROBE_TAG, "timeout phase=$phase threads=${result.getString("ownThreadStates")}")
                runCatching { sendStatus(1, result) }
                // A stuck finishInstrumentation Binder call also has a bounded
                // escape; this process is guarded to the synthetic benchmark UID.
                finishProbe(Activity.RESULT_CANCELED, result)
            }
        }, "CourseProbeWatchdog").apply { isDaemon = true; start() }
        progress("onCreate", status = false)
        start()
    }

    override fun onStart() {
        probeThread = Thread.currentThread()
        progress("onStart.beforeContext")
        val result = Bundle()
        val context = targetContext.applicationContext
        progress("onStart.afterContext")
        if (!BuildConfig.APPLICATION_ID.endsWith(".benchmark") ||
            context.packageName != BuildConfig.APPLICATION_ID) {
            result.putString("failure", "Benchmark package required")
            finishProbe(Activity.RESULT_CANCELED, result)
            return
        }
        progress("snapshot.beforePrefs")
        val shared = context.getSharedPreferences("course_widget", Context.MODE_PRIVATE)
        val oldData = shared.getString("data", null)
        val oldDismissed = shared.getString("liveDismissedDay", null)
        progress("snapshot.afterPrefs")
        val manager = requireNotNull(context.getSystemService(NotificationManager::class.java))
        var host: Activity? = null
        var success = false
        try {
            progress("permissions.beforeQueries")
            val allowed = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED &&
                manager.areNotificationsEnabled()
            result.putBoolean("notificationPermission", allowed)
            check(allowed) { "Grant benchmark POST_NOTIFICATIONS before running" }
            check(manager.getNotificationChannel(LIVE)?.importance != NotificationManager.IMPORTANCE_NONE) { "Benchmark live channel is blocked" }
            progress("permissions.afterQueries")

            progress("host.launch.before")
            host = startActivitySync(Intent(context, NotificationProbeActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            progress("host.launch.after")

            caseName = "countdown"
            progress("case.begin")
            reset(context, manager)
            val now = System.currentTimeMillis()
            val midnight = CourseTimeline.dayStart(now)
            val currentStart = (now - 1_000).coerceAtLeast(midnight)
            install(context, lesson(currentStart, now + 120_000, 3))
            val current = awaitNotification(manager, LIVE) ?: error("Current-class notification missing")
            val currentTitle = current.notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString()
            val currentText = current.notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
            check(currentTitle.contains(TITLE) && Regex("[0-9]{2}:[0-9]{2}").containsMatchIn(currentTitle)) {
                "Countdown title must include course title and countdown"
            }
            check(currentText.isNotBlank()) { "Countdown content missing next class summary" }
            check(current.notification.extras.getInt(Notification.EXTRA_PROGRESS_MAX) > 0) {
                "Countdown notification must include a progress bar"
            }
            check(current.notification.flags and Notification.FLAG_ONGOING_EVENT != 0) { "Current class is not ongoing" }
            result.putBoolean("case_countdown", true)
            result.putBoolean("promotionSupported", CourseLiveActivity.supportsPromotion())
            result.putBoolean("promotedOnThisSystem", android.os.Build.VERSION.SDK_INT >= 36 &&
                current.notification.flags and Notification.FLAG_PROMOTED_ONGOING != 0)
            progress("case.passed")

            caseName = "waiting"
            progress("case.begin")
            reset(context, manager)
            val waitingNow = System.currentTimeMillis()
            val tomorrow = CourseTimeline.resolve(waitingNow, emptyList()).tomorrow
            val waitingStart = minOf(waitingNow + 120_000, tomorrow - 1_000)
            if (waitingStart > waitingNow + 1_000) {
                install(context, lesson(waitingStart, waitingStart + 45 * 60_000, 3))
                val waiting = awaitNotification(manager, LIVE) ?: error("Waiting-class notification missing")
                val title = waiting.notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString()
                val body = waiting.notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
                check(title.contains(TITLE) && Regex("[0-9]{2}:[0-9]{2}").containsMatchIn(title)) { "Waiting title must contain course title and countdown" }
                check(body.contains(PLACE)) { "Waiting content must contain exact classroom place" }
                result.putBoolean("case_waiting", true)
            } else result.putString("case_waiting", "skipped_at_midnight_boundary")
            progress("case.passed")

            caseName = "completed"
            progress("case.begin")
            reset(context, manager)
            val completedNow = System.currentTimeMillis()
            val completedEnd = completedNow - 1_000
            val completedStart = maxOf(CourseTimeline.dayStart(completedNow), completedEnd - 60_000)
            if (completedEnd > completedStart) {
                install(context, lesson(completedStart, completedEnd, 3))
                val completed = awaitNotification(manager, LIVE) ?: error("Completed-day notification missing")
                check(completed.notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString() == "课程已完成") { "Completed-day title mismatch" }
                check(completed.notification.flags and Notification.FLAG_ONGOING_EVENT == 0) { "Completed notification must be dismissible" }
                result.putBoolean("case_completed", true)
            } else result.putString("case_completed", "skipped_at_midnight_boundary")
            progress("case.passed")

            caseName = "noCourses"
            progress("case.begin")
            reset(context, manager)
            val nextDay = CourseTimeline.resolve(System.currentTimeMillis(), emptyList()).tomorrow
            install(context, lesson(nextDay + 12 * 60 * 60_000, nextDay + 13 * 60 * 60_000, 5))
            SystemClock.sleep(200)
            check(active(manager, LIVE).isEmpty()) { "Class-free day created a live activity" }
            result.putBoolean("case_no_courses", true)
            progress("case.passed")
            success = true
        } catch (error: Exception) {
            // Only synthetic-fixture assertions/permission errors are reported. Never
            // dump notification extras, all shared preferences, or account contents.
            result.putString("failure", "${error.javaClass.simpleName}: ${error.message}")
        } finally {
            try {
                caseName = "cleanup"
                progress("case.begin")
                reset(context, manager)
                result.putBoolean("case_cleanup", manager.activeNotifications.isEmpty())
                val editor = shared.edit()
                if (oldData == null) editor.remove("data") else editor.putString("data", oldData)
                if (oldDismissed == null) editor.remove("liveDismissedDay") else editor.putString("liveDismissedDay", oldDismissed)
                check(editor.commit())
                progress("case.passed")
            } catch (error: Exception) {
                success = false
                result.putBoolean("case_cleanup", false)
                result.putString("cleanupFailure", error.javaClass.simpleName)
            }
            progress("host.finish.before")
            runOnMainSync { host?.finish() }
            progress("host.finish.after")
        }
        result.putBoolean("success", success && result.getBoolean("case_cleanup"))
        progress("finish.before")
        finishProbe(if (result.getBoolean("success")) Activity.RESULT_OK else Activity.RESULT_CANCELED, result)
    }

    private fun install(context: Context, vararg lessons: JSONObject) {
        val snapshot = JSONObject().put("ready", true).put("liveActivityEnabled", true)
            .put("lessons", JSONArray(lessons.toList()))
        progress("install.prefs.before")
        check(context.getSharedPreferences("course_widget", Context.MODE_PRIVATE).edit()
            .remove("liveDismissedDay").putString("data", snapshot.toString()).commit())
        progress("install.prefs.after")
        progress("install.refresh.before")
        CourseLiveActivity.refresh(context)
        progress("install.refresh.after")
    }

    private fun reset(context: Context, manager: NotificationManager) {
        val disabled = JSONObject().put("ready", false).put("liveActivityEnabled", false)
        progress("reset.prefs.before")
        check(context.getSharedPreferences("course_widget", Context.MODE_PRIVATE).edit()
            .remove("liveDismissedDay").putString("data", disabled.toString()).commit())
        progress("reset.prefs.after")
        progress("reset.refresh.before")
        CourseLiveActivity.refresh(context)
        progress("reset.refresh.after")
        progress("reset.stopService.before")
        context.stopService(Intent(context, CourseCountdownService::class.java))
        progress("reset.stopService.after")
        progress("reset.cancelNotifications.before")
        manager.cancelAll()
        // Let a previously started countdown detach before the following fixture.
        SystemClock.sleep(250)
        manager.cancelAll()
        progress("reset.cancelNotifications.after")
    }

    private fun lesson(start: Long, end: Long, section: Int) = JSONObject()
        .put("title", TITLE).put("place", PLACE).put("start", start).put("end", end).put("section", section).put("group", "synthetic-only")

    private fun active(manager: NotificationManager, channel: String): List<StatusBarNotification> {
        progress("active.$channel.before", status = false)
        val result = manager.activeNotifications.filter { it.notification.channelId == channel }
        progress("active.$channel.after", status = false)
        return result
    }

    private fun awaitNotification(manager: NotificationManager, channel: String, timeout: Long = 2_000): StatusBarNotification? {
        val deadline = SystemClock.elapsedRealtime() + timeout
        do {
            active(manager, channel).firstOrNull()?.let { return it }
            SystemClock.sleep(100)
        } while (SystemClock.elapsedRealtime() < deadline)
        return null
    }


    private fun progress(value: String, status: Boolean = true) {
        phase = "$caseName.$value"
        Log.i(PROBE_TAG, phase)
        if (status) sendStatus(0, Bundle().apply { putString("phase", phase) })
    }

    private fun ownThreadStates(): String = Thread.getAllStackTraces().entries
        .filter { (thread, frames) -> thread === probeThread || frames.any { it.className.startsWith("com.pluvist.sachet.next.") } }
        .joinToString("; ") { (thread, frames) ->
            val own = frames.filter { it.className.startsWith("com.pluvist.sachet.next.") }.take(12)
                .joinToString(",") { "${it.className}.${it.methodName}:${it.lineNumber}" }
            "${thread.name}:${thread.state}[$own]"
        }

    private fun finishProbe(code: Int, result: Bundle) {
        if (finished.compareAndSet(false, true)) {
            finish(code, result)
            finishReturned.set(true)
        }
    }

    private companion object {
        const val LIVE = "course_live_activity"
        const val TITLE = "通知验证课程"
        const val PLACE = "测试教学楼101"
        const val PROBE_TAG = "CourseNotificationProbe"
    }
}
