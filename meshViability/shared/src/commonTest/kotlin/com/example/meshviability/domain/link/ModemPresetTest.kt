package com.example.meshviability.domain.link

import kotlin.test.Test
import kotlin.test.assertEquals

class ModemPresetTest {

    private fun assertParametros(p: ModemPreset, sf: SpreadingFactor, bandwidthHz: Double, codingRate: String) {
        assertEquals(sf, p.spreadingFactor, "SF de ${p.name}")
        assertEquals(bandwidthHz, p.bandwidthHz, "ancho de banda de ${p.name}")
        assertEquals(codingRate, p.codingRate, "tasa de código de ${p.name}")
    }

    // valores de la documentación oficial de Meshtastic (radio-settings), verificados dos veces
    @Test
    fun presetsNuevosTienenLosParametrosDeLaDocumentacion() {
        assertParametros(ModemPreset.MEDIUM_TURBO, SpreadingFactor.SF9, 500_000.0, "4/5")
        assertParametros(ModemPreset.LITE_FAST, SpreadingFactor.SF9, 125_000.0, "4/5")
        assertParametros(ModemPreset.LITE_SLOW, SpreadingFactor.SF10, 125_000.0, "4/5")
        assertParametros(ModemPreset.NARROW_FAST, SpreadingFactor.SF7, 62_500.0, "4/6")
        assertParametros(ModemPreset.NARROW_SLOW, SpreadingFactor.SF8, 62_500.0, "4/6")
    }

    // si dos presets compartieran SF y ancho de banda, la radio no se podría deducir del nodo
    @Test
    fun cadaParSfYAnchoDeBandaIdentificaUnSoloPreset() {
        for (p in ModemPreset.entries) {
            assertEquals(p, ModemPreset.matching(p.spreadingFactor, p.bandwidthHz), "matching de ${p.name}")
        }
    }

    // N = −126,0 dBm (62,5 kHz, 17 °C) + NF 6 dB + SNR mínimo de SF7 (−7,5 dB)
    @Test
    fun narrowFastSensibilidadSegunLaFormula() {
        assertEquals(-127.5, ModemPreset.NARROW_FAST.sensitivityDbm(), 0.05)
        assertEquals(ThermalNoise.powerDbm(62_500.0) + 6.0 - 7.5, ModemPreset.NARROW_FAST.sensitivityDbm(), 1e-9)
    }

    @Test
    fun mediumTurboSensibilidadSegunLaFormula() {
        // N(500 kHz) ≈ −117,0 dBm + 6 dB + SNR mínimo de SF9 (−12,5 dB) = −123,5 dBm
        assertEquals(-123.5, ModemPreset.MEDIUM_TURBO.sensitivityDbm(), 0.05)
    }
}
