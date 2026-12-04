package com.example.meshviability.domain.link

import com.example.meshviability.domain.entities.LinkQuality
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow

// Decibeles y dBm
object Decibel {
    const val POWER_FACTOR = 10.0      // dB = 10 log10(P1 / P2)
    const val LOG_BASE = 10.0          // base del logaritmo decimal
    const val MILLIWATT_IN_W = 1e-3    // referencia del dBm: 1 mW

    // P[dBm] = 10 log10(P / 1 mW). De potencia a Decibelios.
    fun wattsToDbm(watts: Double): Double = POWER_FACTOR * log10(watts / MILLIWATT_IN_W)
}

// Ruido térmico: N = KTB
object ThermalNoise {
    const val BOLTZMANN_J_PER_K = 1.380649e-23  // Constante K
    const val CELSIUS_TO_KELVIN = 273.0         // de Celsius a Kevin
    const val STANDARD_TEMPERATURE_C = 17.0     // Temperatura estandar

    // N[dBm] = 10 log10(K · T · B / 1 mW)
    fun powerDbm(bandwidthHz: Double, temperatureC: Double = STANDARD_TEMPERATURE_C): Double {
        val temperatureK = temperatureC + CELSIUS_TO_KELVIN
        val noiseW = BOLTZMANN_J_PER_K * temperatureK * bandwidthHz

        return Decibel.wattsToDbm(noiseW)
    }
}

// Pérdida en el espacio libre
object FreeSpaceLoss {
    const val CONSTANT_DB = 32.45   // constante para f en MHz y d en km
    const val LOG_FACTOR = 20.0     // la potencia decae con el cuadrado de f y de d

    // L0 = 32,45 + 20 log f[MHz] + 20 log d[km]. Perdida L0
    fun lossDb(frequencyMhz: Double, distanceKm: Double): Double =
        CONSTANT_DB + LOG_FACTOR * log10(frequencyMhz) + LOG_FACTOR * log10(distanceKm)
}

// =====================================================================
// Parámetros del módem LoRa (segun meshtastic; esto no esta en las unidades)
// =====================================================================

// SNR mínimo para demodular según el factor de dispersión ("LoRa demodulator SNR" de las hojas de
// datos de Semtech SX127x/SX126x): cada SF más gana 2,5 dB. La documentación de Meshtastic no lo publica.
enum class SpreadingFactor(val value: Int, val requiredSnrDb: Double) {
    SF7(7, -7.5),
    SF8(8, -10.0),
    SF9(9, -12.5),
    SF10(10, -15.0),
    SF11(11, -17.5),
    SF12(12, -20.0),
}

// Anchos de banda usados por los presets de Meshtastic.
object LoraBandwidth {
    const val KHZ_62_5_IN_HZ = 62_500.0
    const val KHZ_125_IN_HZ = 125_000.0
    const val KHZ_250_IN_HZ = 250_000.0
    const val KHZ_500_IN_HZ = 500_000.0
}

