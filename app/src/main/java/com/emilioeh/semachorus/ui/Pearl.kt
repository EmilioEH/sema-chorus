package com.emilioeh.semachorus.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.*
import kotlin.random.Random

/*
 * Sema is a pearl. It rests, and now and then does one small move. When it works, it shoots into a corner and the
 * icon's four lines whip out, weave, and wind up into a new pearl.
 *
 * Drawn on a 512 by 512 board with the pearl in the middle, 264 wide. The numbers come from the motion demo that
 * Emilio approved on December 28, 2026, and from the two quick moves he picked on December 29.
 */

/** What the pearl is moving for. A simple answer is a leap, a quick lookup is a split, and real work is the big move. */
enum class Move { REST, LEAP, SPLIT, WORK }

/** Which corner the pearl flies to while it works. Top left matches the app icon. Set to false for top right. */
const val PEARL_GOES_TOP_LEFT = true

enum class Idle(val seconds: Float) { ROLL(1.9f), HOP(1.5f), RIBBON(2f), BEAD(2.1f), SHIMMER(2.2f) }

/** How long one round of thinking takes. */
const val THINKING = 2.55f
private const val BLEND = .18f
private const val R0 = 132f
private const val N = 100
private const val JUMP = 70
private const val PI1 = PI.toFloat()

/** What to draw right now. Nothing here changes while the pearl rests, so a resting pearl costs nothing. */
class PearlState {
    /** Seconds into the thinking round, or below zero. */
    var think by mutableFloatStateOf(-1f)
    var idle by mutableStateOf(Idle.ROLL)
    /** Seconds into the idle move, or below zero. */
    var idleAt by mutableFloatStateOf(-1f)
    /** [Move.LEAP] or [Move.SPLIT] while one of them plays, also while it grows into the big move. */
    var quick by mutableStateOf(Move.REST)
    /** Seconds into the quick move, or below zero. */
    var quickAt by mutableFloatStateOf(-1f)
    /** The second of the quick move at which the answer was there, or below zero. */
    var quickEnd by mutableFloatStateOf(-1f)

    /** Runs for as long as this pearl is on the screen. */
    suspend fun live(now: () -> Move) {
        var last: Idle? = null
        var rest = 2_500L
        while (true) {
            when (now()) { Move.REST -> {}; Move.WORK -> { round(); rest = 4_000L; continue }; else -> { quick(now); rest = 4_000L; continue } }
            // Real stillness: a timer, not a loop over frames. Work can start at any moment and ends the wait.
            if (withTimeoutOrNull(rest) { snapshotFlow(now).first { it != Move.REST } } != null) continue
            idle = Idle.entries.filter { it != last }.random()
            last = idle
            play(idle.seconds, { idleAt = it }) { now() != Move.REST }
            if (idleAt >= idle.seconds) idleAt = -1f
            rest = Random.nextLong(6_000, 14_000)
        }
    }

    /** Leaps or splits for as long as it takes. It always lands before it rests, and real work takes over at any moment. */
    private suspend fun quick(now: () -> Move) {
        val mine = now()
        // An idle move that was running eases out first.
        if (idleAt >= 0) { val from = idleAt; quick = mine; play(BLEND, { quickAt = it - BLEND; idleAt = min(from + it, idle.seconds) }) { false }; idleAt = -1f }
        quick = mine; quickEnd = -1f
        val start = withFrameNanos { it }
        while (true) {
            quickAt = (withFrameNanos { it } - start) / 1e9f
            if (quickEnd < 0 && now() == Move.WORK) { round(); break }
            if (quickEnd < 0 && now() != mine) quickEnd = quickAt
            if (quickEnd >= 0 && quickAt >= quickRest(mine, quickEnd)) break
        }
        quick = Move.REST; quickAt = -1f; quickEnd = -1f
    }

    /** One whole round, even if the work ends in the middle. An idle move that was running melts into its start. */
    private suspend fun round() {
        val from = idleAt
        play(THINKING, { think = it; if (from >= 0) idleAt = if (it < BLEND) min(from + it, idle.seconds) else -1f }) { false }
        think = -1f; idleAt = -1f
    }

    private suspend inline fun play(seconds: Float, set: (Float) -> Unit, stop: () -> Boolean) {
        val start = withFrameNanos { it }
        set(0f)
        while (true) {
            val t = (withFrameNanos { it } - start) / 1e9f
            set(min(t, seconds))
            if (t >= seconds || stop()) return
        }
    }
}

