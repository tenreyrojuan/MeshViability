package com.example.meshviability.ui

import com.example.meshviability.data.protocol.MeshProtocolClient
import com.example.meshviability.domain.entities.MeshNode
import com.example.meshviability.domain.formatPlainDecimal
import kotlin.math.abs
import kotlin.math.roundToLong

// acepta coma decimal; null si no es un número
fun parseDecimal(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }

fun formatDecimal(value: Double, decimals: Int = 1): String {
    var factor = 1L
    repeat(decimals) { factor *= 10 }
    val scaled = (value * factor).roundToLong()
    val sign = if (scaled < 0) "-" else ""
    val whole = abs(scaled) / factor
    if (decimals == 0) return "$sign$whole"
    val fraction = (abs(scaled) % factor).toString().padStart(decimals, '0')
    return "$sign$whole,$fraction"
}

// valor editable: sin decimales sobrantes y con punto, como lo escribe el usuario
fun formatInput(value: Double): String = formatPlainDecimal(value, INPUT_DECIMALS)

// lo mismo con coma decimal, como el resto de la UI: "12,5"
fun formatInputComma(value: Double): String = formatInput(value).replace('.', ',')

fun formatElapsed(fromMs: Long, toMs: Long): String {
    val seconds = ((toMs - fromMs) / 1000).coerceAtLeast(0)
    return "+${(seconds / 60).toString().padStart(2, '0')}:${(seconds % 60).toString().padStart(2, '0')}"
}

// hora de reloj "HH:mm" de un instante (epoch en ms); utcOffsetMs = diferencia de la zona con UTC
fun formatClockTime(epochMs: Long, utcOffsetMs: Long): String {
    val minuteOfDay = (epochMs + utcOffsetMs).floorDiv(MINUTE_MS).mod(MINUTES_PER_DAY)
    return "${(minuteOfDay / 60).toString().padStart(2, '0')}:${(minuteOfDay % 60).toString().padStart(2, '0')}"
}

/** Diferencia con UTC de la zona horaria del dispositivo en ese instante (cambia con el horario de verano). */
expect fun localUtcOffsetMs(epochMs: Long): Long

private const val MINUTE_MS = 60_000L
private const val MINUTES_PER_DAY = 24 * 60L
// decimales de un valor editable: alcanza para milímetros en km sin notación científica
private const val INPUT_DECIMALS = 9

// "!1a2b3c4d" es como Meshtastic muestra un número de nodo
fun nodeId(num: Int): String = "!" + num.toUInt().toString(16).padStart(8, '0')

fun nodeLabel(num: Int, nodes: List<MeshNode>, myNodeNum: Int?): String = when (num) {
    MeshProtocolClient.BROADCAST -> "Todos"
    myNodeNum -> "Yo"
    else -> nodes.firstOrNull { it.num == num }?.longName?.takeIf { it.isNotBlank() } ?: nodeId(num)
}
