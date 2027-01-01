package za.lc79.dash.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.em
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.size
import kotlin.math.roundToInt
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun scaledSp(x: Float): TextUnit = (x * LocalScale.current * UiScale.text).sp

@Composable
fun scaledDp(x: Float) = (x * LocalScale.current).dp

enum class Level { Normal, Warn, Alert }

/** Background of every screen: a soft light from above, red at night. */
fun Modifier.screenBg(): Modifier = drawWithCache {
    val w = size.width; val h = size.height
    val base = Brush.verticalGradient(if (C.day) listOf(Color(0xFFDFE2E6), Color(0xFFC9CDD3)) else listOf(Color(0xFF0D0E11), Color(0xFF08090B)))
    val centre = Offset(w / 2, -0.24f * h); val r = 0.88f * w
    val glow = if (C.day) Brush.radialGradient(0f to Color.White, 0.75f to Color(0x00FFFFFF), center = centre, radius = r)
        else Brush.radialGradient(0f to Color(0xFF5A1216), 0.42f to Color(0xFF24090C), 0.78f to Color(0x000A0B0D), center = centre, radius = r)
    val squash = (0.7f * h) / r
    onDrawBehind {
        drawRect(base)
        withTransform({ scale(1f, squash, centre) }) { drawRect(glow, Offset(0f, centre.y), Size(w, r)) }
    }
}

/** Scales a reading down when it does not fit its place (large text, long units). [wrap] keeps the width and only fits the height. */
fun Modifier.fit(wrap: Boolean = false): Modifier = layout { m, c ->
    val p = m.measure(Constraints(maxWidth = if (wrap) c.maxWidth else Constraints.Infinity))
    val sx = if (c.hasBoundedWidth && p.width > c.maxWidth) c.maxWidth.toFloat() / p.width else 1f
    val sy = if (c.hasBoundedHeight && p.height > c.maxHeight) c.maxHeight.toFloat() / p.height else 1f
    val s = minOf(sx, sy)
    val w = (p.width * s).roundToInt().coerceIn(c.minWidth, maxOf(c.minWidth, c.maxWidth)); val h = (p.height * s).roundToInt().coerceIn(c.minHeight, maxOf(c.minHeight, c.maxHeight))
    layout(w, h) { p.placeWithLayer(0, 0) { scaleX = s; scaleY = s; transformOrigin = TransformOrigin(0f, 0f) } }
}

/** Look of a button: grey, or the red fill when it is selected or the main action. */
fun Modifier.key(on: Boolean = false, shape: Shape = RoundedCornerShape(50)): Modifier = clip(shape).then(if (on) Modifier.background(C.RedFill) else Modifier.background(C.Key))

/** Look of a list row; [on] marks the chosen one. */
@Composable
fun Modifier.listRow(on: Boolean = false): Modifier {
    val shape = RoundedCornerShape(scaledDp(12f))
    return clip(shape).background(if (on) C.Red.copy(alpha = 0.20f) else C.Key.copy(alpha = 0.6f)).then(if (on) Modifier.border(1.dp, C.Red, shape) else Modifier)
}

/** Look of a text field or an inset list. */
@Composable
fun Modifier.well(): Modifier {
    val shape = RoundedCornerShape(scaledDp(12f))
    return clip(shape).background(C.Well).border(1.dp, C.Track, shape)
}

/** Raised panel. Alert = pulsing red fill (unmissable, unlike a red accent). */
@Composable
fun Card(modifier: Modifier = Modifier, alert: Boolean = false, padding: Float = 12f, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(scaledDp(18f))
    val fill = if (alert) {
        val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
            0.30f, 0.75f, infiniteRepeatable(tween(550), RepeatMode.Reverse), label = "p",
        )
        Modifier.background(C.Card).background(C.Danger.copy(alpha = pulse)).border(1.dp, C.Danger, shape)
    } else Modifier.background(C.CardFill).border(1.dp, C.CardEdge, shape)
    Box(modifier.clip(shape).then(fill).padding(scaledDp(padding))) { androidx.compose.runtime.CompositionLocalProvider(LocalAlert provides alert) { content() } }
}

/** Quiet text colour; on a red alert card it turns to the full text colour so it stays readable. */
private val LocalAlert = compositionLocalOf { false }
@Composable
fun dim(): Color = if (LocalAlert.current) C.Text else C.Dim

/** Saira's own line is 1.574 times the font size. Compose keeps that for the first and last line, so it is cut off here. */
private const val SAIRA_LINE = 1.574f

