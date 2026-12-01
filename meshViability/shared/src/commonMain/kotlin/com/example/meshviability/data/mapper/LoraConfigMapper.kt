package com.example.meshviability.data.mapper

import com.example.meshviability.domain.entities.LoraSettings
import com.example.meshviability.domain.link.ModemPreset
import com.example.meshviability.domain.link.SpreadingFactor
import org.meshtastic.proto.Config

private const val HZ_PER_KHZ = 1000.0

// Convierte la configuración LoRa de Meshtastic en la del dominio.
fun Config.LoRaConfig.toLoraSettings(): LoraSettings {
    val preset: ModemPreset?
    val reported: String
    if (use_preset) {
        // los nombres coinciden; los presets que la app no conoce quedan en null
        preset = ModemPreset.entries.firstOrNull { it.name == modem_preset.name }
        reported = modem_preset.name
    } else {
        // parámetros manuales: si coinciden con un preset se usa ese, así el cálculo es el mismo
        val sf = SpreadingFactor.entries.firstOrNull { it.value == spread_factor }
        val bw = manualBandwidthHz()
        preset = if (sf != null && bw != null) ModemPreset.matching(sf, bw) else null
        reported = "manual: SF$spread_factor, ${if (bandwidth == 31) "31,25" else bandwidth} kHz"
    }

    return LoraSettings(
        preset = preset,
        reportedRadio = reported,
        txPowerDbm = tx_power.takeIf { it > 0 },
        frequencyMhz = override_frequency.takeIf { it > 0f }?.toDouble(),
        region = region.name,
    )
}

// 31 significa 31,25 kHz (ver config.proto)
private fun Config.LoRaConfig.manualBandwidthHz(): Double? = when (bandwidth) {
    0 -> null
    31 -> 31.25 * HZ_PER_KHZ
    else -> bandwidth * HZ_PER_KHZ
}