/** For test pictures: every pearl that would move shows this moment instead. */
val LocalPearlFrame = staticCompositionLocalOf<PearlState?> { null }

/** The one pearl on the screen that may move. */
@Composable
fun rememberPearl(move: Move): PearlState {
    LocalPearlFrame.current?.let { return it }
    val state = remember { PearlState() }
    val now = rememberUpdatedState(move)
    val moves = moves()
    LaunchedEffect(moves) { if (moves) state.live { now.value } else { state.think = -1f; state.idleAt = -1f; state.quick = Move.REST; state.quickAt = -1f; state.quickEnd = -1f } }
    return state
}

/** The [size] is the pearl itself. Its moves reach almost as far again outside that, over whatever is next to it. */
@Composable
fun Pearl(size: Dp, back: Color, state: PearlState? = null, modifier: Modifier = Modifier) {
    val dark = paint.dark
    val art = remember { PearlArt() }
    // Its own layer, so a move redraws the pearl and nothing around it.
    Box(modifier.size(size).graphicsLayer().drawBehind {
        val k = this.size.width / (2 * R0)
        withTransform({
            translate(this@drawBehind.size.width / 2 - 256 * k, this@drawBehind.size.height / 2 - 256 * k)
            scale(k, k, Offset.Zero)
        }) { art.run { scene(state, back, dark) } }
    })
}

private class Pose(val x: Float = 256f, val y: Float = 256f, val r: Float = R0, val a: Float = 0f, val sx: Float = 1f, val sy: Float = 1f, val roll: Float = 0f, val shine: Float = 0f, val halo: Float = 1f)

private fun cl(x: Float) = x.coerceIn(0f, 1f)
private fun lp(a: Float, b: Float, t: Float) = a + (b - a) * t
private fun sm(v: Float): Float { val x = cl(v); return x * x * (3 - 2 * x) }
private fun hill(t: Float, a: Float, d: Float): Float { val p = (t - a) / d; return if (p > 0 && p < 1) sin(PI1 * p).pow(2) else 0f }
private fun wob(t: Float, a: Float, f: Float, z: Float) = if (t < a) 0f else exp(-z * (t - a)) * sin(2 * PI1 * f * (t - a))
private fun spring(s: Float, k: Float, z: Float): Float { if (s <= 0) return 0f; val w = sqrt(k); val d = w * sqrt(1 - z * z); return 1 - exp(-z * w * s) * (cos(d * s) + z * w / d * sin(d * s)) }
private fun rush(v: Float): Float { val p = cl(v); return if (p < .38f) -.12f * sin(PI1 * p / .38f) else ((p - .38f) / .62f).pow(2.1f) }

// ---- the quick moves: when they start, land and rest ----
private const val HOP = .92f; private const val HURRY = 1.7f
/** The next line leaves before the last one is still. */
private const val GAP = .24f
private const val SWING = .8f; private const val CRASH = .3f
/** How many lines jump. Once the answer is there, no new one starts. */
private fun lastHop(end: Float) = if (end < 0) 9_999 else max(1, ceil(end / HOP / (1 - GAP) - .12f).toInt())
/** Time inside the hops. Once the answer is there, the line under way speeds up. */
private fun hopTime(t: Float, end: Float) = if (end < 0 || t < end) t / HOP else end / HOP + (t - end) * HURRY / HOP
private fun joinAt(end: Float) = max(end, .42f)
/** The second from which the pearl lies still again. */
fun quickRest(move: Move, end: Float) = if (move == Move.LEAP) end + ((lastHop(end) - 1) * (1 - GAP) + 1.75f - end / HOP) * HOP / HURRY else joinAt(end) + CRASH + .7f
/** Half a turn each time, fast and slow. */
private fun sling(t: Float): Float { val u = max(0f, t - .1f) / SWING; return PI1 * (u - .13f * sin(2 * PI1 * u)) }

