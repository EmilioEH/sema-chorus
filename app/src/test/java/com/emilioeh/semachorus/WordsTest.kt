package com.emilioeh.semachorus

import com.emilioeh.semachorus.ai.SampleWorld
import org.junit.Assert.*
import org.junit.Test

class WordsTest {
    @Test fun titles() {
        assertEquals("Add a dark mode", shortTitle("can you add a dark mode to the habit app please", "Habit App"))
        assertEquals("Fix the timer", shortTitle("Sema, could you please fix the timer?"))
        assertTrue(shortTitle("I want to see every single thing that I have ever cooked in this kitchen").length <= 34)
        assertEquals("Pantry tracker", projectName("Build me a pantry tracker that warns me"))
    }

    @Test fun `a build with a problem is never green, and problems come first`() {
        val w = SampleWorld.make(0)
        assertEquals(Signal.PROBLEM, w.item(20)!!.signal)
        assertEquals(20, w.waitingItems().first().id)
        assertEquals(Signal.PROBLEM, w.ring("habit").last())
        assertEquals("Build 0.4 is ready to try", w.statusLine("habit"))
        assertEquals("1 question for you", w.statusLine("recipe"))
        assertEquals("Plan is ready to read", w.statusLine("chorus"))
    }

    @Test fun `ids in the samples are all different`() {
        val w = SampleWorld.make(0)
        for (ids in listOf(w.jobs.map { it.id }, w.items.map { it.id }, w.chat.map { it.id })) assertEquals(ids.size, ids.toSet().size)
        w.items.forEach { i -> assertNotNull(w.job(i.jobId)); if (i.stepId != null) assertTrue(w.job(i.jobId)!!.steps.any { it.id == i.stepId }) }
    }
}
