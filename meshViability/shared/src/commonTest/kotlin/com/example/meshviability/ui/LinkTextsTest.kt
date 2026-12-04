package com.example.meshviability.ui

import com.example.meshviability.domain.entities.LoraSettings
import com.example.meshviability.domain.link.DistanceUnit
import com.example.meshviability.domain.link.LinkParameters
import com.example.meshviability.domain.link.ModemPreset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LinkTextsTest {

    // 62,5 kHz se muestra con coma, no como 62 ni 63; el espacio antes de kHz es el no separable del proyecto
    @Test
    fun anchoDeBandaDe62Coma5SeMuestraCompleto() {
        assertEquals("SF7 · 62,5 kHz", ModemPreset.NARROW_FAST.detail())
        assertEquals("Narrow Fast (SF7 · 62,5 kHz)", ModemPreset.NARROW_FAST.summary())
    }

    @Test
    fun radioDelNodoQueLaAppNoSoportaSeNombraEnElTexto() {
        val node = LoraSettings(preset = null, reportedRadio = "TINY_FAST", txPowerDbm = null, frequencyMhz = null, region = "US")
        assertEquals(
            "El nodo usa TINY_FAST, que la app no soporta: no se calcula ni se mide con esa radio",
            presetSource(node),
        )
    }

    // la distancia se escribe con coma, como el resto de la UI, y esa misma forma se vuelve a leer
    @Test
    fun distanciaSeEscribeConComaYSeVuelveALeer() {
        assertEquals("1,5", distanceText(0.0015, DistanceUnit.METERS, null))
        assertEquals("1,5 m", formatDistance(0.0015, DistanceUnit.METERS))
        assertNull(distanceError("1,5", DistanceUnit.METERS))
        assertEquals(0.0015, parseDistanceKm("1,5", DistanceUnit.METERS)!!, 1e-12)
    }

    // frecuencia: informada, estimada o no estimable. Sin nodo no hay fuente que mostrar.
    @Test
    fun fuenteDeLaFrecuencia() {
        assertNull(frequencySource(null))
        assertEquals("informada por el nodo", frequencySource(nodo(frecuencia = 915.5)))
        assertEquals("estimada por la región del nodo (canal central)", frequencySource(nodo(frecuencia = 915.0, frecuenciaEstimada = true)))
        assertEquals("no se pudo estimar: ingresala a mano", frequencySource(nodo(frecuencia = null)))
    }

    // potencia: informada, estimada (con el tope del chip) o no informada. Sin nodo no hay fuente.
    @Test
    fun fuenteDeLaPotencia() {
        assertNull(txPowerSource(null))
        assertEquals("informada por el nodo", txPowerSource(nodo(tx = 20)))
        assertEquals("estimada: máxima de la región, con tope de 22 dBm del chip", txPowerSource(nodo(tx = 22, txEstimada = true)))
        assertEquals("no informada: ajustala a mano", txPowerSource(nodo(tx = null)))
    }

    // sin nodo, la frecuencia es la por defecto o la que escribió el usuario; con nodo, la fuente del nodo
    @Test
    fun resumenDeRadioDiceDeDondeSaleLaFrecuencia() {
        val base = "Cálculo con Long Fast (SF11 · 250 kHz) a "
        assertEquals("${base}915 MHz · por defecto", radioSummary(LinkParameters(), null))
        assertEquals("${base}916,5 MHz · ingresada a mano", radioSummary(LinkParameters(frequencyMhz = 916.5), null))
        assertEquals("${base}915 MHz · informada por el nodo", radioSummary(LinkParameters(), nodo(frecuencia = 915.0)))
        assertEquals(
            "${base}915 MHz · estimada por la región del nodo (canal central)",
            radioSummary(LinkParameters(), nodo(frecuencia = 915.0, frecuenciaEstimada = true)),
        )
        assertEquals("${base}915 MHz · no se pudo estimar: ingresala a mano", radioSummary(LinkParameters(), nodo(frecuencia = null)))
    }

    private fun nodo(
        tx: Int? = 20,
        frecuencia: Double? = null,
        txEstimada: Boolean = false,
        frecuenciaEstimada: Boolean = false,
    ) = LoraSettings(
        preset = ModemPreset.LONG_FAST,
        reportedRadio = "LONG_FAST",
        txPowerDbm = tx,
        frequencyMhz = frecuencia,
        region = "US",
        txPowerEstimated = txEstimada,
        frequencyEstimated = frecuenciaEstimada,
    )
}