/** Every text in the app goes through here. */
@Composable
fun Text(
    text: String, modifier: Modifier = Modifier, color: Color = C.Text, fontSize: TextUnit = scaledSp(14f), fontFamily: FontFamily = Cond, fontWeight: FontWeight = FontWeight.Medium,
    textAlign: TextAlign? = null, overflow: TextOverflow = TextOverflow.Clip, maxLines: Int = Int.MAX_VALUE, softWrap: Boolean = true, letterSpacing: TextUnit = TextUnit.Unspecified, line: Float = 1.22f, tabular: Boolean = false,
) {
    val tight = if (fontFamily !== Cond) Modifier else Modifier.layout { m, c ->
        val p = m.measure(c); val cut = ((SAIRA_LINE - line) * fontSize.toPx()).roundToInt()
        val h = (p.height - cut).coerceIn(c.minHeight, maxOf(c.minHeight, c.maxHeight))
        layout(p.width, h) { p.place(0, (h - p.height) / 2) }
    }
    androidx.compose.material3.Text(
        text, modifier.then(tight), color = color, fontSize = fontSize, fontFamily = fontFamily, fontWeight = fontWeight, textAlign = textAlign, overflow = overflow, maxLines = maxLines, softWrap = softWrap,
        letterSpacing = letterSpacing, lineHeight = line.em, style = if (tabular) BaseText.copy(fontFeatureSettings = "tnum") else BaseText,
    )
}

@Composable
fun Label(text: String, modifier: Modifier = Modifier, size: Float = 13f, color: Color = dim()) = Text(text, modifier, color, scaledSp(size))

/** Big numeric text: light when large, tabular digits so values don't jitter. */
@Composable
fun Num(text: String, size: Float, color: Color = C.Text, modifier: Modifier = Modifier, weight: FontWeight = if (size >= 31f) FontWeight.Light else if (size >= 26f) FontWeight.Normal else FontWeight.Medium) =
    Text(text, modifier, color, scaledSp(size), fontWeight = weight, letterSpacing = (-0.02).em, line = 1.05f, maxLines = 1, softWrap = false, tabular = true)

@Composable
fun Unit(text: String, size: Float = 14f, modifier: Modifier = Modifier) = Text(text, modifier, dim(), scaledSp(size), maxLines = 1, softWrap = false)

/** A number with its unit on the same baseline; shrinks when the place is too narrow. */
@Composable
fun Reading(value: String, unit: String, size: Float, color: Color = C.Text, modifier: Modifier = Modifier, weight: FontWeight? = null) {
    Row(modifier.fit()) {
        if (weight == null) Num(value, size, color, Modifier.alignByBaseline()) else Num(value, size, color, Modifier.alignByBaseline(), weight)
        if (unit.isNotEmpty()) Unit(unit, maxOf(size * 0.34f, 12f), Modifier.alignByBaseline().padding(start = scaledDp(4f)))
    }
}

/** 270 degree dial. Without a value only the track is drawn. [zone] (0..1) starts the red part of the scale. */
@Composable
fun Dial(frac: Float?, color: Color, modifier: Modifier = Modifier, stroke: Float = 8.5f, zone: Float? = null, ticks: Boolean = false, knob: Boolean = false, centred: Boolean = false, alert: Boolean = false) {
    val f by animateFloatAsState((frac ?: 0f).coerceIn(0f, 1f), tween(300), label = "dial")
    val sw = scaledDp(stroke); val tick = scaledDp(4f)
    Canvas(modifier) {
        val w = sw.toPx(); val pad = if (knob) w * 0.85f else w / 2
        val r = if (centred) minOf(size.width, size.height) / 2 - pad else minOf(size.width / 2 - pad, (size.height - 2 * pad) / 1.707f)
        if (r <= w) return@Canvas
        val c = Offset(size.width / 2, if (centred) size.height / 2 else pad + r + (size.height - 2 * pad - 1.707f * r) / 2)
        fun arc(from: Float, to: Float, col: Color) = drawArc(col, 135f + 270f * from, 270f * (to - from), false, Offset(c.x - r, c.y - r), Size(2 * r, 2 * r), style = Stroke(w, cap = StrokeCap.Round))
        fun at(t: Float, rad: Float): Offset { val a = Math.toRadians((135 + 270 * t).toDouble()); return Offset(c.x + rad * cos(a).toFloat(), c.y + rad * sin(a).toFloat()) }
        arc(0f, 1f, if (alert) C.Text.copy(alpha = 0.25f) else C.Track)
        if (zone != null) arc(zone, 1f, (if (alert) C.Text else C.Red).copy(alpha = 0.38f))
        if (frac != null && f > 0.002f) arc(0f, f, if (alert) C.Text else color)
        if (ticks) for (i in 0..10) drawLine((if (alert) C.Text else C.Dim).copy(alpha = 0.6f), at(i / 10f, r - w * 0.95f), at(i / 10f, r - w * 0.95f - tick.toPx()), 1.5f * density)
        if (knob && frac != null) drawCircle(C.Text, w * 0.83f, at(f, r))
    }
}

