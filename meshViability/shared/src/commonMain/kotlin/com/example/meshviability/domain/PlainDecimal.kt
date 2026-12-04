package com.example.meshviability.domain

import kotlin.math.abs
import kotlin.math.roundToLong

// decimal plano con punto, sin notación científica ("0.0005", no "5.0E-4"): redondea a maxDecimals,
// quita los ceros sobrantes y no muestra "-0". Más allá de ~9e12 vuelve a toString.
// Vive en domain porque lo usa el CSV de exportación (que no depende de la UI).
fun formatPlainDecimal(value: Double, maxDecimals: Int): String {
    if (!value.isFinite()) return value.toString()
    var factor = 1L
    repeat(maxDecimals) { factor *= 10 }
    if (abs(value) >= Long.MAX_VALUE / factor) return value.toString()
    val scaled = abs(value * factor).roundToLong()
    val whole = scaled / factor
    val fraction = (scaled % factor).toString().padStart(maxDecimals, '0').trimEnd('0')
    val sign = if (value < 0 && scaled != 0L) "-" else ""
    return if (fraction.isEmpty()) "$sign$whole" else "$sign$whole.$fraction"
}
