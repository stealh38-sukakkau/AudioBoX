package com.audiobox.player.data

import org.junit.Assert.assertEquals
import org.junit.Test

class AtmospherePresetTest {
    @Test fun storedNamesRoundTripAndUnknownValuesBypassEffects() {
        AtmospherePreset.entries.forEach { assertEquals(it, AtmospherePreset.fromStored(it.name)) }
        assertEquals(AtmospherePreset.OFF, AtmospherePreset.fromStored(null))
        assertEquals(AtmospherePreset.OFF, AtmospherePreset.fromStored("unknown"))
    }
}
