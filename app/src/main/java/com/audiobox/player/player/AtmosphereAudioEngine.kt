package com.audiobox.player.player

import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.audiofx.EnvironmentalReverb
import android.media.audiofx.PresetReverb
import android.os.Build
import android.util.Log
import androidx.media3.common.AuxEffectInfo
import androidx.media3.exoplayer.ExoPlayer
import com.audiobox.player.data.AtmospherePreset

/** Owns effects for one player session. All OEM effect calls are best effort. */
@androidx.media3.common.util.UnstableApi
class AtmosphereAudioEngine(private val player: ExoPlayer? = null) {
    private var sessionId = 0
    private var preset = AtmospherePreset.OFF
    private var effect: AudioEffect? = null

    fun setSession(id: Int) {
        if (id == sessionId) return
        releaseEffect()
        sessionId = id
        Log.d(TAG, "audioSessionId=$id")
        attach()
    }

    fun setPreset(value: AtmospherePreset) {
        if (preset == value) return
        releaseEffect()
        preset = value
        attach()
    }

    private fun attach() {
        if (sessionId <= 0 || preset == AtmospherePreset.OFF) return
        when (preset) {
            AtmospherePreset.CONCERT_HALL, AtmospherePreset.INTIMATE_STUDIO -> {
                val hall = preset == AtmospherePreset.CONCERT_HALL
                // Android reverbs are auxiliary effects on the output mix.
                val installed = player != null && install("EnvironmentalReverb", { EnvironmentalReverb(0, 0) }) { reverb ->
                    reverb.decayTime = if (hall) 3200 else 950
                    reverb.decayHFRatio = 800
                    reverb.reverbLevel = if (hall) (-450).toShort() else (-850).toShort()
                    reverb.diffusion = 1000
                    reverb.density = 1000
                }
                if (!installed && player != null) install("PresetReverb", { PresetReverb(0, 0) }) { reverb ->
                    reverb.preset = if (hall) PresetReverb.PRESET_LARGEHALL else PresetReverb.PRESET_MEDIUMROOM
                }
            }
            AtmospherePreset.TUBE_AMP -> {
                val installed = if (Build.VERSION.SDK_INT >= 28) installDynamics() else false
                if (!installed) install("Equalizer", { Equalizer(0, sessionId) }) { eq ->
                    val range = eq.bandLevelRange
                    for (i in 0 until eq.numberOfBands.toInt()) {
                        val band = i.toShort()
                        val hz = eq.getCenterFreq(band) / 1000
                        val gain = when {
                            hz in 120..350 -> 400
                            hz in 351..700 -> 150
                            hz >= 8000 -> -400
                            hz >= 4000 -> -150
                            else -> 0
                        }
                        eq.setBandLevel(band, gain.coerceIn(range[0].toInt(), range[1].toInt()).toShort())
                    }
                }
            }
            AtmospherePreset.OFF -> Unit
        }
    }

    @androidx.annotation.RequiresApi(28)
    private fun installDynamics(): Boolean = install("DynamicsProcessing", {
        val config = DynamicsProcessing.Config.Builder(
            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2,
            true, 3, true, 1, false, 0, true
        ).build()
        DynamicsProcessing(0, sessionId, config)
    }) { dp ->
        val frequencies = floatArrayOf(200f, 2000f, 16000f)
        val gains = floatArrayOf(4f, -0.5f, -4f)
        for (i in frequencies.indices) {
            dp.setPreEqBandAllChannelsTo(i, DynamicsProcessing.EqBand(true, frequencies[i], gains[i]))
        }
        val mbc = dp.getMbcBandByChannelIndex(0, 0)
        mbc.threshold = -16f
        mbc.ratio = 1.5f
        mbc.kneeWidth = 4f
        mbc.preGain = 0f
        mbc.postGain = 0f
        dp.setMbcBandAllChannelsTo(0, mbc)
    }

    private fun <T : AudioEffect> install(name: String, create: () -> T, configure: (T) -> Unit): Boolean {
        var candidate: T? = null
        return try {
            candidate = create()
            configure(candidate)
            val status = candidate.setEnabled(true)
            Log.d(TAG, "${candidate.javaClass.simpleName} enabled=${status == AudioEffect.SUCCESS} status=$status")
            if (status != AudioEffect.SUCCESS) {
                runCatching { candidate.release() }
                false
            } else {
                if (candidate is EnvironmentalReverb || candidate is PresetReverb) {
                    player?.setAuxEffectInfo(AuxEffectInfo(candidate.id, 1f))
                }
                effect = candidate
                Log.d(TAG, "Attached ${candidate.javaClass.simpleName} for session=$sessionId")
                true
            }
        } catch (error: Exception) {
            Log.w(TAG, "$name failed: ${error.message}")
            candidate?.let { runCatching { it.release() } }
            false
        }
    }

    private fun releaseEffect() {
        val old = effect ?: return
        effect = null
        if (old is EnvironmentalReverb || old is PresetReverb) {
            runCatching { player?.setAuxEffectInfo(AuxEffectInfo(0, 0f)) }
        }
        runCatching { old.setEnabled(false) }
        runCatching { old.release() }
    }

    fun release() {
        releaseEffect()
        sessionId = 0
    }

    private companion object {
        const val TAG = "AtmosphereAudio"
    }
}
