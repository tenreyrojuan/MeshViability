package com.example.meshviability.data.repository

import com.example.meshviability.domain.entities.LoraSettings
import com.example.meshviability.domain.link.ModemPreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LinkSettingsRepositoryTest {

    private fun nodoCon(preset: ModemPreset?, reported: String) =
        LoraSettings(preset = preset, reportedRadio = reported, txPowerDbm = null, frequencyMhz = null, region = "US")

    // con un nodo que informa una radio que la app no conoce, no se puede elegir otro preset
    @Test
    fun conRadioDesconocidaDelNodoNoSePuedeElegirPreset() = runTest {
        val node = MutableStateFlow<LoraSettings?>(nodoCon(preset = null, reported = "TINY_FAST"))
        val settings = LinkSettingsRepository(node, backgroundScope)
        runCurrent()

        assertTrue(settings.presetLocked)
        assertFalse(settings.setPreset(ModemPreset.SHORT_FAST))
        assertEquals(ModemPreset.DEFAULT, settings.parameters.value.preset)
    }

    @Test
    fun sinNodoElPresetSeEligeLibremente() = runTest {
        val node = MutableStateFlow<LoraSettings?>(null)
        val settings = LinkSettingsRepository(node, backgroundScope)
        runCurrent()

        assertFalse(settings.presetLocked)
        assertTrue(settings.setPreset(ModemPreset.NARROW_SLOW))
        assertEquals(ModemPreset.NARROW_SLOW, settings.parameters.value.preset)
    }
}
