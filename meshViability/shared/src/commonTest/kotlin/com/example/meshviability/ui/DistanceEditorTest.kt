package com.example.meshviability.ui

import com.example.meshviability.data.repository.LinkSettingsRepository
import com.example.meshviability.domain.link.DistanceUnit
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DistanceEditorTest {

    @Test
    fun alPasarDeMetrosAKilometrosSeConvierteElNumero() = runTest {
        val settings = LinkSettingsRepository(emptyFlow(), backgroundScope)
        val editor = DistanceEditor(settings)
        editor.onTextChange("1500")

        editor.onUnitChange(DistanceUnit.KILOMETERS)

        assertEquals("1,5", editor.draft.value)
        assertEquals(1.5, settings.parameters.value.distanceKm)
        assertEquals(DistanceUnit.KILOMETERS, settings.distanceUnit.value)
    }

    @Test
    fun alPasarDeKilometrosAMetrosSeConvierteElNumero() = runTest {
        val settings = LinkSettingsRepository(emptyFlow(), backgroundScope)
        val editor = DistanceEditor(settings)
        editor.onUnitChange(DistanceUnit.KILOMETERS)
        editor.onTextChange("1,5")

        editor.onUnitChange(DistanceUnit.METERS)

        assertEquals("1500", editor.draft.value)
        assertEquals(1.5, settings.parameters.value.distanceKm)
    }

    // la distancia física no cambia al ir y volver de unidad: el valor guardado es el mismo
    @Test
    fun laDistanciaGuardadaNoCambiaAlCambiarDeUnidad() = runTest {
        val settings = LinkSettingsRepository(emptyFlow(), backgroundScope)
        val editor = DistanceEditor(settings)
        editor.onUnitChange(DistanceUnit.KILOMETERS)
        editor.onTextChange("0,3")

        editor.onUnitChange(DistanceUnit.METERS)
        assertEquals("300", editor.draft.value)
        assertEquals(0.3, settings.parameters.value.distanceKm)

        editor.onUnitChange(DistanceUnit.KILOMETERS)
        assertEquals("0,3", editor.draft.value)
        assertEquals(0.3, settings.parameters.value.distanceKm)
    }

    @Test
    fun unaDistanciaChicaNoSeMuestraConNotacionCientifica() = runTest {
        val settings = LinkSettingsRepository(emptyFlow(), backgroundScope)
        val editor = DistanceEditor(settings)
        editor.onTextChange("0,5")

        editor.onUnitChange(DistanceUnit.KILOMETERS)

        assertEquals("0,0005", editor.draft.value)
        assertEquals(0.0005, settings.parameters.value.distanceKm)
    }

    @Test
    fun conCampoVacioSoloCambiaLaUnidad() = runTest {
        val settings = LinkSettingsRepository(emptyFlow(), backgroundScope)
        val editor = DistanceEditor(settings)

        editor.onUnitChange(DistanceUnit.KILOMETERS)

        assertEquals(DistanceUnit.KILOMETERS, settings.distanceUnit.value)
        assertEquals("", editor.draft.value)
        assertNull(settings.parameters.value.distanceKm)
    }

    @Test
    fun conTextoNoNumericoSoloCambiaLaUnidad() = runTest {
        val settings = LinkSettingsRepository(emptyFlow(), backgroundScope)
        val editor = DistanceEditor(settings)
        editor.onTextChange("abc")

        editor.onUnitChange(DistanceUnit.KILOMETERS)

        assertEquals(DistanceUnit.KILOMETERS, settings.distanceUnit.value)
        assertEquals("abc", editor.draft.value)
        assertNull(settings.parameters.value.distanceKm)
    }
}
