package com.emilioeh.semachorus.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.emilioeh.semachorus.Signal

@Composable
fun Say(text: String, style: TextStyle = Type.body, color: Color = paint.text, modifier: Modifier = Modifier, lines: Int = Int.MAX_VALUE, align: TextAlign? = null) =
    Text(text, modifier, color, style = style, maxLines = lines, overflow = TextOverflow.Ellipsis, textAlign = align)

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) = Say(text, Type.small, paint.muted, modifier.semantics { heading() })

@Composable
fun Thin(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(1.dp).background(paint.line))

/** False when the phone's "Remove animations" setting is on. */
@Composable
fun moves() = LocalMotion.current && remember { android.animation.ValueAnimator.areAnimatorsEnabled() }

@Composable
fun pulse(on: Boolean): Float {
    // With "Remove animations" on, a working dot stays at full color instead of stopping half faded.
    if (!on || !moves()) return 1f
    val a by rememberInfiniteTransition(label = "pulse").animateFloat(1f, .4f, infiniteRepeatable(tween(1000), RepeatMode.Reverse), label = "pulse")
    return a
}

@Composable
fun Dot(signal: Signal, size: Dp = 8.dp, modifier: Modifier = Modifier) {
    val beat = pulse(signal == Signal.WORKING)
    Box(modifier.size(size).alpha(beat).clip(CircleShape).background(signal.color()).semantics { contentDescription = signal.spoken })
}

/** One piece for each step of the job. */
@Composable
fun Ring(pieces: List<Signal>, size: Dp = 22.dp) {
    val colors = pieces.map { it.color() }
    val beat = pulse(Signal.WORKING in pieces)
    val done = pieces.count { it == Signal.READY }
    Box(Modifier.size(size).semantics { contentDescription = "$done of ${pieces.size} steps done" }.drawBehind {
        val w = 2.4.dp.toPx(); val n = colors.size
        val gap = if (n == 1) 0f else 20f
        colors.forEachIndexed { i, c ->
            drawArc(c.copy(alpha = if (pieces[i] == Signal.WORKING) beat else 1f), -90f + i * 360f / n + gap / 2, 360f / n - gap, false,
                Offset(w / 2, w / 2), Size(this.size.width - w, this.size.height - w), style = Stroke(w, cap = StrokeCap.Round))
        }
    })
}

enum class Fill { SOLID, SOFT, OUTLINE, PLAIN }

