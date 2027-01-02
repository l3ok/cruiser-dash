package za.lc79.dash.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import kotlin.math.abs
import kotlin.math.roundToInt
import za.lc79.dash.audio.Ak7604
import za.lc79.dash.audio.EQ_CENTRE
import za.lc79.dash.audio.EQ_CUSTOM
import za.lc79.dash.audio.EQ_EDGE
import za.lc79.dash.audio.EQ_FLAT
import za.lc79.dash.audio.EQ_MAX
import za.lc79.dash.audio.EqUi
import za.lc79.dash.audio.Knob
import za.lc79.dash.audio.Wide

data class EqActions(
    val onShown: () -> kotlin.Unit = {}, val onPreset: (Int) -> kotlin.Unit = {}, val onFlat: () -> kotlin.Unit = {},
    val onGain: (Int, Int) -> kotlin.Unit = { _, _ -> }, val onFreq: (Int, Int) -> kotlin.Unit = { _, _ -> },
    val onLoud: (Int) -> kotlin.Unit = {}, val onSub: (Int) -> kotlin.Unit = {}, val onFader: (Int) -> kotlin.Unit = {}, val onBalance: (Int) -> kotlin.Unit = {},
    /** Opens the radio's own equaliser screen. */
    val onFactory: () -> kotlin.Unit = {},
    /** The other settings of the 16-band chip. */
    val onTurn: (Map<Knob, Int>) -> kotlin.Unit = {},
)

private fun signed(v: Int) = if (v > 0) "+$v" else if (v < 0) "−${-v}" else "0"

/** Sound settings of the radio itself: they apply to every source. */
@Composable
internal fun EqTab(eq: EqUi, a: EqActions) {
    LaunchedEffect(Unit) { a.onShown() }
    if (eq.state != EqUi.State.READY) {
        Card(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize(), Arrangement.spacedBy(scaledDp(14f), Alignment.CenterVertically), Alignment.CenterHorizontally) {
                Text(when (eq.state) {
                    EqUi.State.ASKING -> "Reading the sound settings…"
                    EqUi.State.NO_ANSWER -> "The radio did not answer."
                    else -> "This radio's sound chip can only be set on its own screen."
                }, color = C.Text, fontSize = scaledSp(19f), fontFamily = Cond)
                Row(horizontalArrangement = Arrangement.spacedBy(scaledDp(10f))) {
                    if (eq.state == EqUi.State.NO_ANSWER) Button("Try again", a.onShown)
                    Button("Open the radio's equaliser", a.onFactory)
                }
            }
        }
        return
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
        Segmented(EqUi.PRESETS.mapIndexed { i, n -> Triple(n, eq.mode == i + 1) { a.onPreset(i + 1) } } + Triple("Own", eq.custom) { a.onPreset(EQ_CUSTOM) }, Modifier.fillMaxWidth(), 36f)
        if (eq.wide != null) { WideEq(eq, eq.wide, a); return@Column }
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(scaledDp(10f))) {
            Card(Modifier.weight(1.25f).fillMaxHeight()) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(scaledDp(14f))) {
                    listOf("Bass", "Mid", "Treble").forEachIndexed { i, name ->
                        val b = eq.bands[i]
                        Column(Modifier.weight(1f).fillMaxHeight(), Arrangement.spacedBy(scaledDp(6f)), Alignment.CenterHorizontally) {
                            Label(name, size = 14f)
                            Num(signed(b.gain - EQ_FLAT), 28f)
                            Slider(b.gain, EQ_MAX, EQ_FLAT, true, Modifier.weight(1f).width(scaledDp(76f)).testTag("eq$i")) { a.onGain(i, it) }
                            EqUi.FREQS[i].mapIndexed { n, f -> Triple(f, b.freq == n) { a.onFreq(i, n) } }.chunked(2).forEach { Segmented(it, Modifier.fillMaxWidth(), 34f) }
                        }
                    }
                }
            }
            Card(Modifier.weight(1f).fillMaxHeight()) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                    Setting("Loudness") { Segmented(listOf("Off", "Low", "Mid", "High").mapIndexed { i, n -> Triple(n, eq.loud == i) { a.onLoud(i) } }, Modifier.fillMaxWidth(), 34f) }
                    Setting("Subwoofer below, Hz") { Segmented(EqUi.SUBS.mapIndexed { i, n -> Triple(n, eq.sub == i) { a.onSub(i) } }, Modifier.fillMaxWidth(), 34f) }
                    Setting("Left / right", side(eq.balance, "Left", "Right")) { Slider(eq.balance, EQ_EDGE, EQ_CENTRE, false, Modifier.fillMaxWidth().height(scaledDp(40f)).testTag("balance"), a.onBalance) }
                    Setting("Front / rear", side(eq.fader, "Front", "Rear")) { Slider(eq.fader, EQ_EDGE, EQ_CENTRE, false, Modifier.fillMaxWidth().height(scaledDp(40f)).testTag("fader"), a.onFader) }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(scaledDp(8f), Alignment.End)) {
                        Button("Flat", a.onFlat); Button("Radio's own screen", a.onFactory)
                    }
                }
            }
        }
    }
}