private enum class Line(val color: Color, val light: Color, vararg val dots: Int) {
    BRICK(Color(0xFFE05432), Color(0xFFF4927A), 85, 84, 122, 118, 148, 163, 190, 187, 240, 180, 280, 167, 320, 163, 350, 183, 356, 215, 344, 265, 336, 310, 344, 352, 378, 388, 419, 418),
    SAGE(Color(0xFF6B9074), Color(0xFFA3C2AA), 85, 84, 130, 92, 175, 114, 235, 120, 268, 140, 275, 180, 265, 235, 254, 290, 262, 340, 290, 383, 335, 408, 378, 419, 419, 418),
    OCHRE(Color(0xFFE9A131), Color(0xFFF7CF87), 85, 84, 110, 118, 121, 162, 115, 215, 130, 260, 165, 276, 210, 268, 270, 248, 330, 232, 375, 233, 396, 264, 389, 310, 384, 345, 398, 385, 419, 418),
    LILAC(Color(0xFFA593BF), Color(0xFFD3C6E6), 85, 84, 84, 112, 115, 140, 158, 162, 185, 192, 192, 230, 181, 290, 182, 350, 208, 385, 250, 394, 300, 382, 345, 374, 385, 386, 419, 418);

    /** A smooth line through the dots, as x and y of 101 points. */
    val x = FloatArray(N + 1); val y = FloatArray(N + 1)
    init {
        val n = dots.size / 2
        for (s in 0..N) {
            val u = s / N.toFloat() * (n - 1); val i = min(n - 2, u.toInt()); val f = u - i
            fun at(c: Int): Float {
                fun g(j: Int) = dots[2 * j.coerceIn(0, n - 1) + c].toFloat()
                val p = g(i - 1); val q = g(i); val r = g(i + 1); val t = g(i + 2)
                return .5f * (2 * q + (r - p) * f + (2 * p - 5 * q + 4 * r - t) * f * f + (3 * q - p - 3 * r + t) * f * f * f)
            }
            x[s] = at(0); y[s] = at(1)
        }
    }
}

/** Holds everything that can be reused from frame to frame: gradients, a path and the points. */
private class PearlArt {
    /** One line in the air. */
    private class Jump { val x = FloatArray(JUMP + 1); val y = FloatArray(JUMP + 1); val w = FloatArray(JUMP + 1); var color = Line.OCHRE; var mid = 0 }
    private val jumps = List(3) { Jump() }
    private val order = listOf(Line.OCHRE, Line.BRICK, Line.SAGE, Line.LILAC)
    private val behind = listOf(0, 1, 2, 3)
    private val soak = order.associateWith { glow(0f to it.color.copy(alpha = .85f), .5f to it.color.copy(alpha = .45f), 1f to it.color.copy(alpha = 0f)) }
    private val tints = order.associateWith { glow(0f to it.color.copy(alpha = .95f), .55f to it.color.copy(alpha = .62f), 1f to it.color.copy(alpha = .12f)) }
    private fun glow(vararg stops: Pair<Float, Color>) = Brush.radialGradient(*stops, center = Offset.Zero, radius = 1f)
    private val white = Color(0xFFFFFFFF); private val rimLight = Color(0xFFFFF6EE)
    // All of these are one unit wide and get scaled, so they are made once.
    private val halo = glow(0f to Color(214, 196, 226, 66), .571f to Color(214, 196, 226, 66), 1f to Color(214, 196, 226, 0))
    private val body = glow(0f to Color(0xFFFFFDF9), .089f to Color(0xFFFFFDF9), .399f to Color(0xFFE9E3E0), .636f to Color(0xFFBDB3BE), .854f to Color(0xFFEAD6DA), 1f to Color(0xFFFBEFE6))
    private val spots = listOf(.95f to Color(0xFFE9A131), 2.05f to Color(0xFFE05432), 3.3f to Color(0xFFA593BF), -.5f to Color(0xFF6B9074)).map { (a, c) -> a to glow(0f to c, 1f to c.copy(alpha = 0f)) }
    private val glint = glow(0f to white, .28f to white.copy(alpha = .88f), 1f to white.copy(alpha = 0f))
    private val rim = glow(0f to rimLight.copy(alpha = 0f), .84f to rimLight.copy(alpha = 0f), 1f to rimLight.copy(alpha = .75f))

    private val path = Path()
    private val lx = FloatArray(130); private val ly = FloatArray(130); private val rx = FloatArray(130); private val ry = FloatArray(130)
    private val px = Array(4) { FloatArray(N + 1) }; private val py = Array(4) { FloatArray(N + 1) }; private val pw = Array(4) { FloatArray(N + 1) }
    private val from = IntArray(4); private val to = IntArray(4)
    private val bx = FloatArray(121); private val by = FloatArray(121); private val bw = FloatArray(121)
    private val mirror = !PEARL_GOES_TOP_LEFT

