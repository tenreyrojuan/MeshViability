package com.example.meshviability.domain.link

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RadioRegionTest {

    // tx_power 0 es "máxima de la región" en el firmware; el chip SX1262 no pasa de 22 dBm
    @Test
    fun txPowerCeroUsaLaMaximaDeLaRegionRecortadaAlChip() {
        assertEquals(TxPowerEstimate(22, estimated = true), estimateTxPower(RadioRegion.US, 0)) // 30 -> 22
        assertEquals(TxPowerEstimate(22, estimated = true), estimateTxPower(RadioRegion.EU_868, 0)) // 27 -> 22
        assertEquals(TxPowerEstimate(19, estimated = true), estimateTxPower(RadioRegion.CN, 0))
        assertEquals(TxPowerEstimate(13, estimated = true), estimateTxPower(RadioRegion.JP, 0))
    }

    @Test
    fun txPowerExplicitaSeRespetaSiEntraEnLaRegionYEnElChip() {
        assertEquals(TxPowerEstimate(10, estimated = false), estimateTxPower(RadioRegion.US, 10))
        assertEquals(TxPowerEstimate(22, estimated = true), estimateTxPower(RadioRegion.EU_868, 27))
        assertEquals(TxPowerEstimate(19, estimated = true), estimateTxPower(RadioRegion.CN, 20))
    }

    @Test
    fun txPowerCeroSinRegionConocidaNoSeEstima() {
        assertNull(estimateTxPower(null, 0))
    }

    @Test
    fun txPowerExplicitaSinRegionConocidaSoloSeRecortaAlChip() {
        assertEquals(TxPowerEstimate(22, estimated = true), estimateTxPower(null, 27))
        assertEquals(TxPowerEstimate(10, estimated = false), estimateTxPower(null, 10))
    }

    @Test
    fun txPowerNegativaNoSeEstima() {
        assertNull(estimateTxPower(RadioRegion.US, -1))
    }

    @Test
    fun overrideDeFrecuenciaEsExactoYSumaElOffset() {
        assertEquals(FrequencyEstimate(915.5, estimated = false), estimateFrequency(null, null, 0, 915.5))
        assertEquals(FrequencyEstimate(915.75, estimated = false), estimateFrequency(null, null, 0, 915.5, 0.25))
    }

    // sin canal fijo el firmware usa el hash del nombre del canal: el centro de la banda es la estimación
    @Test
    fun sinCanalFijoLaFrecuenciaEsElCentroDeLaBanda() {
        assertEquals(FrequencyEstimate(490.0, estimated = true), estimateFrequency(RadioRegion.CN, 250_000.0, 0, null))
        assertEquals(FrequencyEstimate(915.0, estimated = true), estimateFrequency(RadioRegion.US, 250_000.0, 0, null))
    }

    // US, Long Fast: 26 MHz / 0,25 MHz = 104 canales; el canal 1 es el primero (902 + 0,125)
    @Test
    fun conCanalFijoLaFrecuenciaEsExactaYSigueLaFormula() {
        val primero = estimateFrequency(RadioRegion.US, 250_000.0, 1, null)!!
        assertEquals(902.125, primero.mhz, 1e-9)
        assertFalse(primero.estimated)

        // el canal 2 avanza un ancho de banda: 902 + 0,125 + 0,25
        assertEquals(902.375, estimateFrequency(RadioRegion.US, 250_000.0, 2, null)!!.mhz, 1e-9)
        // 105 da la vuelta: (105 - 1) % 104 = 0
        assertEquals(902.125, estimateFrequency(RadioRegion.US, 250_000.0, 105, null)!!.mhz, 1e-9)
    }

    @Test
    fun conCanalFijoSinAnchoDeBandaNoSeCalcula() {
        assertNull(estimateFrequency(RadioRegion.US, null, 1, null))
    }

    // EU 868 tiene 250 kHz de banda: con 500 kHz no entra ningún canal, con 250 kHz hay uno solo
    @Test
    fun bandaMasAngostaQueElAnchoNoSeCalcula() {
        assertNull(estimateFrequency(RadioRegion.EU_868, 500_000.0, 1, null))
        assertEquals(869.525, estimateFrequency(RadioRegion.EU_868, 250_000.0, 1, null)!!.mhz, 1e-9)
    }

    @Test
    fun regionSinFrecuenciaEstimableNoSeEstima() {
        assertNull(estimateFrequency(RadioRegion.MY_919, 250_000.0, 0, null))
        assertNull(estimateFrequency(null, 250_000.0, 1, null))
    }

    @Test
    fun todasLasBandasTienenSpanPositivo() {
        for (region in RadioRegion.entries) {
            assertTrue(region.freqEndMhz > region.freqStartMhz, "banda de ${region.name}")
        }
    }
}