private enum class EqPage(val title: String) { BANDS("Bands"), BASS("Bass"), EFFECTS("Effects"), SPEAKERS("Speakers"), DELAY("Delay") }

/** The 16-band chip, with the same settings as the radio's own pages. */
@Composable
private fun ColumnScope.WideEq(eq: EqUi, w: Wide, a: EqActions) {
    var page by rememberSaveable { mutableStateOf(EqPage.BANDS) }
    val bar = Modifier.fillMaxWidth().height(scaledDp(38f))
    val full = Modifier.fillMaxWidth()
    fun turn(k: Knob, v: Int) = a.onTurn(mapOf(k to v))
    @Composable fun Pick(name: String, k: Knob, names: List<String>) = Setting(name) { Segmented(names.mapIndexed { i, n -> Triple(n, w[k] == i) { turn(k, i) } }, full, 34f) }
    @Composable fun Bar(name: String, k: Knob, value: String = "${w[k]}", zero: Int = 0) = Setting(name, value) { Slider(w[k], k.max, zero, false, bar.testTag(k.name)) { turn(k, it) } }
    @Composable fun hz(k: Knob, names: List<String>) = names[w[k]].let { if (it == "Off") it else "$it Hz" }
    Card(Modifier.weight(1f).fillMaxWidth()) {
        when (page) {
            EqPage.BANDS -> Row(Modifier.fillMaxSize()) {
                w.db.forEachIndexed { i, db ->
                    Column(Modifier.weight(1f).fillMaxHeight(), Arrangement.spacedBy(scaledDp(2f)), Alignment.CenterHorizontally) {
                        Num(signed(db), 17f)
                        Slider(db + Ak7604.MAX_DB, 2 * Ak7604.MAX_DB, Ak7604.MAX_DB, true, Modifier.weight(1f).fillMaxWidth().testTag("eq$i")) { a.onGain(i, it) }
                        Label(Ak7604.NAMES[i], size = 13f)
                    }
                }
            }
            EqPage.BASS -> Columns({
                Bar("Bass boost", Knob.BASS)
                Pick("Bass boost at, Hz", Knob.BASS_HZ, Ak7604.BASS_HZ)
                Pick("Loudness", Knob.LOUD, listOf("Off", "Low", "High"))
            }, {
                Bar("Subwoofer", Knob.SUB)
                Bar("Subwoofer frequency", Knob.SUB_HZ, hz(Knob.SUB_HZ, Ak7604.SUB_HZ))
                Bar("Bass filter, four speakers", Knob.CUT, hz(Knob.CUT, Ak7604.CUT_HZ))
                Bar("Bass filter, centre", Knob.CUT_C, hz(Knob.CUT_C, Ak7604.CUT_HZ))
            })
            EqPage.EFFECTS -> Columns({
                Pick("High frequencies", Knob.TREBLE, listOf("Off", "Low", "Medium", "High"))
                Pick("Voice", Knob.VOICE, listOf("Off", "Low", "Medium", "High"))
            }, {
                Pick("Compression", Knob.PRESS, listOf("Off", "Low", "High"))
                Pick("Timbre (filter roll-off)", Knob.TIMBRE, Ak7604.TIMBRES)
            })
            EqPage.SPEAKERS -> Columns({
                Ak7604.VOLUMES.forEachIndexed { i, k ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Label(Ak7604.SPEAKERS[i], Modifier.width(scaledDp(92f)), size = 13f)
                        Slider(w[k], k.max, 0, false, Modifier.weight(1f).height(scaledDp(38f)).testTag(k.name)) { turn(k, it) }
                        Label("${w[k]}", Modifier.width(scaledDp(20f)), size = 13f, color = C.Text)
                    }
                }
            }, {
                Setting("Left / right", if (w.point != null) side(eq.balance, "Left", "Right") else "Set per speaker") { Slider(eq.balance, EQ_EDGE, EQ_CENTRE, false, bar.testTag("balance"), a.onBalance) }
                Setting("Front / rear", if (w.point != null) side(eq.fader, "Front", "Rear") else "Set per speaker") { Slider(eq.fader, EQ_EDGE, EQ_CENTRE, false, bar.testTag("fader"), a.onFader) }
                Setting("Reverse the phase of") {
                    val each = Ak7604.SPEAKERS.mapIndexed { i, n -> Triple(n, w.reversed(i)) { turn(Knob.PHASE, w[Knob.PHASE] xor (1 shl Ak7604.PHASE_BITS[i])) } }
                    each.chunked(3).forEach { Segmented(it, full, 34f) }
                }
            })
            EqPage.DELAY -> Columns({
                Ak7604.DELAYS.forEachIndexed { i, k ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Label(Ak7604.SPEAKERS[i], Modifier.width(scaledDp(92f)), size = 13f)
                        Slider(w[k], k.max, 0, false, Modifier.weight(1f).height(scaledDp(38f)).testTag(k.name)) { turn(k, it) }
                        Label("${w[k] / 2}.${w[k] % 2 * 5} ms", Modifier.width(scaledDp(58f)), size = 13f, color = C.Text)
                    }
                }
            }, {
                Setting("Best sound at") {
                    val now = Ak7604.DELAYS.map { w[it] }
                    Ak7604.SEATS.map { (n, d) -> Triple(n, now == d) { a.onTurn(Ak7604.DELAYS.zip(d).toMap()) } }.chunked(3).forEach { Segmented(it, full, 42f) }
                }
                Label("The nearest speakers wait, so the sound of all speakers reaches that seat together. One step is 0.5 ms, about 17 cm.", size = 14f)
            })
        }
    }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(scaledDp(8f)), Alignment.CenterVertically) {
        Segmented(EqPage.entries.map { Triple(it.title, page == it) { page = it } }, Modifier.weight(1f), 36f)
        val reset = when (page) {
            EqPage.BANDS -> null
            EqPage.BASS -> listOf(Knob.BASS, Knob.BASS_HZ, Knob.LOUD, Knob.SUB, Knob.SUB_HZ, Knob.CUT, Knob.CUT_C)
            EqPage.EFFECTS -> listOf(Knob.TREBLE, Knob.VOICE, Knob.PRESS, Knob.TIMBRE)
            EqPage.SPEAKERS -> Ak7604.VOLUMES + Knob.PHASE
            EqPage.DELAY -> Ak7604.DELAYS
        }
        if (reset == null) Button("Flat", a.onFlat) else Button("Reset") { a.onTurn(reset.associateWith { it.rest }) }
        Button("Radio's own", a.onFactory)
    }
}

