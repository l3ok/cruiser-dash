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
import androidx.compose.material3.Text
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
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

/** Dark card with a hairline border. Alert = pulsing red fill (unmissable, unlike a red accent). */
@Composable
fun Card(modifier: Modifier = Modifier, alert: Boolean = false, padding: Float = 12f, content: @Composable () -> Unit) {
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
        0.30f, 0.75f, infiniteRepeatable(tween(550), RepeatMode.Reverse), label = "p",
    )
    val shape = RoundedCornerShape(scaledDp(12f))
    Box(
        modifier
            .clip(shape)
            .background(if (alert) C.Danger.copy(alpha = pulse) else C.Card)
            .border(1.dp, if (alert) C.Danger else C.Border, shape)
            .padding(scaledDp(padding)),
    ) { content() }
}

@Composable
fun Label(text: String, modifier: Modifier = Modifier, size: Float = 13f, color: Color = C.Dim) {
    Text(
        text, modifier, color = color, fontSize = scaledSp(size), fontFamily = Cond,
        fontWeight = FontWeight.Medium, letterSpacing = scaledSp(1.6f),
    )
}

/** Big numeric text: condensed bold, tabular digits so values don't jitter. */
@Composable
fun Num(text: String, size: Float, color: Color = C.Text, modifier: Modifier = Modifier) {
    Text(
        text, modifier, color = color, fontSize = scaledSp(size), fontFamily = Cond,
        fontWeight = FontWeight.Bold, style = TextStyle(fontFeatureSettings = "tnum"),
        maxLines = 1,
    )
}

@Composable
fun Unit(text: String, size: Float = 14f, modifier: Modifier = Modifier) {
    Text(
        text, modifier, color = C.Dim, fontSize = scaledSp(size), fontFamily = Cond,
        fontWeight = FontWeight.Medium,
    )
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
            Row(verticalAlignment = Alignment.Bottom) {
                Num(value, size, levelColor(level))
                Unit(" $unit", maxOf(size * 0.35f, 13f), Modifier.padding(bottom = scaledDp(4f)))
            }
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
        text, color = color, fontSize = scaledSp(14f), fontFamily = Cond, fontWeight = FontWeight.Bold,
        letterSpacing = scaledSp(1.4f),
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .border(1.dp, color.copy(alpha = 0.6f), RoundedCornerShape(50))
            .padding(horizontal = scaledDp(9f), vertical = scaledDp(2f)),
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
fun Chip(text: String, modifier: Modifier = Modifier, on: Boolean = false, onClick: () -> kotlin.Unit) {
    androidx.compose.material3.Text(
        text, color = C.Text, fontSize = scaledSp(14f), fontFamily = Cond, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = modifier.clip(RoundedCornerShape(50)).border(1.dp, if (on) C.Red else C.Border, RoundedCornerShape(50))
            .background(if (on) C.Red.copy(alpha = 0.22f) else C.Track.copy(alpha = 0.45f)).clickable { onClick() }.padding(horizontal = scaledDp(10f), vertical = scaledDp(9f)),
    )
}