@Composable
fun Pill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, fill: Fill = Fill.SOFT, big: Boolean = false, enabled: Boolean = true) {
    val p = paint
    val back = when (fill) { Fill.SOLID -> p.text; Fill.SOFT -> p.raised; else -> Color.Transparent }
    val ink = if (fill == Fill.SOLID) p.back else p.text
    val touch = remember { MutableInteractionSource() }
    // The touch area is at least 48 high; the pill itself can be smaller.
    Box(
        modifier.defaultMinSize(minHeight = 48.dp).clickable(touch, null, enabled, role = Role.Button, onClick = onClick).alpha(if (enabled) 1f else .4f),
        contentAlignment = Alignment.Center, propagateMinConstraints = false,
    ) {
        val fillWidth = if (big) Modifier.fillMaxWidth() else Modifier
        Box(
            fillWidth.defaultMinSize(minHeight = if (big) 44.dp else 34.dp).clip(RoundedCornerShape(24.dp)).background(back)
                .then(if (fill == Fill.OUTLINE) Modifier.border(1.dp, p.edge, RoundedCornerShape(24.dp)) else Modifier)
                .indication(touch, ripple(color = ink)).padding(horizontal = if (big) 16.dp else 14.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) { Say(text, Type.button, ink, align = TextAlign.Center) }
    }
}

enum class Mark { BACK, NEXT, CLOSE, UP, PLUS, DOWN, CHECK, GEAR, COPY, AGAIN, GOOD, BAD, MORE, CHATS }

@Composable
fun Icon(mark: Mark, says: String?, color: Color = paint.text, size: Dp = 20.dp) {
    Box(Modifier.size(size).then(if (says != null) Modifier.semantics { contentDescription = says } else Modifier).drawBehind { draw(mark, color) })
}

private fun DrawScope.draw(mark: Mark, c: Color) {
    val w = 1.7.dp.toPx(); val s = size.width
    fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(c, Offset(x1 * s, y1 * s), Offset(x2 * s, y2 * s), w, StrokeCap.Round)
    when (mark) {
        Mark.BACK -> { line(.66f, .12f, .3f, .5f); line(.3f, .5f, .66f, .88f) }
        Mark.NEXT -> { line(.34f, .12f, .7f, .5f); line(.7f, .5f, .34f, .88f) }
        Mark.CLOSE -> { line(.2f, .2f, .8f, .8f); line(.2f, .8f, .8f, .2f) }
        Mark.UP -> { line(.5f, .82f, .5f, .18f); line(.22f, .46f, .5f, .18f); line(.78f, .46f, .5f, .18f) }
        Mark.PLUS -> { line(.5f, .15f, .5f, .85f); line(.15f, .5f, .85f, .5f) }
        Mark.DOWN -> { line(.2f, .36f, .5f, .66f); line(.5f, .66f, .8f, .36f) }
        Mark.CHECK -> { line(.18f, .52f, .4f, .74f); line(.4f, .74f, .82f, .28f) }
        Mark.COPY -> { val r = androidx.compose.ui.geometry.CornerRadius(.12f * s); val st = Stroke(w)
            drawRoundRect(c, Offset(.34f * s, .34f * s), Size(.54f * s, .54f * s), r, style = st); line(.14f, .24f, .14f, .56f); line(.24f, .14f, .56f, .14f); drawArc(c, 180f, 90f, false, Offset(.14f * s, .14f * s), Size(.2f * s, .2f * s), style = st) }
        Mark.AGAIN -> { drawArc(c, -50f, 300f, false, Offset(.14f * s, .14f * s), Size(.72f * s, .72f * s), style = Stroke(w, cap = StrokeCap.Round)); line(.76f, .02f, .74f, .24f); line(.74f, .24f, .96f, .26f) }
        Mark.GOOD, Mark.BAD -> { fun y(v: Float) = if (mark == Mark.GOOD) v else 1 - v
            line(.12f, y(.44f), .12f, y(.88f)); line(.12f, y(.44f), .3f, y(.44f)); line(.3f, y(.44f), .3f, y(.88f)); line(.12f, y(.88f), .3f, y(.88f))
            line(.3f, y(.46f), .5f, y(.1f)); line(.5f, y(.1f), .6f, y(.2f)); line(.6f, y(.2f), .56f, y(.4f)); line(.56f, y(.4f), .88f, y(.42f)); line(.88f, y(.42f), .78f, y(.86f)); line(.78f, y(.86f), .3f, y(.86f)) }
        Mark.MORE -> { for (x in listOf(.16f, .5f, .84f)) drawCircle(c, .075f * s, Offset(x * s, .5f * s)) }
        Mark.CHATS -> { line(.12f, .22f, .88f, .22f); line(.12f, .5f, .7f, .5f); line(.12f, .78f, .5f, .78f) }
        Mark.GEAR -> {
            line(.1f, .3f, .9f, .3f); line(.1f, .7f, .9f, .7f)
            drawCircle(c, .12f * s, Offset(.65f * s, .3f * s)); drawCircle(c, .12f * s, Offset(.35f * s, .7f * s))
        }
    }
}

@Composable
fun IconButton(mark: Mark, says: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = paint.text) {
    Box(modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = says, onClick = onClick), contentAlignment = Alignment.Center) { Icon(mark, says, color) }
}

/** On everything that is made up, so it never looks like real work. */
@Composable
fun SampleTag(onClick: () -> Unit) {
    Box(Modifier.defaultMinSize(48.dp, 48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClickLabel = "What sample means", onClick = onClick), contentAlignment = Alignment.Center) {
        Box(Modifier.border(1.dp, paint.edge, RoundedCornerShape(7.dp)).padding(horizontal = 7.dp, vertical = 2.dp)) { Say("Sample", Type.small.copy(fontSize = Type.small.fontSize * .9f), paint.muted) }
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(paint.card).border(1.dp, paint.line, RoundedCornerShape(16.dp)).padding(16.dp), content = content)

/** A plain text box, used by the bar, the notes and the forms. */
@Composable
fun Field(text: String, onText: (String) -> Unit, hint: String, modifier: Modifier = Modifier, lines: Int = 4, minLines: Int = 1, send: (() -> Unit)? = null) {
    BasicTextField(
        text, onText, if (text.isEmpty()) modifier.semantics { contentDescription = hint } else modifier,
        textStyle = Type.body.copy(color = paint.text), cursorBrush = SolidColor(paint.text), maxLines = lines, minLines = minLines,
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = if (send != null) ImeAction.Send else ImeAction.Default),
        keyboardActions = KeyboardActions(onSend = { send?.invoke() }),
        decorationBox = { inner -> Box { if (text.isEmpty()) Say(hint, Type.body, paint.muted, lines = maxOf(1, minLines)); inner() } },
    )
}

@Composable
fun BoxedField(text: String, onText: (String) -> Unit, hint: String, modifier: Modifier = Modifier, minLines: Int = 1, lines: Int = 5) =
    Field(text, onText, hint, modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(paint.card).border(1.dp, paint.line, RoundedCornerShape(14.dp)).padding(14.dp), lines, minLines)
