package com.example.meshviability.ui

import com.example.meshviability.domain.entities.LoraSettings
import com.example.meshviability.domain.link.DistanceUnit
import com.example.meshviability.domain.link.LinkBudget
import com.example.meshviability.domain.link.LinkParameters
import com.example.meshviability.domain.link.ModemPreset
import com.example.meshviability.domain.link.SX1262_MAX_TX_DBM

// Textos y validaciones que comparten Predicción y Medición.

const val DISTANCE_LABEL = "Distancia real entre nodos"
const val DISTANCE_MISSING_FOR_COMPARISON = "Ingresá la distancia para comparar"
const val DISTANCE_MISSING_FOR_PREDICTION = "Ingresá la distancia para calcular el margen"
private const val DISTANCE_HINT = "En línea recta, de antena a antena"
private const val HZ_PER_KHZ = 1000.0

// campo de distancia listo para mostrar
data class DistanceUi(
    val text: String,
    val unit: DistanceUnit,
    val isError: Boolean,
    val supportingText: String,
)

// km, o null si el texto no es una distancia válida (vacío, no numérico, ≤ 0 o demasiado grande)
fun parseDistanceKm(text: String, unit: DistanceUnit): Double? =
    parseDecimal(text)?.takeIf { it > 0.0 }?.let(unit::toKm)?.takeIf { it <= DistanceUnit.MAX_KM }

fun distanceError(text: String, unit: DistanceUnit): String? {
    if (text.isBlank()) return null
    val value = parseDecimal(text) ?: return "Ingresá un número"
    return when {
        value <= 0.0 -> "Tiene que ser mayor que 0"
        unit.toKm(value) > DistanceUnit.MAX_KM -> "Máximo ${formatInputComma(DistanceUnit.MAX_KM)} km: revisá la unidad"
        else -> null
    }
}

// lo que se escribió (aunque sea inválido) o, si el valor cambió desde otra pantalla, el valor nuevo
fun distanceText(distanceKm: Double?, unit: DistanceUnit, draft: String?): String {
    val stored = distanceKm?.let { formatInputComma(unit.fromKm(it)) } ?: ""
    if (draft == null) return stored
    if (draft.isBlank()) return if (distanceKm == null) draft else stored
    val parsed = parseDistanceKm(draft, unit) ?: return draft
    return if (parsed == distanceKm) draft else stored
}

fun distanceUi(distanceKm: Double?, unit: DistanceUnit, draft: String?, missingText: String): DistanceUi {
    val text = distanceText(distanceKm, unit, draft)
    val error = distanceError(text, unit)
    return DistanceUi(
        text = text,
        unit = unit,
        isError = error != null,
        supportingText = error ?: if (text.isBlank()) missingText else DISTANCE_HINT,
    )
}

// "300 m", "1,5 km"
fun formatDistance(km: Double, unit: DistanceUnit): String =
    formatInputComma(unit.fromKm(km)) + " " + unit.symbol

// "SF11 · 250 kHz"
fun ModemPreset.detail(): String =
    "SF${spreadingFactor.value} · ${formatInputComma(bandwidthHz / HZ_PER_KHZ)} kHz"

// "Long Fast (SF11 · 250 kHz)"
fun ModemPreset.summary(): String = "$label (${detail()})"

// de dónde sale el preset que se usa en el cálculo; con radio desconocida no hay preset que mostrar
fun presetSource(node: LoraSettings?): String = when {
    node?.preset != null -> "Informado por el nodo"
    node != null -> "El nodo usa ${node.reportedRadio}, que la app no soporta: no se calcula ni se mide con esa radio"
    else -> "Sin nodo conectado: elegí el preset que usan tus nodos"
}

// de dónde sale la frecuencia con un nodo conectado, en minúscula para armar frases.
// null sin nodo: no hay fuente que informar, el valor es el por defecto o lo que ingresó el usuario.
// Si el nodo no da frecuencia, el valor de la UI queda como estaba y no viene del nodo.
fun frequencySource(node: LoraSettings?): String? = when {
    node == null -> null
    node.frequencyMhz == null -> "no se pudo estimar: ingresala a mano"
    node.frequencyEstimated -> "estimada por la región del nodo (canal central)"
    else -> "informada por el nodo"
}

// de dónde sale la potencia con un nodo conectado; igual que la frecuencia, null sin nodo.
// El tope de 22 dBm es el del chip SX1262 de la Heltec V3 (ver RadioRegion.kt).
fun txPowerSource(node: LoraSettings?): String? = when {
    node == null -> null
    node.txPowerDbm == null -> "no informada: ajustala a mano"
    node.txPowerEstimated -> "estimada: máxima de la región, con tope de $SX1262_MAX_TX_DBM dBm del chip"
    else -> "informada por el nodo"
}

// "Cálculo con Long Fast (SF11 · 250 kHz) a 915 MHz · por defecto"
fun radioSummary(parameters: LinkParameters, node: LoraSettings?): String {
    val source = frequencySource(node)
        ?: if (parameters.frequencyMhz == LinkBudget.DEFAULT_FREQUENCY_MHZ) "por defecto" else "ingresada a mano"
    return "Cálculo con ${parameters.preset.summary()} a ${formatInputComma(parameters.frequencyMhz)} MHz · $source"
}
