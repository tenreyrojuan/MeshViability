package com.example.meshviability.ui

import com.example.meshviability.data.repository.LinkSettingsRepository
import com.example.meshviability.domain.link.DistanceUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// Edición de la distancia, igual en Predicción y Medición: el texto queda como borrador de cada
// pantalla y el valor (en km) va a la configuración compartida. Inválido o vacío = sin distancia.
class DistanceEditor(private val settings: LinkSettingsRepository) {

    private val _draft = MutableStateFlow<String?>(null)
    val draft: StateFlow<String?> = _draft.asStateFlow()

    fun onTextChange(text: String) {
        _draft.value = text
        settings.setDistanceKm(parseDistanceKm(text, settings.distanceUnit.value))
    }

    // el número escrito se conserva y se interpreta en la unidad nueva ("300" m → "300" km)
    fun onUnitChange(unit: DistanceUnit) {
        val text = distanceText(settings.parameters.value.distanceKm, settings.distanceUnit.value, _draft.value)
        settings.setDistanceUnit(unit)
        onTextChange(text)
    }
}
