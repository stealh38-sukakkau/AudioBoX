package com.audiobox.player.model

data class AudioStreamInfo(
    val codecName: String = "Audio",
    val sampleRate: Int = 0,
    val bitDepth: String = "",
    val channelCount: Int = 0,
    val bitrateKbps: Int = 0,
    val mimeType: String = ""
) {
    val isHiRes: Boolean
        get() = sampleRate >= 88200 || bitDepth.contains("24") || bitDepth.contains("32")

    fun formattedSummary(): String {
        val srText = if (sampleRate > 0) "${sampleRate / 1000.0} kHz".replace(".0", "") else "Standard Rate"
        val chText = if (channelCount == 1) "Mono" else "Stereo"
        return "$codecName • $srText / $bitDepth • $chText"
    }
}

/** Labels are based only on reported format information. */
object AudioCapsuleFormatter {
    fun codecLabel(mime: String?, codecs: String?): String {
        val type = mime.orEmpty().lowercase(java.util.Locale.ROOT)
        val codec = codecs.orEmpty().lowercase(java.util.Locale.ROOT)
        return when {
            type == "audio/eac3-joc" || "ec-3" in codec && "joc" in codec -> "Dolby Atmos"
            type == "audio/eac3" || "ec-3" in codec -> "E-AC-3"
            type == "audio/opus" || "opus" in codec -> "Opus"
            type == "audio/mp4a-latm" || "mp4a" in codec || "aac" in codec -> "AAC"
            type == "audio/mpeg" -> "MP3"
            type == "audio/flac" || "flac" in codec -> "FLAC"
            type == "audio/alac" || "alac" in codec -> "ALAC"
            type == "audio/vorbis" || "vorbis" in codec -> "Vorbis"
            type == "audio/wav" || type == "audio/x-wav" -> "WAV"
            type == "audio/raw" -> "PCM"
            else -> "Audio"
        }
    }

    fun format(info: AudioStreamInfo): String {
        val codec = info.codecName.takeUnless { it.isBlank() || it.equals("Unknown", true) } ?: "Audio"
        if (codec !in setOf("FLAC", "ALAC", "WAV", "PCM")) {
            return if (info.bitrateKbps > 0) "$codec • ${info.bitrateKbps} kbps" else codec
        }
        val depth = info.bitDepth.takeIf(String::isNotBlank)
        val rate = info.sampleRate.takeIf { it > 0 }?.let {
            java.math.BigDecimal(it).divide(java.math.BigDecimal(1000)).stripTrailingZeros().toPlainString() + " kHz"
        }
        val details = listOfNotNull(depth, rate).joinToString(" / ")
        return if (details.isEmpty()) codec else "$codec • $details"
    }
}
