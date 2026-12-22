package za.lc79.dash.audio

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** [level] is 0..[MAX_VOLUME], null until known. */
data class VolumeUi(val level: Int? = null, val muted: Boolean = false)

/**
 * The radio's master volume. This unit sets it in its own amplifier controller, not in Android, through the vendor class
 * android.tw.john.TWUtil (as its command service com.tw.service.xt does): 515,1,v sets 0..30, 515,255 asks, and message 515
 * reports it (top bit = muted). On a radio without that class Android's music volume is used, scaled to the same range.
 */
class RadioVolume(private val app: Context, private val config: () -> AutoVolumeConfig, private val speed: () -> Int?, private val inCall: () -> Boolean) {
    private val _ui = MutableStateFlow(VolumeUi())
    val ui: StateFlow<VolumeUi> = _ui.asStateFlow()
    private val audio get() = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val main by lazy { Handler(Looper.getMainLooper(), Handler.Callback { onMessage(it.what, it.arg1); true }) }
    private var util: Any? = null
    private var w2: java.lang.reflect.Method? = null
    private var w3: java.lang.reflect.Method? = null
    @Volatile private var vendor: Boolean? = null
    private var retryAt = 0L
    private val auto = AutoVolume()

    @Synchronized
    private fun open(): Boolean {
        vendor?.let { return it }
        if (SystemClock.elapsedRealtime() < retryAt) return false
        vendor = try {
            val int = Int::class.javaPrimitiveType
            val cls = Class.forName("android.tw.john.TWUtil")
            val u = cls.getConstructor().newInstance()
            if (cls.getMethod("open", ShortArray::class.java).invoke(u, shortArrayOf(515)) != 0) {
                retryAt = SystemClock.elapsedRealtime() + 15_000                  // the service may still be starting after power-up
                null
            } else {
                w2 = cls.getMethod("write", int, int); w3 = cls.getMethod("write", int, int, int)
                cls.getMethod("start").invoke(u)
                cls.getMethod("addHandler", String::class.java, Handler::class.java).invoke(u, "CruiserDashVolume", main)
                util = u
                true
            }
        } catch (_: Throwable) { false }
        return vendor == true
    }

    internal fun onMessage(what: Int, a1: Int) {
        if (what == 515) _ui.value = VolumeUi((a1 and Int.MAX_VALUE).coerceIn(0, MAX_VOLUME), a1 < 0)
    }

    fun refresh() {
        if (open()) { try { w2?.invoke(util, 515, 255) } catch (_: Throwable) { }; return }
        if (vendor == null) return                                             // still starting: do not touch Android's volume meanwhile
        val a = audio ?: return
        val max = a.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val level = (a.getStreamVolume(AudioManager.STREAM_MUSIC) * MAX_VOLUME / max.toFloat()).roundToInt()
        // Android has fewer steps than this scale: keep the finer number while it still rounds to the same Android step.
        val cur = _ui.value.level
        if (cur == null || (cur * max / MAX_VOLUME.toFloat()).roundToInt() != a.getStreamVolume(AudioManager.STREAM_MUSIC)) _ui.value = VolumeUi(level)
    }

    fun set(v: Int) {
        val level = v.coerceIn(0, MAX_VOLUME)
        if (open()) { try { w3?.invoke(util, 515, 1, level) } catch (_: Throwable) { } }
        else if (vendor == null) return
        else try { audio?.let { it.setStreamVolume(AudioManager.STREAM_MUSIC, (level * it.getStreamMaxVolume(AudioManager.STREAM_MUSIC) / MAX_VOLUME.toFloat()).roundToInt(), 0) } } catch (_: Exception) { }
        _ui.value = VolumeUi(level)
    }

    fun step(up: Boolean) { val v = _ui.value.level; if (v == null) refresh() else set(v + if (up) 1 else -1) }

    suspend fun run() {
        var tick = 0
        while (true) {
            if (tick++ % 10 == 0 || vendor != true) refresh()
            val u = _ui.value
            auto.decide(SystemClock.elapsedRealtime(), config(), speed(), u.level, u.muted || inCall())?.let(::set)
            delay(500)
        }
    }
}
