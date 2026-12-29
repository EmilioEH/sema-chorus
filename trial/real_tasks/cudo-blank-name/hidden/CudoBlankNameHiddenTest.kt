package com.emilioeh.cudo

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import androidx.test.core.app.ApplicationProvider
import com.emilioeh.cudo.edit.BoardEditor
import com.emilioeh.cudo.edit.TextHeight
import com.emilioeh.cudo.model.Camera
import com.emilioeh.cudo.model.Item
import com.emilioeh.cudo.model.ItemKind
import com.emilioeh.cudo.ui.BoardHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CudoBlankNameHiddenTest {
    private val lineHeight = TextHeight { it.text.lines().size * it.fontSize * 1.25f }
    private fun editor(items: List<Item>) =
        BoardEditor(items, mutableStateOf(Camera()), lineHeight, newId = { "n" }).apply { viewport(1000f, 2000f, 2f) }

    private fun frameAndSticky(): List<Item> = listOf(
        Item("f", ItemKind.Frame, 0f, 0f, 400f, 300f, title = "Frame 5"),
        Item("s", ItemKind.Sticky, 0f, 0f, 100f, 100f, text = "Launch notes"),
    )

    @Test fun clearingViaRenameAllowsAutoNameAgain() {
        val e = editor(frameAndSticky())
        e.rename("f", "Old")
        e.rename("f", "")
        assertTrue("Expected cleared frame to accept helper autoName again", e.autoName("f", "Fresh"))
        assertEquals("Fresh", e.items.first { it.id == "f" }.title)
    }

    @Test fun clearingViaSetTitleAllowsAutoNameAgain() {
        val e = editor(frameAndSticky())
        e.select("f")
        e.setTitle("Custom")
        e.setTitle("   ")
        assertTrue("Expected blank setTitle frame to accept helper autoName again", e.autoName("f", "Reborn"))
        assertEquals("Reborn", e.items.first { it.id == "f" }.title)
    }

    @Test fun helperSelectsClearedFrameEvenAfterPriorAttempt() {
        val e = editor(frameAndSticky())
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val helper = BoardHelper(ctx, e, CoroutineScope(Dispatchers.Unconfined), { null }, { _, _, _ -> })
        // Simulate that the helper already tried this frame earlier in the visit.
        val triedField = BoardHelper::class.java.getDeclaredField("autoTried")
        triedField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        (triedField.get(helper) as MutableSet<String>).add("f")

        e.rename("f", "Custom")
        e.rename("f", "")
        assertEquals("f", helper.autoNameNext()?.id)
    }

    @Test fun nonEmptyUserNameStaysProtected() {
        val e = editor(frameAndSticky())
        e.rename("f", "Mine")
        assertFalse(e.autoName("f", "Other"))
        assertEquals("Mine", e.items.first { it.id == "f" }.title)
    }
}
