package com.example.meshviability.data.mapper

import com.example.meshviability.domain.link.LinkParameters
import com.example.meshviability.domain.link.ModemPreset
import com.example.meshviability.domain.link.SpreadingFactor
import com.example.meshviability.domain.link.withNodeSettings
import org.meshtastic.proto.Config.LoRaConfig
import org.meshtastic.proto.Config.LoRaConfig.RegionCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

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
        assertFalse(s.txPowerEstimated)
        // sin override ni canal fijo: centro de la banda US (902-928), estimado
        assertEquals(915.0, s.frequencyMhz)
        assertTrue(s.frequencyEstimated)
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

    // los de la documentación oficial se mapean por nombre, igual que los de Long/Medium/Short
    @Test
    fun presetsDeLaDocumentacionSeMapeanPorNombre() {
        val casos = mapOf(
            LoRaConfig.ModemPreset.MEDIUM_TURBO to ModemPreset.MEDIUM_TURBO,
            LoRaConfig.ModemPreset.LITE_FAST to ModemPreset.LITE_FAST,
            LoRaConfig.ModemPreset.LITE_SLOW to ModemPreset.LITE_SLOW,
            LoRaConfig.ModemPreset.NARROW_FAST to ModemPreset.NARROW_FAST,
            LoRaConfig.ModemPreset.NARROW_SLOW to ModemPreset.NARROW_SLOW,
        )
        for ((wire, app) in casos) {
            val s = LoRaConfig(use_preset = true, modem_preset = wire).toLoraSettings()
            assertEquals(app, s.preset, "preset ${wire.name}")
            assertEquals(wire.name, s.reportedRadio)
        }
    }

    // TINY no está en la app (su ancho de banda no está confirmado): queda sin preset
    @Test
    fun presetQueLaAppNoConoceQuedaSinPreset() {
        val s = LoRaConfig(use_preset = true, modem_preset = LoRaConfig.ModemPreset.TINY_FAST).toLoraSettings()
        assertNull(s.preset)
        assertEquals("TINY_FAST", s.reportedRadio)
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

    // sin región conocida no hay tabla de potencia: tx 0 queda null y se conserva lo de la UI
    @Test
    fun potenciaCeroSinRegionConocidaNoSeEstima() {
        val s = LoRaConfig(use_preset = true, tx_power = 0).toLoraSettings()
        assertNull(s.txPowerDbm)
        assertFalse(s.txPowerEstimated)
    }

    @Test
    fun potenciaCeroEnUsEsLaMaximaRecortadaAlChip() {
        val s = LoRaConfig(use_preset = true, tx_power = 0, region = RegionCode.US).toLoraSettings()
        assertEquals(22, s.txPowerDbm)
        assertTrue(s.txPowerEstimated)
    }

    @Test
    fun potenciaExplicitaEnUsSeRespeta() {
        val s = LoRaConfig(use_preset = true, tx_power = 10, region = RegionCode.US).toLoraSettings()
        assertEquals(10, s.txPowerDbm)
        assertFalse(s.txPowerEstimated)
    }

    @Test
    fun loraTwentyFourNoSeEstimaNiPotenciaNiFrecuencia() {
        val s = LoRaConfig(use_preset = true, tx_power = 0, region = RegionCode.LORA_24).toLoraSettings()
        assertNull(s.txPowerDbm)
        assertNull(s.frequencyMhz)
    }

    @Test
    fun frecuenciaSoloSiEstaFijadaAMano() {
        val s = LoRaConfig(use_preset = true, override_frequency = 915.5f).toLoraSettings()
        assertEquals(915.5, s.frequencyMhz)
        assertFalse(s.frequencyEstimated)
    }

    @Test
    fun overrideConFrequencyOffsetSumaElOffset() {
        val s = LoRaConfig(use_preset = true, override_frequency = 915.5f, frequency_offset = 0.25f).toLoraSettings()
        assertEquals(915.75, s.frequencyMhz!!, 1e-6)
        assertFalse(s.frequencyEstimated)
    }

    @Test
    fun frecuenciaSinOverrideEnChinaEsElCentroDeLaBanda() {
        val s = LoRaConfig(use_preset = true, modem_preset = LoRaConfig.ModemPreset.LONG_FAST, region = RegionCode.CN).toLoraSettings()
        assertEquals(490.0, s.frequencyMhz)
        assertTrue(s.frequencyEstimated)
    }

    // Long Fast en US: 26 MHz / 0,25 MHz = 104 canales; el canal 1 da 902,125 MHz
    @Test
    fun canalFijoConPresetCalculaLaFrecuenciaExacta() {
        val s = LoRaConfig(
            use_preset = true,
            modem_preset = LoRaConfig.ModemPreset.LONG_FAST,
            region = RegionCode.US,
            channel_num = 1,
        ).toLoraSettings()
        assertEquals(902.125, s.frequencyMhz!!, 1e-9)
        assertFalse(s.frequencyEstimated)
    }

    @Test
    fun canalFijoConPresetDesconocidoNoSeCalcula() {
        val s = LoRaConfig(
            use_preset = true,
            modem_preset = LoRaConfig.ModemPreset.TINY_FAST,
            region = RegionCode.US,
            channel_num = 1,
        ).toLoraSettings()
        assertNull(s.frequencyMhz)
    }

    // manual: SF11 y 250 kHz, mismo cálculo que el preset Long Fast
    @Test
    fun canalFijoManualUsaElAnchoDeBandaManual() {
        val s = LoRaConfig(
            use_preset = false,
            spread_factor = 11,
            bandwidth = 250,
            region = RegionCode.US,
            channel_num = 1,
        ).toLoraSettings()
        assertEquals(902.125, s.frequencyMhz!!, 1e-9)
    }

    @Test
    fun nodoEnChinaConTx0AplicaLoEstimadoAlParametroDeUi() {
        val s = LoRaConfig(
            use_preset = true,
            modem_preset = LoRaConfig.ModemPreset.LONG_FAST,
            tx_power = 0,
            region = RegionCode.CN,
        ).toLoraSettings()
        val p = LinkParameters().withNodeSettings(s)
        assertEquals(19.0, p.txPowerDbm)
        assertEquals(490.0, p.frequencyMhz)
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
