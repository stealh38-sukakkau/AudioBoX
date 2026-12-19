package com.audiobox.player.model

import org.junit.Assert.assertEquals
import org.junit.Test

class AudioCapsuleFormatterTest {
    @Test fun lossyFormatsShowOnlyBitrate() {
        for ((mime, label) in listOf("audio/opus" to "Opus", "audio/mp4a-latm" to "AAC", "audio/mpeg" to "MP3")) {
            val codec = AudioCapsuleFormatter.codecLabel(mime, null)
            assertEquals(label, codec)
            assertEquals("$label • 160 kbps", AudioCapsuleFormatter.format(AudioStreamInfo(codec, 96000, "24-bit", 2, 160)))
            assertEquals(label, AudioCapsuleFormatter.format(AudioStreamInfo(codecName = codec)))
        }
    }

    @Test fun losslessFormatsShowDepthAndRate() {
        for ((mime, label) in listOf("audio/flac" to "FLAC", "audio/alac" to "ALAC")) {
            val codec = AudioCapsuleFormatter.codecLabel(mime, null)
            assertEquals(label, codec)
            assertEquals("$label • 24-bit / 96 kHz", AudioCapsuleFormatter.format(AudioStreamInfo(codec, 96000, "24-bit", 2, 900)))
        }
    }

    @Test fun unknownMimeDoesNotInventCodec() {
        assertEquals("Audio", AudioCapsuleFormatter.codecLabel("audio/unrecognized", null))
        assertEquals("Dolby Atmos", AudioCapsuleFormatter.codecLabel("audio/eac3-joc", null))
    }
}
