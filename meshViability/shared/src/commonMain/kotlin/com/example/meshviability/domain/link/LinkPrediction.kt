package com.example.meshviability.domain.link

import com.example.meshviability.domain.entities.LinkQuality
import com.example.meshviability.domain.entities.LoraSettings

// Parámetros del enlace que se editan en la UI.
// Por defecto: Heltec V3 con Long Fast, sin cables ni antenas con ganancia.
// SF y ancho de banda salen del preset: así no se puede armar una combinación que la radio no usa.
data class LinkParameters(
    val txPowerDbm: Double = DEFAULT_TX_POWER_DBM,
    val txCableLossDb: Double = 0.0,
    val rxCableLossDb: Double = 0.0,
    val txAntennaGainDbi: Double = 0.0,
    val rxAntennaGainDbi: Double = 0.0,
    val frequencyMhz: Double = LinkBudget.DEFAULT_FREQUENCY_MHZ,
    // distancia real entre los nodos; null = todavía no se ingresó (no se compara con el espacio libre)
    val distanceKm: Double? = null,
    val preset: ModemPreset = ModemPreset.DEFAULT,
    val noiseFigureDb: Double = ModemPreset.DEFAULT_NOISE_FIGURE_DB,
) {
    val spreadingFactor: SpreadingFactor get() = preset.spreadingFactor
    val bandwidthHz: Double get() = preset.bandwidthHz

    val budget: LinkBudget
        get() = LinkBudget(
            txPowerDbm = txPowerDbm,
            txCableLossDb = txCableLossDb,
            txAntennaGainDbi = txAntennaGainDbi,
            rxAntennaGainDbi = rxAntennaGainDbi,
            rxCableLossDb = rxCableLossDb,
            frequencyMhz = frequencyMhz,
        )

    val sensitivityDbm: Double
        get() = Sensitivity.dbm(bandwidthHz, spreadingFactor, noiseFigureDb)

    // RSSI que se esperaría en espacio libre a la distancia real; null sin distancia
    val expectedRssiDbm: Double?
        get() = distanceKm?.let { budget.predictedRssiDbm(it) }

    companion object {
        const val DEFAULT_TX_POWER_DBM = 20.0
    }
}

// lo que el nodo informa (o se puede estimar desde su región, ver LoraSettings) reemplaza lo ingresado;
// lo que es null (no informado y no estimable) se conserva
fun LinkParameters.withNodeSettings(settings: LoraSettings): LinkParameters = copy(
    txPowerDbm = settings.txPowerDbm?.toDouble() ?: txPowerDbm,
    frequencyMhz = settings.frequencyMhz ?: frequencyMhz,
    preset = settings.preset ?: preset,
)

// lo que depende de la distancia es null si todavía no se ingresó
data class LinkPrediction(
    val noiseDbm: Double,
    val sensitivityDbm: Double,
    val maxRangeKm: Double,
    val pathLossDb: Double?,
    val rxPowerDbm: Double?,
    val marginDb: Double?,
)

fun LinkParameters.predict(): LinkPrediction {
    val sensitivity = sensitivityDbm
    val d = distanceKm
    return LinkPrediction(
        noiseDbm = ThermalNoise.powerDbm(bandwidthHz),
        sensitivityDbm = sensitivity,
        // alcance teórico: distancia donde el margen es 0
        maxRangeKm = budget.maxRangeKm(sensitivity, fadeMarginDb = 0.0),
        pathLossDb = d?.let { budget.pathLossDb(it) },
        rxPowerDbm = d?.let { budget.predictedRssiDbm(it) },
        marginDb = d?.let { budget.marginDb(it, sensitivity) },
    )
}

fun LinkQuality.margin(parameters: LinkParameters) =
    margin(parameters.sensitivityDbm, parameters.spreadingFactor)
