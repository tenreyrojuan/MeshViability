package com.example.meshviability.domain.link

import kotlin.math.floor
import kotlin.math.min

// Regiones de Meshtastic con banda y potencia máxima de la tabla regions[] del firmware
// (src/mesh/RadioInterface.cpp, rama master). Los nombres son los de Config.LoRaConfig.RegionCode.
// Las regiones que no están acá (UNSET, LORA_24, EU_866, ITU*...) no se estiman: quedan sin valor.
enum class RadioRegion(
    val freqStartMhz: Double,
    val freqEndMhz: Double,
    val powerLimitDbm: Int,
    // el firmware cambia de sub-banda según el canal: no se estima la frecuencia
    val freqSwitching: Boolean = false,
) {
    US(902.0, 928.0, 30),
    EU_433(433.0, 434.0, 10),
    EU_868(869.4, 869.65, 27),
    CN(470.0, 510.0, 19),
    JP(920.5, 923.5, 13),
    ANZ(915.0, 928.0, 30),
    ANZ_433(433.05, 434.79, 14),
    RU(868.7, 869.2, 20),
    KR(920.0, 923.0, 23),
    TW(920.0, 925.0, 27),
    IN(865.0, 867.0, 30),
    NZ_865(864.0, 868.0, 36),
    TH(920.0, 925.0, 27),
    UA_433(433.0, 434.7, 10),
    UA_868(868.0, 868.6, 14),
    MY_433(433.0, 435.0, 20),
    MY_919(919.0, 924.0, 27, freqSwitching = true),
    SG_923(917.0, 925.0, 20),
    PH_433(433.0, 434.7, 10),
    PH_868(868.0, 869.4, 14),
    PH_915(915.0, 918.0, 24),
    KZ_433(433.075, 434.775, 10),
    KZ_863(863.0, 868.0, 30),
    NP_865(865.0, 868.0, 30),
    BR_902(902.0, 907.5, 30),
}

// máxima potencia de salida del SX1262 (chip de la Heltec V3), según la hoja de datos de Semtech.
// El firmware además resta la ganancia del PA de la placa, que no confirmamos: el valor es una estimación.
const val SX1262_MAX_TX_DBM = 22

// estimated = true cuando no es lo que el nodo informó literalmente (tx 0 o recortada por región/chip)
data class TxPowerEstimate(val dbm: Int, val estimated: Boolean)

// tx_power 0 significa "máxima de la región" en el firmware. El firmware también recorta a powerLimit
// salvo para usuario licenciado; eso no se sabe desde acá, así que con licencia la estimación queda
// por debajo de lo que sale al aire. Sin región conocida, tx 0 no se estima (null).
fun estimateTxPower(region: RadioRegion?, txPowerDbm: Int): TxPowerEstimate? {
    if (txPowerDbm < 0) return null
    val cap = min(region?.powerLimitDbm ?: SX1262_MAX_TX_DBM, SX1262_MAX_TX_DBM)
    if (txPowerDbm == 0) {
        if (region == null) return null
        return TxPowerEstimate(cap, estimated = true)
    }
    val dbm = min(txPowerDbm, cap)
    return TxPowerEstimate(dbm, estimated = dbm != txPowerDbm)
}

// estimated = false solo si la frecuencia sale de un override o de la fórmula exacta del canal
data class FrequencyEstimate(val mhz: Double, val estimated: Boolean)

// tolerancia para floor(span / ancho): 26 / 0,25 puede dar 103,99999... en punto flotante
private const val CHANNEL_COUNT_EPSILON = 1e-9

// Frecuencia central que usaría el firmware (config.proto: el offset se suma a la frecuencia calculada).
// - override_frequency != 0: manda el override, sin importar la región.
// - channel_num != 0: fórmula exacta; hace falta el ancho de banda real del preset.
// - channel_num == 0: el canal sale del hash del nombre del canal primario, que no conocemos;
//   el centro de la banda es la estimación.
// Devuelve null si no hay forma de calcularla.
fun estimateFrequency(
    region: RadioRegion?,
    bandwidthHz: Double?,
    channelNum: Int,
    overrideMhz: Double?,
    offsetMhz: Double = 0.0,
): FrequencyEstimate? {
    if (overrideMhz != null) return FrequencyEstimate(overrideMhz + offsetMhz, estimated = false)
    if (region == null || region.freqSwitching) return null

    val spanMhz = region.freqEndMhz - region.freqStartMhz
    if (channelNum == 0) {
        val centro = region.freqStartMhz + spanMhz / 2
        return FrequencyEstimate(centro + offsetMhz, estimated = true)
    }

    val bwMhz = (bandwidthHz ?: return null) / HZ_PER_MHZ
    if (bwMhz <= 0.0) return null
    // si la banda no entra ni un canal, no hay fórmula (y el módulo sería por cero)
    val numChannels = floor(spanMhz / bwMhz + CHANNEL_COUNT_EPSILON).toLong()
    if (numChannels < 1) return null

    // channel_num es uint32: se lee sin signo; el firmware resta 1 (0 es el modo hash)
    val slot = ((channelNum.toLong() and UINT_MASK) - 1) % numChannels
    val mhz = region.freqStartMhz + bwMhz / 2 + slot * bwMhz + offsetMhz
    return FrequencyEstimate(mhz, estimated = false)
}

private const val HZ_PER_MHZ = 1_000_000.0
private const val UINT_MASK = 0xFFFF_FFFFL