@Composable
private fun Columns(left: @Composable ColumnScope.() -> kotlin.Unit, right: @Composable ColumnScope.() -> kotlin.Unit) = Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(scaledDp(24f))) {
    for (side in listOf(left, right)) Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween, content = side)
}

private fun side(v: Int, low: String, high: String) = if (v == EQ_CENTRE) "Centre" else "${if (v < EQ_CENTRE) low else high} ${abs(v - EQ_CENTRE)}"

@Composable
private fun Setting(name: String, value: String = "", content: @Composable () -> kotlin.Unit) = Column(verticalArrangement = Arrangement.spacedBy(scaledDp(4f))) {
    Row(Modifier.fillMaxWidth()) { Label(name, Modifier.weight(1f), size = 13f); if (value.isNotEmpty()) Label(value, size = 13f, color = C.Text) }
    content()
}

/** Finger-sized slider over 0..[max], filled from [zero]. Reports each new step while dragging. */
@Composable
private fun Slider(value: Int, max: Int, zero: Int, vertical: Boolean, modifier: Modifier, onChange: (Int) -> kotlin.Unit) {
    val change by rememberUpdatedState(onChange)
    val current by rememberUpdatedState(value)
    Box(modifier.pointerInput(max, vertical) {
        awaitEachGesture {
            val pad = (if (vertical) size.width else size.height) * 0.3f
            var last = -1
            fun at(p: Offset) {
                val len = (if (vertical) size.height else size.width) - 2 * pad
                val f = ((if (vertical) size.height - p.y else p.x) - pad) / len
                val v = (f * max).roundToInt().coerceIn(0, max)
                if (v != last) { val first = last < 0; last = v; if (!first || v != current) change(v) }
            }
            val down = awaitFirstDown(); down.consume(); at(down.position)
            while (true) {
                val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                if (!c.pressed) break
                c.consume(); at(c.position)
            }
        }
    }) {
        Canvas(Modifier.fillMaxSize()) {
            val across = if (vertical) size.width else size.height
            val pad = across * 0.3f
            val len = (if (vertical) size.height else size.width) - 2 * pad
            fun along(v: Int) = pad + len * v / max
            fun point(v: Int) = if (vertical) Offset(size.width / 2, size.height - along(v)) else Offset(along(v), size.height / 2)
            val t = across * 0.11f
            fun bar(from: Int, to: Int, color: androidx.compose.ui.graphics.Color) {
                val p = point(from); val q = point(to)
                val tl = Offset(minOf(p.x, q.x) - if (vertical) t / 2 else 0f, minOf(p.y, q.y) - if (vertical) 0f else t / 2)
                drawRoundRect(color, tl, if (vertical) Size(t, abs(p.y - q.y)) else Size(abs(p.x - q.x), t), CornerRadius(t / 2))
            }
            bar(0, max, C.Track)
            val z = point(zero)
            val tick = across * 0.22f
            drawLine(C.Dim, if (vertical) z.copy(x = z.x - tick) else z.copy(y = z.y - tick), if (vertical) z.copy(x = z.x + tick) else z.copy(y = z.y + tick), t * 0.3f)
            bar(zero, value, C.Red)
            drawCircle(C.Text, across * 0.19f, point(value))
            drawCircle(C.Red, across * 0.09f, point(value))
        }
    }
}