    fun DrawScope.scene(state: PearlState?, back: Color, dark: Boolean) {
        val t = state?.think ?: -1f
        val i = state?.idleAt ?: -1f
        when {
            t < 0 && state != null && state.quick != Move.REST && i >= 0 -> { // an idle move eases out before a quick one
                val k = sm((state.quickAt + BLEND) / BLEND)
                around(state.idle, i, 1 - k, dark, behind = true); pearl(mix(idle(state.idle, i), Pose(), k), dark); around(state.idle, i, 1 - k, dark, behind = false)
            }
            state != null && state.quick != Move.REST && (t < 0 || t < .42f) -> {
                val g = state.quickAt
                if (state.quick == Move.LEAP) {
                    if (t < 0) leap(leapPose(hopTime(g, state.quickEnd), lastHop(state.quickEnd)), hopTime(g, state.quickEnd), lastHop(state.quickEnd), g, dark)
                    else { // the line in the air lands on the pearl while it winds up for the corner
                        val stop = max(0, floor(g / HOP / (1 - GAP) - .1f).toInt() + 1); val h = g / HOP + t * 2.1f / HOP
                        leap(if (t < BLEND) mix(leapPose(h, stop), toCorner(t), sm(t / BLEND)) else toCorner(t), h, stop, g + t, dark)
                    }
                } else if (t < 0) split(g, if (state.quickEnd < 0) -1f else joinAt(state.quickEnd), Pose(), CRASH, dark)
                else if (t < .24f && g > .15f) split(g + t, g, mix(Pose(), toCorner(t), sm(t / BLEND)), .24f, dark)
                else pearl(toCorner(t).let { Pose(it.x, it.y, it.r, it.a, it.sx, it.sy, it.roll, if (g > .15f) .8f * (1 - sm((t - .24f) / .3f)) else 0f) }, dark)
            }
            t >= 0 && i >= 0 && t < BLEND -> { // an idle move melts into the start of thinking
                val k = sm(t / BLEND); val a = idle(state!!.idle, i); val b = toCorner(t)
                around(state.idle, i, 1 - k, dark, behind = true)
                pearl(Pose(lp(a.x, b.x, k), lp(a.y, b.y, k), lp(a.r, b.r, k), b.a, lp(a.sx, b.sx, k), lp(a.sy, b.sy, k), lp(a.roll % (2 * PI1), b.roll, k), lp(a.shine, b.shine, k)), dark)
                around(state.idle, i, 1 - k, dark, behind = false)
            }
            t >= 0 -> if (mirror) withTransform({ scale(-1f, 1f, Offset(256f, 256f)) }) { think(t, back, dark) } else think(t, back, dark)
            i >= 0 -> { around(state!!.idle, i, 1f, dark, behind = true); pearl(idle(state.idle, i), dark); around(state.idle, i, 1f, dark, behind = false) }
            else -> pearl(Pose(), dark)
        }
    }

    private fun mix(a: Pose, b: Pose, k: Float): Pose {
        // The stretch turns with the pearl instead of flipping.
        val d = atan2(sin(2 * (b.a - a.a)), cos(2 * (b.a - a.a))) / 2
        return Pose(lp(a.x, b.x, k), lp(a.y, b.y, k), lp(a.r, b.r, k), a.a + d * k, lp(a.sx, b.sx, k), lp(a.sy, b.sy, k), lp(a.roll % (2 * PI1), b.roll, k), lp(a.shine, b.shine, k))
    }

    // ---- leap: one line jumps out, arcs through the air and dives back in ----

    private inline fun hops(h: Float, stop: Int, each: (Int, Float) -> Unit) { for (n in max(0, floor((h - 1.9f) / (1 - GAP)).toInt()) until stop) { val u = h - n * (1 - GAP); if (u <= 0) break; if (u < 1.9f) each(n, u) } }

