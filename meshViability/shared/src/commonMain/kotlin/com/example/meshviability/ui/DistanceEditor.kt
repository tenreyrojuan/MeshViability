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

    // el número se convierte a la unidad nueva para que la distancia física no cambie ("1500" m → "1,5" km).
    // vacío o no numérico: solo cambia la unidad y el texto queda como está.
    fun onUnitChange(unit: DistanceUnit) {
        val from = settings.distanceUnit.value
        if (unit == from) return
        val storedKm = settings.parameters.value.distanceKm
        val text = distanceText(storedKm, from, _draft.value)
        val number = parseDecimal(text)
        // la distancia guardada no cambia: se conserva el valor exacto, no el redondeado del texto
        val keptKm = parseDistanceKm(text, from)?.let { storedKm ?: it }
        settings.setDistanceUnit(unit)
        _draft.value = number?.let { formatInputComma(unit.fromKm(from.toKm(it))) } ?: text
        settings.setDistanceKm(keptKm)
    }
}