// Presets de Meshtastic: cada uno fija SF, ancho de banda y tasa de código juntos, por eso en la app
// no se eligen por separado. Valores verificados el 01/12/2026 contra la documentación oficial
// (meshtastic.org/docs/overview/radio-settings) y el firmware (src/mesh/MeshRadio.h,
// modemPresetToParams); coinciden. LONG_SLOW figura como obsoleto desde el firmware 2.7.
// LITE_* y NARROW_* salen solo de la documentación: el firmware master todavía no los mapea.
// TINY_* (ancho de banda sin confirmar: 15,6 kHz en la doc, 20 kHz en el .proto) y VERY_LONG_SLOW
// (obsoleto) quedan fuera a propósito: un nodo que los usa aparece como radio no soportada.
enum class ModemPreset(
    val label: String,
    val spreadingFactor: SpreadingFactor,
    val bandwidthHz: Double,
    val codingRate: String,
) {
    SHORT_TURBO("Short Turbo", SpreadingFactor.SF7, LoraBandwidth.KHZ_500_IN_HZ, "4/5"),
    SHORT_FAST("Short Fast", SpreadingFactor.SF7, LoraBandwidth.KHZ_250_IN_HZ, "4/5"),
    SHORT_SLOW("Short Slow", SpreadingFactor.SF8, LoraBandwidth.KHZ_250_IN_HZ, "4/5"),
    MEDIUM_TURBO("Medium Turbo", SpreadingFactor.SF9, LoraBandwidth.KHZ_500_IN_HZ, "4/5"),
    MEDIUM_FAST("Medium Fast", SpreadingFactor.SF9, LoraBandwidth.KHZ_250_IN_HZ, "4/5"),
    MEDIUM_SLOW("Medium Slow", SpreadingFactor.SF10, LoraBandwidth.KHZ_250_IN_HZ, "4/5"),
    LONG_TURBO("Long Turbo", SpreadingFactor.SF11, LoraBandwidth.KHZ_500_IN_HZ, "4/8"),
    LONG_FAST("Long Fast", SpreadingFactor.SF11, LoraBandwidth.KHZ_250_IN_HZ, "4/5"),
    LONG_MODERATE("Long Moderate", SpreadingFactor.SF11, LoraBandwidth.KHZ_125_IN_HZ, "4/8"),
    LONG_SLOW("Long Slow", SpreadingFactor.SF12, LoraBandwidth.KHZ_125_IN_HZ, "4/8"),
    LITE_FAST("Lite Fast", SpreadingFactor.SF9, LoraBandwidth.KHZ_125_IN_HZ, "4/5"),
    LITE_SLOW("Lite Slow", SpreadingFactor.SF10, LoraBandwidth.KHZ_125_IN_HZ, "4/5"),
    NARROW_FAST("Narrow Fast", SpreadingFactor.SF7, LoraBandwidth.KHZ_62_5_IN_HZ, "4/6"),
    NARROW_SLOW("Narrow Slow", SpreadingFactor.SF8, LoraBandwidth.KHZ_62_5_IN_HZ, "4/6");

    fun sensitivityDbm(
        noiseFigureDb: Double = DEFAULT_NOISE_FIGURE_DB,
        temperatureC: Double = ThermalNoise.STANDARD_TEMPERATURE_C,
    ): Double = Sensitivity.dbm(bandwidthHz, spreadingFactor, noiseFigureDb, temperatureC)

    companion object {
        // el que trae el firmware de fábrica en la región US
        val DEFAULT = LONG_FAST
        const val DEFAULT_NOISE_FIGURE_DB = 6.0      // valor típico de los chips SX126x
        const val HELTEC_V3_NOISE_FIGURE_DB = 9.0    // aproximado, según la hoja de datos de la placa

        // el preset con ese SF y ese ancho de banda (cada par es único), si hay alguno
        fun matching(spreadingFactor: SpreadingFactor, bandwidthHz: Double): ModemPreset? =
            entries.firstOrNull { it.spreadingFactor == spreadingFactor && it.bandwidthHz == bandwidthHz }
    }
}

object Sensitivity {
    // SRX = N (ruido térmico) + NF (índice de ruido) + SNR mínimo
    fun dbm(
        bandwidthHz: Double,
        spreadingFactor: SpreadingFactor,
        noiseFigureDb: Double = ModemPreset.DEFAULT_NOISE_FIGURE_DB,
        temperatureC: Double = ThermalNoise.STANDARD_TEMPERATURE_C,
    ): Double =
        ThermalNoise.powerDbm(bandwidthHz, temperatureC) +
                noiseFigureDb +
                spreadingFactor.requiredSnrDb
}

// =====================================================================
// Margen de una medición real
// =====================================================================

// niveles del semáforo
enum class LinkLevel { SOLID, ACCEPTABLE, FRAGILE, UNRELIABLE }

// Umbrales en dB. Los 20 dB de "sólido" son un criterio de diseño propio
// (variación en exteriores), no una norma.
data class LinkThresholds(
    val solidDb: Double = 20.0,
    val acceptableDb: Double = 10.0,
    val fragileDb: Double = 0.0,
) {
    init {
        require(solidDb >= acceptableDb && acceptableDb >= fragileDb) {
            "Los umbrales deben ir de mayor a menor"
        }
    }

    fun classify(marginDb: Double): LinkLevel = when {
        marginDb >= solidDb -> LinkLevel.SOLID
        marginDb >= acceptableDb -> LinkLevel.ACCEPTABLE
        marginDb >= fragileDb -> LinkLevel.FRAGILE
        else -> LinkLevel.UNRELIABLE
    }
}

data class LinkMargin(val rssiMarginDb: Double, val snrMarginDb: Double) {