    /** Pushed away from the line that leaves, and knocked along by the one that lands. */
    private fun leapPose(h: Float, stop: Int): Pose {
        var x = 256f; var y = 256f; var ex = 0f; var ey = 0f
        hops(h, stop) { n, u ->
            val turn = n * 2.27f; val go = turn - 2.5f; val into = turn - .5f + PI1
            val kick = wob(u, .16f, 1.9f, 5f); val hit = wob(u, .54f, 2.5f, 5.2f)
            x += -15 * cos(go) * kick + 26 * cos(into) * hit; y += -15 * sin(go) * kick + 26 * sin(into) * hit
            val e1 = -.12f * hill(u, 0f, .2f) + .13f * kick; val e2 = -.24f * hit
            ex += e1 * cos(2 * go) + e2 * cos(2 * into); ey += e1 * sin(2 * go) + e2 * sin(2 * into)
        }
        val e = hypot(ex, ey)
        return Pose(x, y, a = atan2(ey, ex) / 2, sx = exp(e), sy = exp(-e))
    }

    /** The lines go around the pearl's own place and size, so they follow it when it takes off. */
    private fun DrawScope.leap(p: Pose, h: Float, stop: Int, t: Float, dark: Boolean) {
        var count = 0
        hops(h, stop) { n, u ->
            val f = cl((u - .13f) / .42f).pow(1.15f); val front = sm(f) * .55f + f * .45f; val tail = cl((u - .36f) / .4f).pow(1.9f)
            if (f <= 0 || tail >= 1 || count == jumps.size) return@hops
            val j = jumps[count++]; val turn = n * 2.27f; val an = turn - 1.6f
            val ax = R0 * .72f * cos(turn - 2.5f); val ay = R0 * .72f * sin(turn - 2.5f); val bx = R0 * 3.1f * cos(turn - 2.45f); val by = R0 * 3.1f * sin(turn - 2.45f)
            val cx = R0 * 3f * cos(turn - .75f); val cy = R0 * 3f * sin(turn - .75f); val dx = R0 * .42f * cos(turn - .5f); val dy = R0 * .42f * sin(turn - .5f)
            j.color = order[n % 4]; j.mid = 0
            for (i in 0..JUMP) {
                val k = i / JUMP.toFloat(); val s = lp(tail, front, k); val q = 1 - s; val a = q * q * q; val b = 3 * q * q * s; val c = 3 * q * s * s; val d = s * s * s
                val wave = sin(PI1 * s) * 8 * sin(6 * s - t * 10)
                if (s < .5f) j.mid = i
                j.x[i] = a * ax + b * bx + c * cx + d * dx + wave * cos(an); j.y[i] = a * ay + b * by + c * cy + d * dy + wave * sin(an)
                var w = lp(1.5f, 27f, k.pow(.8f)) * lp(1f, .42f, sm((s - .8f) / .2f)) * min(1f, .45f + (front - tail) * 2.2f)
                if (k > .84f) w *= sqrt(max(0f, 1 - ((k - .84f) / .16f).pow(2)))
                j.w[i] = w
            }
        }
        fun lines(front: Boolean) = withTransform({ translate(p.x, p.y); scale(p.r / R0, p.r / R0, Offset.Zero) }) {
            for (i in 0 until count) jumps[i].let { j ->
                val a = if (front) max(0, j.mid - 2) else 0; val b = if (front) JUMP else min(JUMP, j.mid + 1)
                if (front && j.mid >= JUMP) return@let
                stroke(j.x, j.y, j.w, 0f, j.color.color, 0f, a, b, JUMP); stroke(j.x, j.y, j.w, 0f, j.color.light, -.38f, a, b, JUMP)
            }
        }
        lines(front = false)
        pearl(p, dark) { hops(h, stop) { n, u -> // the color of a line that landed spreads under the surface
            val glow = sm((u - .5f) / .14f) * (1 - sm((u - .74f) / .62f)); val turn = n * 2.27f - .5f
            if (glow > 0) spot(soak.getValue(order[n % 4]), .42f * cos(turn), .42f * sin(turn), lp(.3f, 1.05f, sm((u - .5f) / .7f)), glow)
        } }
        lines(front = true)
    }

    // ---- split: the pearl comes apart into four small ones that sling around each other ----

