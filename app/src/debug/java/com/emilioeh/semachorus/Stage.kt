package com.emilioeh.semachorus

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.dp
import com.emilioeh.semachorus.ui.*

class Stage : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val move = intent.getStringExtra("move") ?: "still"; val dp = intent.getIntExtra("dp", 24)
        setContent { Paper(true) {
            val s = remember { PearlState() }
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
