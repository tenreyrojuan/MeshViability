package com.example.meshviability.domain.entities

import com.example.meshviability.domain.link.ModemPreset

// configuración de radio que informa el nodo. Los valores null no se pisan: se usa lo de la UI.
// Lo que el nodo no dice literal pero se puede deducir de la región (tx 0, frecuencia por canal)
// viene estimado y los flags lo marcan para rotularlo en la UI.
data class LoraSettings(
    // preset de la app que corresponde a la radio del nodo; null si no coincide con ninguno
    // (preset de otra región o SF/ancho de banda manuales que ningún preset usa)
    val preset: ModemPreset?,

    // lo que dijo el nodo, para mostrarlo tal cual: "LONG_FAST" o "manual: SF12, 62 kHz"
    val reportedRadio: String,

    // dBm del Transmisor Tx. null si no se puede estimar: tx_power = 0 sin región conocida
    // (el firmware usa la máxima de la región)
    val txPowerDbm: Int?,

    // frecuencia central: la fija el override o la calcula el firmware según región y canal.
    // null si no se puede calcular (región o preset desconocidos)
    val frequencyMhz: Double?,

    val region: String,

    // true si la potencia no es literal: tx_power 0 (máxima de la región) o recortada al límite
    val txPowerEstimated: Boolean = false,

    // true si la frecuencia es el centro de la banda (sin canal fijo) y no un valor exacto
    val frequencyEstimated: Boolean = false,
)