    /** [out] is when they crash back together, in [join] seconds. Below zero: not yet. */
    private fun DrawScope.split(t: Float, out: Float, base: Pose, join: Float, dark: Boolean) {
        val p = if (out < 0) 0f else cl((t - out) / join)
        if (p >= 1) { // the hit: one pearl again, it swells and settles
            val s = t - out - join; val h = wob(s, 0f, 2.6f, 6.5f)
            return pearl(Pose(base.x, base.y, base.r * (1 + .17f * h), sling(out + join), exp(.16f * h), exp(-.16f * h), -1.2f * (1 - sm(s / .5f)), .8f * (1 - sm(s / .42f))), dark)
        }
        val k = spring(t - .13f, 190f, .5f) * (if (p > 0) 1 - rush(p) else 1f); val u = max(0f, t - .1f) / SWING; val fast = .5f - .5f * cos(2 * PI1 * u)
        val ring = lp(84f, 112f, fast) * k; val z = base.r / R0; val e = .2f * (fast - .3f) * cl(k) - .14f * hill(t, 0f, .2f); val tint = cl(k * 1.3f)
        fun angle(j: Int) = -2.3f + j * PI1 / 2 + sling(t)
        for (j in behind.sortedBy { sin(angle(it)) }) {
            val an = angle(j); val lag = 1 + .1f * sin(2 * PI1 * u + j * 1.7f)
            pearl(Pose(base.x + cos(an) * ring * lag * z, base.y + sin(an) * ring * lag * .94f * z, max(8f, lp(R0, 60f, min(1.12f, k))) * z, if (k > .2f) an + PI1 / 2 else .4f, exp(e), exp(-e), sling(t) * .6f * cl(k), 0f, if (j > 0) cl(k) else 1f), dark) { spot(tints.getValue(order[j]), .22f, .25f, 1.25f, tint) }
        }
    }

    private fun DrawScope.pearl(p: Pose, dark: Boolean, flip: Boolean = false, inside: (DrawScope.() -> Unit)? = null) {
        if (p.r < 1) return
        withTransform({ translate(p.x, p.y); scale(p.r, p.r, Offset.Zero) }) {
            withTransform({ scale(1.4f, 1.4f, Offset.Zero) }) { drawCircle(halo, 1f, Offset.Zero, p.halo) }
            val turn = Math.toDegrees(p.a.toDouble()).toFloat()
            withTransform({ rotate(turn, Offset.Zero); scale(p.sx, p.sy, Offset.Zero); rotate(-turn, Offset.Zero); if (flip) scale(-1f, 1f, Offset.Zero) }) {
                spot(body, -.12f, -.14f, 1.12f)
                spots.forEachIndexed { i, (angle, brush) ->
                    val an = angle + p.roll + p.shine * 2.4f; val d = lp(.72f, .5f, p.shine)
                    spot(brush, cos(an) * d, sin(an) * d, lp(.62f, .8f, p.shine), lp(if (i == 3) .16f else .24f, .78f, p.shine))
                }
                inside?.invoke(this)
                spot(glint, -.34f + .3f * sin(p.roll), -.38f + .16f * (1 - cos(p.roll)), .44f)
                drawCircle(rim, 1f, Offset.Zero)
                // On a light page the bright rim would melt into the background.
                if (!dark) drawCircle(Color(0xB3A092A6), .97f, Offset.Zero, style = Stroke(.06f))
            }
        }
    }

    /** One round gradient at ([x], [y]), cut off at the pearl's edge. */
    private fun DrawScope.spot(brush: Brush, x: Float, y: Float, r: Float, alpha: Float = 1f) =
        withTransform({ translate(x, y); scale(r, r, Offset.Zero) }) { drawCircle(brush, 1 / r, Offset(-x / r, -y / r), alpha) }

    /** A brush line: thin, thick and thin again, with a lighter streak when [off] is set. */
    private fun DrawScope.stroke(x: FloatArray, y: FloatArray, w: FloatArray, more: Float, color: Color, off: Float, i0: Int, i1: Int, end: Int) {
        if (i1 - i0 < 1) return
        for (i in i0..i1) {
            val a = max(0, i - 1); val b = min(end, i + 1)
            val dx = x[b] - x[a]; val dy = y[b] - y[a]; val m = hypot(dx, dy).let { if (it == 0f) 1f else it }
            val nx = -dy / m; val ny = dx / m; val h = max(.2f, w[i] * (if (off != 0f) .16f else 1f) + more)
            val cx = x[i] + nx * w[i] * off; val cy = y[i] + ny * w[i] * off
            lx[i] = cx + nx * h; ly[i] = cy + ny * h; rx[i] = cx - nx * h; ry[i] = cy - ny * h
        }
        path.rewind(); path.moveTo(lx[i0], ly[i0])
        for (i in i0 + 1..i1) path.lineTo(lx[i], ly[i])
        for (i in i1 downTo i0) path.lineTo(rx[i], ry[i])
        path.close(); drawPath(path, color)
    }