@Composable
fun levelColor(level: Level) = if (level == Level.Warn) C.Warn else C.Text

@Composable
fun StatTile(
    label: String, value: String, unit: String, modifier: Modifier = Modifier,
    level: Level = Level.Normal, bar: Float? = null, size: Float = 46f,
) {
    Card(modifier, alert = level == Level.Alert) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
            Label(label, color = if (level == Level.Alert) C.Text else C.Dim)
            Reading(value, unit, size, levelColor(level))
            if (bar != null) {
                androidx.compose.foundation.layout.Spacer(Modifier.height(scaledDp(4f)))
                Box(Modifier.fillMaxWidth().height(scaledDp(4f)).clip(RoundedCornerShape(50)).background(C.Track)) {
                    Box(
                        Modifier.fillMaxWidth(bar.coerceIn(0f, 1f)).height(scaledDp(4f))
                            .clip(RoundedCornerShape(50))
                            .background(if (level == Level.Normal) C.Red else C.Text),
                    )
                }
            }
        }
    }
}

/**
 * Rolling history for the sparklines: one sample every 500 ms, newest last. The recorder pushes from a background thread
 * while the screen is drawing, so every series is an immutable list that is replaced whole (never edited in place):
 * iterating a list that another thread is editing crashed the app with ConcurrentModificationException.
 */
class History(val cap: Int = 240) {
    private val _boost = mutableStateOf<List<Float>>(emptyList())
    private val _amps = mutableStateOf<List<Float>>(emptyList())
    private val _coolant = mutableStateOf<List<Float>>(emptyList())
    private val _l100 = mutableStateOf<List<Float>>(emptyList())
    val boost: List<Float> get() = _boost.value
    val amps: List<Float> get() = _amps.value
    val coolant: List<Float> get() = _coolant.value
    val l100: List<Float> get() = _l100.value

    @Synchronized
    fun push(e: za.lc79.dash.data.EngineState?, b: za.lc79.dash.data.BatteryState?) {
        add(_boost, e?.boostKpa?.toFloat())
        add(_coolant, e?.coolantC?.toFloat())
        add(_l100, e?.instL100)
        add(_amps, b?.currentA)
    }

    /** Refills the graphs from recorded samples (1 s apart; each is added twice to match the 500 ms graph step). */
    @Synchronized
    fun restore(samples: List<za.lc79.dash.data.Sample>) {
        for (s in samples) repeat(2) {
            add(_boost, s.boost?.toFloat()); add(_coolant, s.coolant?.toFloat()); add(_amps, s.battA); add(_l100, s.l100)
        }
    }

    @Synchronized
    fun clear() { _boost.value = emptyList(); _amps.value = emptyList(); _coolant.value = emptyList(); _l100.value = emptyList() }

    private fun add(s: androidx.compose.runtime.MutableState<List<Float>>, v: Float?) {
        if (v == null) return
        val old = s.value
        s.value = if (old.size >= cap) old.subList(old.size - cap + 1, old.size) + v else old + v
    }
}

@Composable
fun rememberHistory(state: za.lc79.dash.data.DashboardState): History {
    val h = remember { History() }
    val cur by rememberUpdatedState(state)
    LaunchedEffect(Unit) {
        while (true) {
            h.push(cur.engine, cur.battery)
            delay(500)
        }
    }
    return h
}

/** Filled line chart, newest sample at the right edge. */
@Composable
fun Sparkline(
    values: List<Float>, min: Float, max: Float, color: Color,
    modifier: Modifier = Modifier, cap: Int = 240,
) {
    Canvas(modifier) {
        val n = values.size
        val span = (max - min).coerceAtLeast(0.001f)
        fun y(v: Float) = size.height * (1f - ((v - min) / span).coerceIn(0f, 1f))
        if (min < 0f && max > 0f) {
            drawLine(C.Border, Offset(0f, y(0f)), Offset(size.width, y(0f)), strokeWidth = 2f)
        }
        if (n < 2) return@Canvas
        fun x(i: Int) = size.width - (n - 1 - i) * size.width / (cap - 1)
        val line = Path()
        values.forEachIndexed { i, v -> if (i == 0) line.moveTo(x(i), y(v)) else line.lineTo(x(i), y(v)) }
        val fill = Path().apply {
            addPath(line)
            lineTo(x(n - 1), size.height)
            lineTo(x(0), size.height)
            close()
        }
        drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.32f), Color.Transparent)))
        drawPath(line, color, style = Stroke(width = 3f, join = StrokeJoin.Round))
    }
}

