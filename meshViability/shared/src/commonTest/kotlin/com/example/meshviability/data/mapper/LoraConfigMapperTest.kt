package com.example.meshviability.data.mapper

import com.example.meshviability.domain.link.LinkParameters
import com.example.meshviability.domain.link.ModemPreset
import com.example.meshviability.domain.link.SpreadingFactor
import com.example.meshviability.domain.link.withNodeSettings
import org.meshtastic.proto.Config.LoRaConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LoraConfigMapperTest {

    @Test
    fun presetLongFast() {
        val s = LoRaConfig(
            use_preset = true,
            modem_preset = LoRaConfig.ModemPreset.LONG_FAST,
            tx_power = 20,
            region = LoRaConfig.RegionCode.US,
        ).toLoraSettings()

        assertEquals(ModemPreset.LONG_FAST, s.preset)
        assertEquals(SpreadingFactor.SF11, s.preset!!.spreadingFactor)
        assertEquals(250_000.0, s.preset!!.bandwidthHz)
        assertEquals("LONG_FAST", s.reportedRadio)
        assertEquals(20, s.txPowerDbm)
        assertNull(s.frequencyMhz)
        assertEquals("US", s.region)
    }

    // valores de la documentación oficial y del firmware (MeshRadio.h)
    @Test
    fun presetsTurboUsan500kHz() {
        val longTurbo = LoRaConfig(use_preset = true, modem_preset = LoRaConfig.ModemPreset.LONG_TURBO).toLoraSettings().preset!!
        assertEquals(SpreadingFactor.SF11, longTurbo.spreadingFactor)
        assertEquals(500_000.0, longTurbo.bandwidthHz)
        val shortTurbo = LoRaConfig(use_preset = true, modem_preset = LoRaConfig.ModemPreset.SHORT_TURBO).toLoraSettings().preset!!
        assertEquals(SpreadingFactor.SF7, shortTurbo.spreadingFactor)
        assertEquals(500_000.0, shortTurbo.bandwidthHz)
    }

    @Test
    fun presetQueLaAppNoConoceQuedaSinPreset() {
        val s = LoRaConfig(use_preset = true, modem_preset = LoRaConfig.ModemPreset.NARROW_FAST).toLoraSettings()
        assertNull(s.preset)
        assertEquals("NARROW_FAST", s.reportedRadio)
    }

    @Test
    fun configuracionManualQueCoincideConUnPreset() {
        val s = LoRaConfig(use_preset = false, spread_factor = 10, bandwidth = 250).toLoraSettings()
        assertEquals(ModemPreset.MEDIUM_SLOW, s.preset)
        assertEquals("manual: SF10, 250 kHz", s.reportedRadio)
    }

    @Test
    fun configuracionManualSinPresetEquivalente() {
        val s = LoRaConfig(use_preset = false, spread_factor = 12, bandwidth = 31).toLoraSettings()
        assertNull(s.preset)
        assertEquals("manual: SF12, 31,25 kHz", s.reportedRadio)
    }

    @Test
    fun potenciaCeroEsLaMaximaLegalYNoSeConoce() {
        assertNull(LoRaConfig(use_preset = true, tx_power = 0).toLoraSettings().txPowerDbm)
    }

    @Test
    fun frecuenciaSoloSiEstaFijadaAMano() {
        val s = LoRaConfig(use_preset = true, override_frequency = 915.5f).toLoraSettings()
        assertEquals(915.5, s.frequencyMhz)
    }

    @Test
    fun loQueElNodoNoInformaSeConservaDeLaUi() {
        val ui = LinkParameters(txPowerDbm = 18.0, frequencyMhz = 916.0)
        val s = LoRaConfig(
            use_preset = true,
            modem_preset = LoRaConfig.ModemPreset.MEDIUM_FAST,
            tx_power = 0,
        ).toLoraSettings()

        val p = ui.withNodeSettings(s)
        assertEquals(18.0, p.txPowerDbm)
        assertEquals(916.0, p.frequencyMhz)
        assertEquals(ModemPreset.MEDIUM_FAST, p.preset)
        assertEquals(SpreadingFactor.SF9, p.spreadingFactor)
        assertEquals(250_000.0, p.bandwidthHz)
    }

    @Test
    fun conUnPresetDesconocidoSeConservaElElegido() {
        val ui = LinkParameters(preset = ModemPreset.SHORT_FAST)
        val s = LoRaConfig(use_preset = true, modem_preset = LoRaConfig.ModemPreset.TINY_FAST).toLoraSettings()
        assertEquals(ModemPreset.SHORT_FAST, ui.withNodeSettings(s).preset)
    }
}