    private fun DrawScope.strands(t: Float, back: Color) {
        val turn = intArrayOf(1, 3, 0, 2)
        Line.entries.forEachIndexed { j, line ->
            val u = (t - .42f - .065f * turn[j]) / .8f
            if (u <= 0 || u >= 1) { from[j] = 0; to[j] = -1; return@forEachIndexed }
            val front = sm(u / .62f).pow(.85f); val tail = cl((u - .4f) / .6f).pow(2.1f); val v = sin(PI1 * cl(u / .62f))
            for (i in 0..N) {
                val s = i / N.toFloat(); val q = cl((s - tail) / max(.02f, front - tail))
                val a = max(0, i - 1); val b = min(N, i + 1); val dx = line.x[b] - line.x[a]; val dy = line.y[b] - line.y[a]
                val m = hypot(dx, dy).let { if (it == 0f) 1f else it }
                val sway = sin(PI1 * s) * 13 * sin(7 * s - t * 9 + j * 1.7f) * (1 - .5f * v)
                px[j][i] = line.x[i] - dy / m * sway; py[j][i] = line.y[i] + dx / m * sway
                var w = lp(2f, 27 - 6 * v, q.pow(.75f))
                if (front < .99f && q > .86f) w *= sqrt(max(0f, 1 - ((q - .86f) / .14f).pow(2)))
                pw[j][i] = w
            }
            from[j] = floor(tail * N).toInt(); to[j] = ceil(front * N).toInt()
        }
        // The gap in the background color makes one line pass over another.
        fun part(line: Line, i0: Int, i1: Int, gap: Int) {
            val j = line.ordinal; val a = max(i0, from[j]); val b = min(i1, to[j])
            if (b - a < 1) return
            if (gap > 0 && b > gap) stroke(px[j], py[j], pw[j], 6f, back, 0f, max(a, gap), b, N)
            stroke(px[j], py[j], pw[j], 0f, line.color, 0f, a, b, N); stroke(px[j], py[j], pw[j], 0f, line.light, -.38f, a, b, N)
        }
        part(Line.LILAC, 0, 38, 0); part(Line.SAGE, 0, 27, 0); part(Line.BRICK, 0, N, 18); part(Line.SAGE, 26, N, 29); part(Line.OCHRE, 0, N, 20); part(Line.LILAC, 37, N, 40)
    }

    private fun curve(ax: Float, ay: Float, mx: Float, my: Float, bx: Float, by: Float, p: Float): Offset {
        if (p < 0) return Offset(ax + (mx - ax) * 2 * p, ay + (my - ay) * 2 * p)
        if (p > 1) { val e = p - 1; return Offset(bx + (bx - mx) * 2 * e, by + (by - my) * 2 * e) }
        val q = 1 - p
        return Offset(q * q * ax + 2 * q * p * mx + p * p * bx, q * q * ay + 2 * q * p * my + p * p * by)
    }
    private fun place(t: Float) = if (t < 1.5f) curve(256f, 256f, 96f, 196f, 88f, 88f, rush(t / .42f)) else curve(415f, 414f, 400f, 290f, 256f, 256f, spring(t - 1.5f, 150f, .5f))

    /** Stretches along the way it flies, by how fast it goes. */
    private fun flying(t: Float, r: Float, roll: Float, shine: Float): Pose {
        val p = place(t); val v = (p - place(t - .012f)) / .012f; val k = min(.36f, v.getDistance() * .00021f)
        return Pose(p.x, p.y, r, atan2(v.y, v.x), exp(k), exp(-k), roll, shine)
    }
    private fun toCorner(t: Float) = flying(t, lp(R0, 40f, rush(t / .42f)), -1.5f * sm(t / .42f), 0f)

