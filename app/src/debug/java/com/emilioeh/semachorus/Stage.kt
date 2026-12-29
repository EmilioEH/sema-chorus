package com.emilioeh.semachorus

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp
import com.emilioeh.semachorus.ui.*

class Stage : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val move = intent.getStringExtra("move") ?: "still"; val dp = intent.getIntExtra("dp", 24)
        skip = intent.getStringExtra("skip") ?: ""
        setContent { Paper(true) {
            val s = remember { PearlState() }
            var tick by remember { mutableFloatStateOf(0f) }
            if (move in listOf("dot", "grad", "gradalpha", "path")) {
                LaunchedEffect(Unit) { while (true) withFrameNanos { n -> tick = (n % 1_000_000_000_000L) / 1e9f % 2f } }
                val g = remember { Brush.radialGradient(0f to Color.White, 1f to Color.Transparent, center = Offset.Zero, radius = 1f) }
                val p = remember { Path() }
                Box(Modifier.fillMaxSize().background(paint.back).drawBehind {
                    val t = tick
                    withTransform({ translate(400f + 200 * t, 800f); scale(100f + 30 * t, 100f - 20 * t, Offset.Zero) }) {
                        when (move) {
                            "dot" -> drawCircle(Color.White, 1f, Offset.Zero)
                            "grad" -> drawCircle(g, 1f, Offset.Zero)
                            "gradalpha" -> drawCircle(g, 1f, Offset.Zero, alpha = .2f + t / 4)
                            else -> { p.rewind(); p.moveTo(0f, 0f); for (i in 1..50) p.lineTo(i / 50f, kotlin.math.sin(i / 8f + t)); for (i in 50 downTo 0) p.lineTo(i / 50f, .1f + kotlin.math.sin(i / 8f + t)); p.close(); drawPath(p, Color.White) }
                        }
                    }
                })
                return@Paper
            }
            LaunchedEffect(Unit) { while (true) withFrameNanos { n ->
                val t = (n % 1_000_000_000_000L) / 1e9f
                when (move) {
                    "still" -> { s.idle = Idle.RIBBON; s.idleAt = 0.0001f * (t % 1f) }
                    "think" -> s.think = t % THINKING
                    "fly" -> s.think = t % .42f
                    "lines" -> s.think = .45f + t % 1f
                    "settle" -> s.think = 1.5f + t % 1f
                    else -> { s.idle = Idle.valueOf(move); s.idleAt = t % s.idle.seconds }
                }
            } }
            Box(Modifier.fillMaxSize().background(paint.back), Alignment.Center) { Pearl(dp.dp, paint.back, s) }
        } }
    }
}
