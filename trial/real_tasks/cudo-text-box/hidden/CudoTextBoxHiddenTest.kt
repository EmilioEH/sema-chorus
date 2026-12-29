package com.emilioeh.cudo

import androidx.compose.runtime.mutableStateOf
import com.emilioeh.cudo.edit.BoardEditor
import com.emilioeh.cudo.edit.TextHeight
import com.emilioeh.cudo.model.Camera
import com.emilioeh.cudo.model.Item
import com.emilioeh.cudo.model.ItemKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ceil

class CudoTextBoxHiddenTest {
    @Test fun draggingTextCornerWidensBoxAndKeepsFontSize() {
        val text = Item("t", ItemKind.Text, 0f, 0f, 200f, 30f, fontSize = 24f)
        val r = text.resizeCorner(1, 1, 300f, 200f)
        assertTrue("Expected text box width to grow past 350, got ${r.w}", r.w > 350f)
        assertEquals("Expected fontSize to stay 24", 24f, r.fontSize, 0.01f)
    }

    @Test fun narrowingTextBoxWrapsAndGrowsHeightWithoutChangingFontSize() {
        val wrapping = TextHeight {
            val perLine = maxOf(1, (it.w / (it.fontSize * 0.5f)).toInt())
            ceil(it.text.length / perLine.toFloat()) * it.fontSize * 1.25f
        }
        val t = Item("t", ItemKind.Text, 0f, 0f, 400f, 30f, fontSize = 24f, text = "a".repeat(30))
        val e = BoardEditor(listOf(t), mutableStateOf(Camera()), wrapping, newId = { "n1" }).apply {
            viewport(1000f, 2000f, 2f)
            panMode = false
        }
        e.select("t")
        e.dragStart(e.screenX(200f), e.screenY(15f))
        e.dragTo(e.screenX(0f), e.screenY(15f), 0f, 0f)
        e.dragEnd()
        val r = e.items.single()
        assertEquals("Expected fontSize to stay 24", 24f, r.fontSize, 0.01f)
        assertTrue("Expected text box to narrow below 260, got ${r.w}", r.w < 260f)
        assertTrue("Expected wrapped height to grow past 40, got ${r.h}", r.h > 40f)
    }

    @Test fun textBoxRespectsMinimumWidth() {
        val text = Item("t", ItemKind.Text, 0f, 0f, 200f, 30f, fontSize = 40f)
        val r = text.resizeCorner(1, 1, -200f, 0f)
        assertTrue("Expected positive bounded width, got ${r.w}", !r.w.isNaN() && r.w >= 20f)
        assertEquals("Expected fontSize to stay 40", 40f, r.fontSize, 0.01f)
    }

    @Test fun photoCornerResizeStillPreservesAspectRatio() {
        val photo = Item("p", ItemKind.Photo, 0f, 0f, 200f, 100f)
        val r = photo.resizeCorner(1, 1, 300f, 300f)
        assertEquals(photo.w / photo.h, r.w / r.h, 0.02f)
        assertTrue("Expected photo to grow", r.w > photo.w)
    }
}