    private fun DrawScope.think(t: Float, back: Color, dark: Boolean) {
        val shine = 1 - sm((t - 1.15f) / .6f)
        when {
            t < .42f -> pearl(toCorner(t), dark, mirror)
            t < 1.5f -> {
                strands(t, back)
                val h = wob(t, .42f, 3.4f, 9f); val r = 40 * sqrt(1 - sm((t - .5f) / .72f))
                pearl(Pose(88 - 20 * h, 88 - 20 * h, r, PI1 / 4, exp(-.45f * h), exp(.45f * h)), dark, mirror)
                var grown = 0f; var b = wob(t, 1.38f, 3f, 7f) * .3f
                for (j in 0..3) { grown += sm((t - .42f - .065f * j - .4f) / .42f) / 4; b += .09f * wob(t, .94f + .065f * j, 3.6f, 9f) }
                pearl(Pose(415f, 414f, max(24 * sm((t - .84f) / .08f), 66 * grown.pow(.6f)) * (1 + b), PI1 / 4, 1 + b * .6f, 1 - b * .6f, 0f, shine), dark, mirror)
            }
            else -> { val s = spring(t - 1.5f, 150f, .5f); pearl(flying(t, lp(66f, R0, s) * (1 + .3f * wob(t, 1.38f, 3f, 7f)), -1.2f * (1 - cl(s)), shine), dark, mirror) }
        }
    }

    private fun idle(move: Idle, t: Float): Pose = when (move) {
        Idle.ROLL -> {
            val d = sin(2 * PI1 * sm(t / 1.45f)) * 46 * (1 - sm((t - 1.2f) / .4f)) + 14 * wob(t, 1.4f, 2.6f, 7f); val s = 1 + .04f * hill(t, 0f, 1.4f)
            Pose(x = 256 + d, roll = -d * .034f, sx = s, sy = 1 / s)
        }
        Idle.HOP -> {
            val f = cl((t - .32f) / .52f); val h = 4 * f * (1 - f)
            val e = -.26f * hill(t, 0f, .38f) + .24f * hill(t, .3f, .36f) + .1f * hill(t, .6f, .24f) - .34f * wob(t, .84f, 2.8f, 7f)
            Pose(y = 256 + R0 - R0 * exp(e) - 88 * h, sx = exp(-e), sy = exp(e), roll = -.5f * hill(t, .3f, .6f))
        }
        Idle.BEAD -> { val h = .16f * wob(t, 1.52f, 3f, 7f) + .1f * wob(t, .2f, 3f, 8f); Pose(a = beadAngle(t), sx = 1 + h, sy = 1 - h) }
        Idle.SHIMMER -> { val z = 1 + .05f * hill(t, 0f, 2.1f); Pose(sx = z, sy = z, roll = 2 * PI1 * sm(t / 2.1f), shine = .95f * hill(t, .05f, 2.1f).pow(.8f)) }
        Idle.RIBBON -> Pose(roll = -.7f * hill(t, .1f, 1.7f))
    }
    private fun beadAngle(t: Float) = -PI1 / 3 - 2 * PI1 * sm((t - .2f) / 1.35f)

    /** What circles the pearl: a gold ribbon or a tiny bead. */
    private fun DrawScope.around(move: Idle, t: Float, size: Float, dark: Boolean, behind: Boolean) {
        if (move == Idle.BEAD && behind && t > .12f && t < 1.62f) {
            val an = beadAngle(t); val d = R0 * (.7f + .78f * sin(PI1 * cl((t - .12f) / 1.5f)))
            pearl(Pose(256 + cos(an) * d, 256 + sin(an) * d, 27 * size, an + PI1 / 2, 1.22f, .82f), dark)
        }
        if (move != Idle.RIBBON) return
        val m = 120; val front = sm(t / 1.15f); val tail = cl((t - .5f) / 1.3f).pow(1.8f)
        for (i in 0..m) {
            val g = -PI1 / 2 + 2 * PI1 * i / m; val x = cos(g) * R0 * 1.52f; val y = sin(g) * R0 * .46f; val q = cl((i / m.toFloat() - tail) / max(.02f, front - tail))
            bx[i] = 256 + x * .9f + y * .42f; by[i] = 256 - x * .42f + y * .9f
            var w = lp(1f, 17f, q.pow(.8f)); if (q > .88f) w *= sqrt(max(0f, 1 - ((q - .88f) / .12f).pow(2)))
            bw[i] = w * size
        }
        val a = floor(tail * m).toInt(); val b = min(m, ceil(front * m).toInt()); var s = -1
        for (i in a..b + 1) {
            val mine = i <= b && (sin(-PI1 / 2 + 2 * PI1 * i / m) > 0) != behind
            if (mine && s < 0) s = i
            if (!mine && s >= 0) { val e = min(i, b); stroke(bx, by, bw, 0f, Line.OCHRE.color, 0f, s, e, m); stroke(bx, by, bw, 0f, Line.OCHRE.light, -.38f, s, e, m); s = -1 }
        }
    }
}