/** Segmented horizontal meter. Segments from [warnFrom] (0..1) up are amber. */
@Composable
fun SegBar(
    frac: Float, color: Color, modifier: Modifier = Modifier,
    segments: Int = 20, warnFrom: Float = 2f,
) {
    val f by animateFloatAsState(frac.coerceIn(0f, 1f), tween(250), label = "seg")
    Canvas(modifier) {
        val gap = size.width * 0.008f
        val w = (size.width - gap * (segments - 1)) / segments
        for (i in 0 until segments) {
            val on = (i + 0.5f) / segments <= f
            val c = when {
                !on -> C.Track
                (i + 0.5f) / segments >= warnFrom -> C.Warn
                else -> color
            }
            drawRoundRect(c, Offset(i * (w + gap), 0f), Size(w, size.height), CornerRadius(w * 0.2f))
        }
    }
}

@Composable
fun Pill(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text, color = if (color == C.Danger) C.RedText else color, fontSize = scaledSp(12f), maxLines = 1, softWrap = false,
        modifier = modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.20f)).padding(horizontal = scaledDp(10f), vertical = scaledDp(3f)),
    )
}

@Composable
fun Dot(label: String, color: Color, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.height(scaledDp(10f)).aspectRatio(1f).clip(RoundedCornerShape(50)).background(color))
        Label(" $label", size = 14f)
    }
}

/** Wide, finger-sized quick button that shortens long names. */
@Composable
fun Chip(text: String, modifier: Modifier = Modifier, on: Boolean = false, height: Float = 38f, onClick: () -> kotlin.Unit) {
    Box(modifier.height(scaledDp(height)).key().clickable { onClick() }.padding(horizontal = scaledDp(12f)), contentAlignment = Alignment.Center) {
        Text(text, color = if (on) C.RedText else C.Text, fontSize = scaledSp(13.4f), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** One choice out of a few, drawn as a single switch. Each option: text, selected, action. */
@Composable
fun Segmented(options: List<Triple<String, Boolean, () -> kotlin.Unit>>, modifier: Modifier = Modifier, height: Float = 38f) {
    Row(modifier.key().padding(scaledDp(2f)), horizontalArrangement = Arrangement.spacedBy(scaledDp(2f))) {
        for ((text, on, go) in options) Box(
            Modifier.weight(1f).height(scaledDp(height)).clip(RoundedCornerShape(50)).then(if (on) Modifier.background(C.RedFill) else Modifier).clickable { go() }.padding(horizontal = scaledDp(6f)),
            contentAlignment = Alignment.Center,
        ) { Text(text, color = if (on) C.OnRed else C.Text, fontSize = scaledSp(13.4f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

/** Line icons, drawn in a 24 x 24 box. */
enum class Icon(data: String) {
    CAMERA("M5 7.5h8.5a2 2 0 0 1 2 2v5a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-5a2 2 0 0 1 2-2zM15.5 11l5.5-3v8l-5.5-3"),
    BT("M7 7l10 10-5 4V3l5 4L7 17"),
    OBD("M4 8h16l-2 9H6zM8.5 12h.01M12 12h.01M15.5 12h.01"),
    SHUNT("M5 7h14a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V9a2 2 0 0 1 2-2zM7 7V4.5M17 7V4.5M7 13h3M14 13h3M15.5 11.5v3"),
    WIFI("M3 9.5a13 13 0 0 1 18 0M6.2 13a8.5 8.5 0 0 1 11.6 0M9.4 16.5a4 4 0 0 1 5.2 0M12 20h.01"),
    GEAR("M8.8 12a3.2 3.2 0 1 0 6.4 0a3.2 3.2 0 1 0-6.4 0M12 3v3M12 18v3M3 12h3M18 12h3M5.6 5.6l2.1 2.1M16.3 16.3l2.1 2.1M18.4 5.6l-2.1 2.1M7.7 16.3l-2.1 2.1"),
    ROUTE("M12 3L19.5 20L12 16.2L4.5 20z");

    val path: Path by lazy { PathParser().parsePathString(data).toPath() }
}

@Composable
fun LineIcon(icon: Icon, color: Color, size: Float) {
    Canvas(Modifier.size(scaledDp(size))) {
        scale(this.size.width / 24f, Offset.Zero) { drawPath(icon.path, color, style = Stroke(1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
    }
}
