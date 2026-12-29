package com.emilioeh.voicenotes

import android.Manifest
import android.content.Intent
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.emilioeh.voicenotes.data.OutputType
import com.emilioeh.voicenotes.data.Recording
import com.emilioeh.voicenotes.data.Segment
import com.emilioeh.voicenotes.ui.AppViewModel
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w480dp-h758dp-notnight")
class VoxWrongDayHiddenTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app get() = ApplicationProvider.getApplicationContext<VoiceNotesApp>()

    @Before fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.RECORD_AUDIO)
        compose.mainClock.autoAdvance = false
    }

    private fun weekday(d: LocalDate): String =
        d.format(DateTimeFormatter.ofPattern("EEEE", Locale.getDefault()))

    private fun overnightZones(): Pair<TimeZone, TimeZone> {
        val utcHour = ZonedDateTime.now(ZoneOffset.UTC).hour
        val off1 = when {
            utcHour in 11..22 -> 22 - utcHour
            utcHour == 23 -> -1
            else -> -2 - utcHour
        }
        val off2 = off1 + 3
        val z1 = TimeZone.getTimeZone(String.format(Locale.US, "GMT%+03d:00", off1))
        val z2 = TimeZone.getTimeZone(String.format(Locale.US, "GMT%+03d:00", off2))
        return z1 to z2
    }

    private fun seedTodayRecording(c: VoiceNotesApp, day: LocalDate, zone: TimeZone) {
        c.store.recordings.value.forEach { c.store.delete(it.id) }
        val ms = day.atTime(9, 0).atZone(zone.toZoneId()).toInstant().toEpochMilli()
        val rec = c.store.create("Morning walk note", "recorded", "wav", createdAt = ms, titleBy = Recording.TITLE_AI)
        c.store.save(rec.copy(durationMs = 60_000L))
        c.store.saveTranscript(rec.id, listOf(Segment(0, 4_000, "Sunny morning.", 0)), model = "seeded", language = "en")
        c.store.saveOutput(rec.id, OutputType.SUMMARY, "## Overview\nSunny morning walk.")
    }

    private fun waitFor(label: String, check: () -> Boolean) {
        repeat(80) {
            if (check()) {
                compose.mainClock.advanceTimeBy(400)
                return
            }
            Thread.sleep(30)
            compose.mainClock.advanceTimeBy(100)
        }
        throw AssertionError("Never showed: $label")
    }

    private fun scrollTodayToRecent(day1: LocalDate) {
        waitFor("today-list") { compose.onAllNodesWithText(weekday(day1), substring = true).fetchSemanticsNodes().isNotEmpty() }
        repeat(4) {
            if (compose.onAllNodesWithText("Morning walk note", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()) {
                return
            }
            compose.onNodeWithTag("today-list").performTouchInput { swipeUp(startY = height * 0.8f, endY = height * 0.15f) }
            compose.mainClock.advanceTimeBy(800)
            Thread.sleep(30)
        }
        waitFor("recent recording") {
            compose.onAllNodesWithText("Morning walk note", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun todayWeekdayUpdatesAfterOvernightResume() {
        val origTz = TimeZone.getDefault()
        val (z1, z2) = overnightZones()
        try {
            TimeZone.setDefault(z1)
            val day1 = LocalDate.now()
            val day2 = day1.plusDays(1)
            ActivityScenario.launch<MainActivity>(Intent(app, MainActivity::class.java)).use { s ->
                compose.mainClock.advanceTimeBy(500)
                s.onActivity { a -> seedTodayRecording(ViewModelProvider(a)[AppViewModel::class.java].core, day1, z1) }
                waitFor("initial weekday") { compose.onAllNodesWithText(weekday(day1), substring = true).fetchSemanticsNodes().isNotEmpty() }
                TimeZone.setDefault(z2)
                s.moveToState(Lifecycle.State.STARTED)
                s.moveToState(Lifecycle.State.RESUMED)
                waitFor("next weekday") { compose.onAllNodesWithText(weekday(day2), substring = true).fetchSemanticsNodes().isNotEmpty() }
            }
        } finally {
            TimeZone.setDefault(origTz)
        }
    }

    @Test fun libraryMovesYesterdaysRecordingToYesterday() {
        val origTz = TimeZone.getDefault()
        val (z1, z2) = overnightZones()
        try {
            TimeZone.setDefault(z1)
            val day1 = LocalDate.now()
            ActivityScenario.launch<MainActivity>(Intent(app, MainActivity::class.java)).use { s ->
                compose.mainClock.advanceTimeBy(500)
                s.onActivity { a -> seedTodayRecording(ViewModelProvider(a)[AppViewModel::class.java].core, day1, z1) }
                waitFor("initial weekday") { compose.onAllNodesWithText(weekday(day1), substring = true).fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithTag("tab-library").performClick()
                waitFor("Today header in Library") {
                    compose.onAllNodes(hasText("Today") and hasAnyAncestor(hasTestTag("library-list"))).fetchSemanticsNodes().isNotEmpty()
                }
                TimeZone.setDefault(z2)
                s.moveToState(Lifecycle.State.STARTED)
                s.moveToState(Lifecycle.State.RESUMED)
                waitFor("Yesterday header in Library") {
                    compose.onAllNodes(hasText("Yesterday") and hasAnyAncestor(hasTestTag("library-list"))).fetchSemanticsNodes().isNotEmpty()
                }
                assertTrue(
                    "Expected no 'Today' heading inside library-list for yesterday's recording",
                    compose.onAllNodes(hasText("Today") and hasAnyAncestor(hasTestTag("library-list"))).fetchSemanticsNodes().isEmpty(),
                )
            }
        } finally {
            TimeZone.setDefault(origTz)
        }
    }

    @Test fun recentRowOnTodayShowsYesterdayAfterOvernightResume() {
        val origTz = TimeZone.getDefault()
        val (z1, z2) = overnightZones()
        try {
            TimeZone.setDefault(z1)
            val day1 = LocalDate.now()
            ActivityScenario.launch<MainActivity>(Intent(app, MainActivity::class.java)).use { s ->
                compose.mainClock.advanceTimeBy(500)
                s.onActivity { a -> seedTodayRecording(ViewModelProvider(a)[AppViewModel::class.java].core, day1, z1) }
                scrollTodayToRecent(day1)
                TimeZone.setDefault(z2)
                s.moveToState(Lifecycle.State.STARTED)
                s.moveToState(Lifecycle.State.RESUMED)
                waitFor("Yesterday label on Today screen") {
                    compose.onAllNodesWithText("Yesterday", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
                }
            }
        } finally {
            TimeZone.setDefault(origTz)
        }
    }

    @Test fun sameDayRecordingStillLabeledToday() {
        val origTz = TimeZone.getDefault()
        val (z1, _) = overnightZones()
        try {
            TimeZone.setDefault(z1)
            val day1 = LocalDate.now()
            ActivityScenario.launch<MainActivity>(Intent(app, MainActivity::class.java)).use { s ->
                compose.mainClock.advanceTimeBy(500)
                s.onActivity { a -> seedTodayRecording(ViewModelProvider(a)[AppViewModel::class.java].core, day1, z1) }
                waitFor("initial weekday") { compose.onAllNodesWithText(weekday(day1), substring = true).fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithTag("tab-library").performClick()
                waitFor("Today header in Library") {
                    compose.onAllNodes(hasText("Today") and hasAnyAncestor(hasTestTag("library-list"))).fetchSemanticsNodes().isNotEmpty()
                }
            }
        } finally {
            TimeZone.setDefault(origTz)
        }
    }
}
