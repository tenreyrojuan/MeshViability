package com.example.meshviability.domain.link

import com.example.meshviability.domain.entities.LinkQuality
import com.example.meshviability.domain.entities.Message
import com.example.meshviability.domain.entities.MessageStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LinkMeasurementTest {

    private fun medicion(hops: Int?, viaMqtt: Boolean = false) =
        LinkQuality(rssiDbm = -95f, snrDb = 4f, hops = hops, viaMqtt = viaMqtt)

    private fun recibido(from: Int) = Message(
        id = 1, fromNodeId = from, toNodeId = 0x1234, timeStampMs = 0, content = "hola",
        status = MessageStatus.DELIVERED, signalQuality = medicion(hops = 0),
    )

    @Test
    fun directoEsValido() {
        assertEquals(MeasurementValidity.VALID, medicion(hops = 0).validity())
    }

    @Test
    fun retransmitidoNoEsValido() {
        assertEquals(MeasurementValidity.RELAYED, medicion(hops = 1).validity())
    }

    @Test
    fun saltosDesconocidosNoSonValidosSalvoQueSeAcepten() {
        assertEquals(MeasurementValidity.UNKNOWN_HOPS, medicion(hops = null).validity())
        assertEquals(MeasurementValidity.VALID, medicion(hops = null).validity(acceptUnknownHops = true))
    }

    @Test
    fun porMqttNoEsValido() {
        assertEquals(MeasurementValidity.VIA_MQTT, medicion(hops = 0, viaMqtt = true).validity())
    }

    // a 1 km se espera −71,7 dBm; medir −95 dBm son 23,3 dB de pérdida extra
    @Test
    fun comparacionConLaPrediccion() {
        val e = medicion(hops = 0).evaluate(LinkParameters(distanceKm = 1.0))
        assertEquals(-71.7, e.expectedRssiDbm!!, 0.1)
        assertEquals(23.3, e.extraLossDb!!, 0.1)
        assertEquals(21.5, e.margin.worstDb, 0.1)
        assertEquals(LinkLevel.SOLID, e.level)
        assertFalse(e.betterThanFreeSpace)
        assertFalse(e.strongSignal)
    }

    // sin distancia no se compara con el espacio libre, pero el margen se calcula igual
    @Test
    fun sinDistanciaNoHayPerdidaExtra() {
        val e = medicion(hops = 0).evaluate(LinkParameters())
        assertNull(e.expectedRssiDbm)
        assertNull(e.extraLossDb)
        assertFalse(e.betterThanFreeSpace)
        assertEquals(21.5, e.margin.worstDb, 0.1)
    }

    // a 1 km se esperan −71,7 dBm; medir −60 dBm es 11,7 dB mejor que el espacio libre: imposible
    @Test
    fun perdidaExtraNegativaSeMarca() {
        val e = LinkQuality(rssiDbm = -60f, snrDb = 8f, hops = 0).evaluate(LinkParameters(distanceKm = 1.0))
        assertEquals(-11.7, e.extraLossDb!!, 0.1)
        assertTrue(e.betterThanFreeSpace)
    }

    // hasta 3 dB mejor que el espacio libre se toma como error de medición, no como advertencia
    @Test
    fun perdidaExtraLevementeNegativaNoSeMarca() {
        val e = LinkQuality(rssiDbm = -70f, snrDb = 8f, hops = 0).evaluate(LinkParameters(distanceKm = 1.0))
        assertEquals(-1.7, e.extraLossDb!!, 0.1)
        assertFalse(e.betterThanFreeSpace)
    }

    // SF11 (Long Fast), RSSI −25 dBm y SNR 6 dB: S = −131,5 dBm, margen por SNR 6 − (−17,5) = 23,5 dB
    @Test
    fun senalMuyFuerteConSf11() {
        val p = LinkParameters(preset = ModemPreset.LONG_FAST)
        assertEquals(-131.5, p.sensitivityDbm, 0.05)
        val e = LinkQuality(rssiDbm = -25f, snrDb = 6f, hops = 0).evaluate(p)
        assertEquals(23.5, e.margin.snrMarginDb, 0.05)
        assertEquals(106.5, e.margin.rssiMarginDb, 0.05)
        assertEquals(23.5, e.margin.worstDb, 0.05)
        assertEquals(LinkLevel.SOLID, e.level)
        assertTrue(e.strongSignal)
    }

    // un paquete medido con otro preset se evalúa con el suyo, no con el actual
    @Test
    fun seEvaluaConElPresetConElQueLlego() {
        val conShortFast = LinkQuality(rssiDbm = -95f, snrDb = 4f, hops = 0, preset = ModemPreset.SHORT_FAST)
        val e = conShortFast.evaluate(LinkParameters(preset = ModemPreset.LONG_FAST))
        // SF7: SNR mínimo −7,5 dB → margen 11,5 dB (con SF11 serían 21,5)
        assertEquals(11.5, e.margin.snrMarginDb, 0.05)
    }

    @Test
    fun medicionDeOtroPresetNoCuenta() {
        val m = recibido(0x5678).copy(signalQuality = medicion(hops = 0).copy(preset = ModemPreset.MEDIUM_FAST))
        assertEquals(MeasurementValidity.OTHER_PRESET, m.measurementValidity(0x5678, currentPreset = ModemPreset.LONG_FAST))
        assertEquals(MeasurementValidity.VALID, m.measurementValidity(0x5678, currentPreset = ModemPreset.MEDIUM_FAST))
    }

    // la radio informó un preset que la app no conoce: esa medición no se mezcla con las del preset
    @Test
    fun medicionDePresetDesconocidoNoCuenta() {
        assertEquals(MeasurementValidity.UNKNOWN_PRESET, recibido(0x5678).measurementValidity(0x5678, currentPreset = ModemPreset.LONG_FAST))
        // sin preset actual (no se filtra por preset) sigue valiendo
        assertEquals(MeasurementValidity.VALID, recibido(0x5678).measurementValidity(0x5678))
    }

    @Test
    fun laEvaluacionUsaLosUmbralesRecibidos() {
        val e = medicion(hops = 0).evaluate(LinkParameters(), LinkThresholds(solidDb = 25.0))
        assertEquals(LinkLevel.ACCEPTABLE, e.level)
    }

    @Test
    fun mensajeDeOtroNodoNoCuentaComoMedicion() {
        assertEquals(MeasurementValidity.OTHER_NODE, recibido(0x9999).measurementValidity(peerNodeNum = 0x5678))
        assertEquals(MeasurementValidity.VALID, recibido(0x9999).measurementValidity(peerNodeNum = null))
        assertEquals(MeasurementValidity.VALID, recibido(0x5678).measurementValidity(peerNodeNum = 0x5678))
    }

    @Test
    fun elNodoBEsElElegidoSiSigueEnLaLista() {
        assertEquals(0x1111, effectivePeer(0x1111, listOf(0x5678, 0x1111)))
    }

    @Test
    fun sinElegidoOQueSeFueElNodoBEsElPrimeroConocido() {
        assertEquals(0x5678, effectivePeer(0x2222, listOf(0x5678, 0x1111)))
        assertEquals(0x5678, effectivePeer(null, listOf(0x5678, 0x1111)))
        assertEquals(null, effectivePeer(0x5678, emptyList()))
    }
}