    // se clasifica según el peor de los dos márgenes
    val worstDb: Double get() = minOf(rssiMarginDb, snrMarginDb)

    fun level(thresholds: LinkThresholds = LinkThresholds()): LinkLevel = thresholds.classify(worstDb)
}

// MARGEN = RSSI − SRX, más el margen de SNR propio de LoRa
fun LinkQuality.margin(sensitivityDbm: Double, spreadingFactor: SpreadingFactor) =
    LinkMargin(
        rssiMarginDb = rssiDbm - sensitivityDbm,
        snrMarginDb = snrDb - spreadingFactor.requiredSnrDb,
    )

fun LinkQuality.margin(
    preset: ModemPreset,
    noiseFigureDb: Double = ModemPreset.DEFAULT_NOISE_FIGURE_DB,
) = margin(preset.sensitivityDbm(noiseFigureDb), preset.spreadingFactor)

// =====================================================================
// Balance de enlace (predicción)
// =====================================================================

// PRX = PTX − Lcable_tx + G_tx − Lespacio + G_rx − Lcable_rx.
// Calculamos si deberia ser viable o no el enlace
data class LinkBudget(
    val txPowerDbm: Double,
    val txCableLossDb: Double = 0.0,
    val txAntennaGainDbi: Double = 0.0,
    val rxAntennaGainDbi: Double = 0.0,
    val rxCableLossDb: Double = 0.0,
    val frequencyMhz: Double = DEFAULT_FREQUENCY_MHZ,
    val pathLossExponent: Double = FREE_SPACE_EXPONENT)
{

    // Con exponente 2 es exactamente la pérdida en el espacio libre
    fun pathLossDb(distanceKm: Double): Double {
        val d = max(distanceKm, MIN_DISTANCE_KM)
        val lossAtReference = FreeSpaceLoss.lossDb(frequencyMhz, REFERENCE_DISTANCE_KM)
        return (lossAtReference + Decibel.POWER_FACTOR * pathLossExponent * log10(d / REFERENCE_DISTANCE_KM))
    }

    fun predictedRssiDbm(distanceKm: Double) : Double
    = txPowerDbm - txCableLossDb + txAntennaGainDbi - pathLossDb(distanceKm) + rxAntennaGainDbi - rxCableLossDb

    // MARGEN = RSSI − SRX. La SRX puede venir de una hoja de datos o de un preset.
    fun marginDb(distanceKm: Double, sensitivityDbm: Double): Double =
        predictedRssiDbm(distanceKm) - sensitivityDbm

    // SNR[dB] = PRX − N
    fun predictedSnrDb(
        distanceKm: Double,
        bandwidthHz: Double,
        temperatureC: Double = ThermalNoise.STANDARD_TEMPERATURE_C
    ): Double
    = predictedRssiDbm(distanceKm) - ThermalNoise.powerDbm(bandwidthHz, temperatureC)

    // Distancia máxima que conserva un margen de seguridad sobre la sensibilidad
    fun maxRangeKm(
        sensitivityDbm: Double,
        fadeMarginDb: Double = DEFAULT_FADE_MARGIN_DB
    ): Double
    {
        val netGainDb = txPowerDbm - txCableLossDb + txAntennaGainDbi +
                rxAntennaGainDbi - rxCableLossDb
        val allowedPathLossDb = netGainDb - sensitivityDbm - fadeMarginDb
        val lossAtReference = FreeSpaceLoss.lossDb(frequencyMhz, REFERENCE_DISTANCE_KM)
        val exponent = (allowedPathLossDb - lossAtReference) /
                (Decibel.POWER_FACTOR * pathLossExponent)
        return REFERENCE_DISTANCE_KM * Decibel.LOG_BASE.pow(exponent)
    }

    companion object {
        const val DEFAULT_FREQUENCY_MHZ = 915.0   // banda ISM usada en Argentina
        const val FREE_SPACE_EXPONENT = 2.0       // 2 = espacio libre; 3 a 4 = obstáculos
        const val DEFAULT_FADE_MARGIN_DB = 10.0   // reserva para desvanecimientos
        const val REFERENCE_DISTANCE_KM = 1.0     // la fórmula del apunte usa km
        const val MIN_DISTANCE_KM = 0.001         // no se calcula por debajo de 1 m
    }
}