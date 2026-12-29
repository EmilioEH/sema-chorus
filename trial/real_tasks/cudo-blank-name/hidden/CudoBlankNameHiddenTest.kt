package com.emilioeh.cudo

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import androidx.test.core.app.ApplicationProvider
import com.emilioeh.cudo.edit.BoardEditor
import com.emilioeh.cudo.edit.TextHeight
import com.emilioeh.cudo.helper.Helper
import com.emilioeh.cudo.helper.HelperEngine
import com.emilioeh.cudo.model.Camera
import com.emilioeh.cudo.model.Item
import com.emilioeh.cudo.model.ItemKind
import com.emilioeh.cudo.ui.BoardHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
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

    @Test fun helperNamesClearedFrameAgainAfterPriorAutoName() = runBlocking {
        val e = editor(frameAndSticky())
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val helper = BoardHelper(ctx, e, CoroutineScope(Dispatchers.Unconfined), { null }, { _, _, _ -> })
        val prev = Helper.engineOverride
        var calls = 0
        try {
            Helper.engineOverride = object : HelperEngine {
                override suspend fun ask(prompt: String, images: List<ByteArray>): String {
                    calls++
                    return if (calls == 1) {
                        """{"names": ["Launch Plan", "Board Notes", "Alpha Ideas"]}"""
                    } else {
                        """{"names": ["Fresh Notes", "Beta Plan", "Second Ideas"]}"""
                    }
                }
            }
            assertTrue("Expected initial autoName to succeed", helper.autoName())
            val firstFrame = e.items.first { it.id == "f" }
            assertFalse("Expected frame to get a non-stock helper name", firstFrame.hasStockName())
            assertTrue("Expected non-blank first helper name", firstFrame.title.isNotBlank())

            e.rename("f", "")
            assertTrue("Expected helper to name cleared frame again", helper.autoName())
            val secondFrame = e.items.first { it.id == "f" }
            assertTrue("Expected non-blank second helper name", secondFrame.title.isNotBlank())
        } finally {
            Helper.engineOverride = prev
        }
    }

    @Test fun nonEmptyUserNameStaysProtected() {
        val e = editor(frameAndSticky())
        e.rename("f", "Mine")
        assertFalse(e.autoName("f", "Other"))
        assertEquals("Mine", e.items.first { it.id == "f" }.title)
    }
}
