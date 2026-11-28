package com.aurora.player.playback

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.os.Build
import com.aurora.player.data.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

/**
 * Equalizer (one saved curve per output device — switches automatically when you plug in or connect
 * Bluetooth headphones) and loudness levelling, attached to the player's audio session.
 */
object AudioFx {
    data class EqInfo(val centerHz: List<Int>, val minMb: Int, val maxMb: Int)

    private val _info = MutableStateFlow<EqInfo?>(null)
    val info: StateFlow<EqInfo?> = _info.asStateFlow()

    private val _device = MutableStateFlow("Phone speaker")
    /** Name of the current output device; equalizer curves are saved per device. */
    val device: StateFlow<String> = _device.asStateFlow()

    private val _levels = MutableStateFlow<List<Int>>(emptyList())
    val levels: StateFlow<List<Int>> = _levels.asStateFlow()

    private var eq: Equalizer? = null
    private var dyn: DynamicsProcessing? = null

    /** Preset shapes from -1..1, sampled across however many bands the device has. */
    val presets: Map<String, List<Float>> = linkedMapOf(
        "Flat" to listOf(0f, 0f, 0f, 0f, 0f),
        "Bass" to listOf(0.8f, 0.5f, 0f, 0f, 0.05f),
        "Warm" to listOf(0.45f, 0.25f, 0f, -0.1f, -0.2f),
        "Vocal" to listOf(-0.3f, 0f, 0.5f, 0.35f, 0f),
        "Bright" to listOf(-0.1f, 0f, 0.1f, 0.4f, 0.7f),
        "Loud" to listOf(0.6f, 0.2f, -0.1f, 0.25f, 0.55f),
        "Night" to listOf(-0.4f, -0.1f, 0.2f, 0.1f, -0.3f),
    )

    fun attach(sessionId: Int) {
        release()
        if (sessionId <= 0) return
        runCatching {
            val e = Equalizer(0, sessionId)
            val range = e.bandLevelRange
            _info.value = EqInfo(
                centerHz = (0 until e.numberOfBands).map { e.getCenterFreq(it.toShort()) / 1000 },
                minMb = range[0].toInt(), maxMb = range[1].toInt(),
            )
            eq = e
        }
        if (Build.VERSION.SDK_INT >= 28) runCatching {
            val config = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2,
                false, 0, true, 1, false, 0, true,
            ).build()
            val d = DynamicsProcessing(0, sessionId, config)
            for (ch in 0..1) {
                // gentle wide-band compressor + make-up gain + limiter = even loudness between songs
                d.setMbcBandByChannelIndex(ch, 0, DynamicsProcessing.MbcBand(true, 20_000f, 15f, 250f, 3f, -28f, 8f, -90f, 1f, 0f, 9f))
                d.setLimiterByChannelIndex(ch, DynamicsProcessing.Limiter(true, true, 0, 1f, 60f, 10f, -1.5f, 0f))
            }
            dyn = d
        }
        loadLevelsForDevice()
        applyEnabled()
    }

    fun release() {
        runCatching { eq?.release() }
        runCatching { dyn?.release() }
        eq = null; dyn = null
    }

    fun applyEnabled() {
        runCatching { eq?.enabled = Settings.eqEnabled.value }
        runCatching { dyn?.enabled = Settings.leveling.value }
    }

    fun detectDevice(context: Context) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val outs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val bt = outs.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                (Build.VERSION.SDK_INT >= 31 && (it.type == AudioDeviceInfo.TYPE_BLE_HEADSET || it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER))
        }
        val wired = outs.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET || it.type == AudioDeviceInfo.TYPE_USB_DEVICE
        }
        val name = when {
            bt != null -> bt.productName?.toString()?.ifBlank { null } ?: "Bluetooth"
            wired != null -> if (wired.type == AudioDeviceInfo.TYPE_USB_DEVICE || wired.type == AudioDeviceInfo.TYPE_USB_HEADSET)
                (wired.productName?.toString()?.ifBlank { null } ?: "USB audio") else "Wired headphones"
            else -> "Phone speaker"
        }
        if (name != _device.value) {
            _device.value = name
            loadLevelsForDevice()
        }
    }

    private fun key() = "eq_" + _device.value.lowercase().replace(Regex("[^a-z0-9]"), "_")

    private fun loadLevelsForDevice() {
        val n = _info.value?.centerHz?.size ?: return
        val saved = Settings.raw.getString(key(), null)?.split(',')?.mapNotNull { it.toIntOrNull() }
        val levels = if (saved != null && saved.size == n) saved else List(n) { 0 }
        _levels.value = levels
        levels.forEachIndexed { i, mb -> runCatching { eq?.setBandLevel(i.toShort(), mb.toShort()) } }
    }

    fun setLevel(band: Int, mb: Int) {
        val l = _levels.value.toMutableList()
        if (band !in l.indices) return
        l[band] = mb
        setAll(l)
    }

    fun setAll(levels: List<Int>) {
        _levels.value = levels
        levels.forEachIndexed { i, mb -> runCatching { eq?.setBandLevel(i.toShort(), mb.toShort()) } }
        Settings.raw.edit().putString(key(), levels.joinToString(",")).apply()
    }

    fun applyPreset(name: String) {
        val info = _info.value ?: return
        val shape = presets[name] ?: return
        val n = info.centerHz.size
        val levels = List(n) { i ->
            val x = if (n == 1) 0f else i * (shape.size - 1f) / (n - 1f)
            val lo = x.toInt().coerceAtMost(shape.size - 1)
            val hi = (lo + 1).coerceAtMost(shape.size - 1)
            val v = shape[lo] + (shape[hi] - shape[lo]) * (x - lo)
            (v * (if (v >= 0) info.maxMb else -info.minMb)).roundToInt()
        }
        setAll(levels)
    }
}
