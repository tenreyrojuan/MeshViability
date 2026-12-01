package com.example.meshviability.domain.entities

import com.example.meshviability.domain.link.ModemPreset

// configuración de radio que informa el nodo; null = el nodo no lo informa y se usa lo de la UI
data class LoraSettings(
    // preset de la app que corresponde a la radio del nodo; null si no coincide con ninguno
    // (preset de otra región o SF/ancho de banda manuales que ningún preset usa)
    val preset: ModemPreset?,

    // lo que dijo el nodo, para mostrarlo tal cual: "LONG_FAST" o "manual: SF12, 62 kHz"
    val reportedRadio: String,

    // dBm del Transmisor Tx. null si el nodo usa la máxima legal de la región (tx_power = 0)
    val txPowerDbm: Int?,

    // solo si el nodo fija la frecuencia a mano; si no, la calcula el firmware según región y canal
    val frequencyMhz: Double?,

    val region: String,
)
