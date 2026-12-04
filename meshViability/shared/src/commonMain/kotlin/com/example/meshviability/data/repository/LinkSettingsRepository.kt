package com.example.meshviability.data.repository

import com.example.meshviability.domain.entities.LoraSettings
import com.example.meshviability.domain.link.DistanceUnit
import com.example.meshviability.domain.link.LinkParameters
import com.example.meshviability.domain.link.LinkThresholds
import com.example.meshviability.domain.link.ModemPreset
import com.example.meshviability.domain.link.withNodeSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update

/** Parámetros del enlace y criterios del semáforo, compartidos por las pantallas. En memoria. */
class LinkSettingsRepository(nodeSettings: Flow<LoraSettings?>, scope: CoroutineScope) {

    private val _parameters = MutableStateFlow(LinkParameters())
    val parameters: StateFlow<LinkParameters> = _parameters.asStateFlow()

    // lo que informa el nodo conectado; null sin nodo conectado
    private val _node = MutableStateFlow<LoraSettings?>(null)
    val node: StateFlow<LoraSettings?> = _node.asStateFlow()

    private val _thresholds = MutableStateFlow(LinkThresholds())
    val thresholds: StateFlow<LinkThresholds> = _thresholds.asStateFlow()

    // con firmware anterior a 2.3 los saltos no se conocen; por defecto esos paquetes no cuentan
    private val _acceptUnknownHops = MutableStateFlow(false)
    val acceptUnknownHops: StateFlow<Boolean> = _acceptUnknownHops.asStateFlow()

    // nodo B del enlace que se mide; se elige en Mensajería y lo usan todas las pantallas
    private val _peerNode = MutableStateFlow<Int?>(null)
    val peerNode: StateFlow<Int?> = _peerNode.asStateFlow()

    // unidad en la que se escribe la distancia (el valor siempre se guarda en km)
    private val _distanceUnit = MutableStateFlow(DistanceUnit.METERS)
    val distanceUnit: StateFlow<DistanceUnit> = _distanceUnit.asStateFlow()

    init {
        nodeSettings
            .onEach { s ->
                _node.value = s
                // al desconectarse se conservan los últimos valores, pero se pueden volver a editar
                if (s != null) _parameters.update { it.withNodeSettings(s) }
            }
            .launchIn(scope)
    }

    // con un nodo que informa su radio no se puede elegir otro, aunque no sea un preset de la app:
    // elegir uno distinto calcularía y mediría con una radio que el nodo no usa
    val presetLocked: Boolean get() = _node.value != null

    fun updateParameters(transform: (LinkParameters) -> LinkParameters) = _parameters.update(transform)

    // devuelve false si el preset está fijado por el nodo
    fun setPreset(preset: ModemPreset): Boolean {
        if (presetLocked) return false
        _parameters.update { it.copy(preset = preset) }
        return true
    }

    fun setDistanceKm(km: Double?) = _parameters.update { it.copy(distanceKm = km) }

    fun setDistanceUnit(unit: DistanceUnit) {
        _distanceUnit.value = unit
    }

    fun setThresholds(thresholds: LinkThresholds) {
        _thresholds.value = thresholds
    }

    fun setAcceptUnknownHops(accept: Boolean) {
        _acceptUnknownHops.value = accept
    }

    fun setPeerNode(num: Int?) {
        _peerNode.value = num
    }
}
