package com.example.meshviability.ui.measurement

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.meshviability.data.export.SessionCsv
import com.example.meshviability.data.protocol.MeshState
import com.example.meshviability.data.repository.LinkSettingsRepository
import com.example.meshviability.data.repository.MeshRepository
import com.example.meshviability.domain.entities.LoraSettings
import com.example.meshviability.domain.entities.MeshNode
import com.example.meshviability.domain.entities.Message
import com.example.meshviability.domain.link.DistanceUnit
import com.example.meshviability.domain.link.LinkEvaluation
import com.example.meshviability.domain.link.LinkLevel
import com.example.meshviability.domain.link.LinkParameters
import com.example.meshviability.domain.link.LinkSample
import com.example.meshviability.domain.link.LinkThresholds
import com.example.meshviability.domain.link.MeasurementLimits
import com.example.meshviability.domain.link.MeasurementValidity
import com.example.meshviability.domain.link.effectivePeer
import com.example.meshviability.domain.link.evaluate
import com.example.meshviability.domain.link.linkSample
import com.example.meshviability.domain.link.measurementValidity
import com.example.meshviability.ui.DISTANCE_MISSING_FOR_COMPARISON
import com.example.meshviability.ui.DistanceEditor
import com.example.meshviability.ui.DistanceUi
import com.example.meshviability.ui.distanceUi
import com.example.meshviability.ui.formatDecimal
import com.example.meshviability.ui.formatDistance
import com.example.meshviability.ui.formatElapsed
import com.example.meshviability.ui.formatInputComma
import com.example.meshviability.ui.nodeLabel
import com.example.meshviability.ui.parseDecimal
import com.example.meshviability.ui.presetSource
import com.example.meshviability.ui.radioSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

enum class ThresholdField(val label: String) {
    SOLID("Sólido desde"),
    ACCEPTABLE("Aceptable desde"),
}

data class ThresholdFieldUi(val field: ThresholdField, val text: String, val isError: Boolean)

const val BETTER_THAN_FREE_SPACE = "Señal mejor que el espacio libre: revisá la distancia o las ganancias de antena"
const val STRONG_SIGNAL_NOTE =
    "Señal muy fuerte (más de −50 dBm): los nodos probablemente están muy cerca y el SNR puede estar " +
        "saturado, así que el margen por SNR no representa el alcance"

data class MeasurementRow(
    val messageId: Int,
    val fromLabel: String,
    val elapsed: String,
    val evaluation: LinkEvaluation,
    val rssi: String,
    val snr: String,
    val rssiMargin: String,
    val snrMargin: String,
    val worstMargin: String,
    val level: LinkLevel,
    val levelLabel: String,
    val presetLabel: String,
    // null sin distancia
    val expectedRssi: String?,
    // null sin distancia o si dio negativa: en ese caso comparisonNote dice por qué
    val extraLoss: String?,
    val comparisonNote: String?,
    val strongSignalNote: String?,
)

// una barra del gráfico: peor margen de una medición, en orden de llegada
data class ChartBar(val marginDb: Double, val level: LinkLevel)

data class MeasurementUiState(
    val rows: List<MeasurementRow> = emptyList(),   // la más reciente primero
    val discarded: Int = 0,
    val peerLabel: String? = null,                  // nodo B del enlace; null si todavía no hay ninguno
    val distance: DistanceUi = DistanceUi("", DistanceUnit.METERS, isError = false, supportingText = DISTANCE_MISSING_FOR_COMPARISON),
    val radioSummary: String = "",                  // preset y frecuencia con que se calcula
    val presetSource: String = presetSource(null),
    val averageWorstMargin: String? = null,
    // null sin distancia, sin mediciones o si dio negativa: extraLossNote dice por qué
    val averageExtraLoss: String? = null,
    val extraLossNote: String? = DISTANCE_MISSING_FOR_COMPARISON,
    val overallLevel: LinkLevel? = null,
    val overallLevelLabel: String? = null,
    val overallCaption: String = "Todavía no hay mediciones válidas",
    // avisos que cambian cómo leer los resultados
    val warnings: List<String> = emptyList(),
    val chart: List<ChartBar> = emptyList(),
    val chartDescription: String = "",
    val solidDb: Double = LinkThresholds().solidDb,
    val acceptableDb: Double = LinkThresholds().acceptableDb,
    val criteriaSummary: String = "",
    val thresholdFields: List<ThresholdFieldUi> = emptyList(),
    // mensaje mientras algún umbral sea inválido; el panel no se cierra hasta corregirlo
    val thresholdError: String? = null,
    val acceptUnknownHops: Boolean = false,
    val canExport: Boolean = false,
    val exportNotice: String? = null,
)

fun LinkLevel.label(): String = when (this) {
    LinkLevel.SOLID -> "Sólido"
    LinkLevel.ACCEPTABLE -> "Aceptable"
    LinkLevel.FRAGILE -> "Frágil"
    LinkLevel.UNRELIABLE -> "No confiable"
}

interface MeasurementActions {
    fun onThresholdChange(field: ThresholdField, text: String)
    fun onAcceptUnknownHopsChange(accept: Boolean)
    fun onDistanceChange(text: String)
    fun onDistanceUnitChange(unit: DistanceUnit)
    fun exportCsv(): String
}

/** Todo lo que la pantalla de medición necesita, en un momento dado. */
internal data class MeasurementSnapshot(
    val messages: List<Message>,
    val nodes: List<MeshNode> = emptyList(),
    val myNodeNum: Int? = null,
    val peerNodeNum: Int? = null,
    val parameters: LinkParameters = LinkParameters(),
    val thresholds: LinkThresholds = LinkThresholds(),
    val acceptUnknownHops: Boolean = false,
    val drafts: Map<ThresholdField, String> = emptyMap(),
    val thresholdErrors: Set<ThresholdField> = emptySet(),
    // mensajes y mediciones que había al exportar; el aviso vale solo mientras no cambien
    val exportedAt: Pair<Int, Int>? = null,
    val sessionStartMs: Long = 0L,
    val node: LoraSettings? = null,
    val distanceUnit: DistanceUnit = DistanceUnit.METERS,
    val distanceDraft: String? = null,
)

private const val CHART_MAX_BARS = 40

internal fun MeasurementSnapshot.toUiState(): MeasurementUiState {
    val currentPreset = parameters.preset
    // textos recibidos y ACKs del destinatario: los dos llegaron por radio y miden el enlace
    val received = messages.mapNotNull { m ->
        m.linkSample()?.let { s -> Triple(m, s, m.measurementValidity(peerNodeNum, acceptUnknownHops, currentPreset)) }
    }
    val valid = received.filter { it.third == MeasurementValidity.VALID }
    val rows = valid.map { (m, s, _) -> row(m, s) }

    val avgWorst = rows.takeIf { it.isNotEmpty() }?.map { it.evaluation.margin.worstDb }?.average()
    val extraLosses = rows.mapNotNull { it.evaluation.extraLossDb }
    val avgExtra = extraLosses.takeIf { it.isNotEmpty() }?.average()
    val avgExtraBad = avgExtra != null && avgExtra < -MeasurementLimits.FREE_SPACE_TOLERANCE_DB
    val overall = avgWorst?.let { thresholds.classify(it) }
    val chart = rows.takeLast(CHART_MAX_BARS).map { ChartBar(it.evaluation.margin.worstDb, it.level) }

    // mediciones de otro preset: no se mezclan, pero se avisa para que no parezca que se perdieron
    val otherPreset = received.filter { it.third == MeasurementValidity.OTHER_PRESET }
    val otherPresetNames = otherPreset.mapNotNull { it.second.quality.preset?.label }.distinct().joinToString(", ")
    val strong = rows.count { it.evaluation.strongSignal }
    val warnings = listOfNotNull(
        otherPreset.takeIf { it.isNotEmpty() }?.let {
            "Hay ${count(it.size, "medición", "mediciones")} con otro preset ($otherPresetNames). No se mezclan con las " +
                "de ${currentPreset.label} porque la sensibilidad es otra; siguen en el CSV."
        },
        BETTER_THAN_FREE_SPACE.takeIf { avgExtraBad },
        if (strong > 0) "${count(strong, "medición", "mediciones")}: $STRONG_SIGNAL_NOTE. Alejá los nodos para medir el enlace." else null,
    )

    return MeasurementUiState(
        rows = rows.asReversed(),
        discarded = received.size - valid.size,
        peerLabel = peerNodeNum?.let { nodeLabel(it, nodes, myNodeNum) },
        distance = distanceUi(parameters.distanceKm, distanceUnit, distanceDraft, DISTANCE_MISSING_FOR_COMPARISON),
        radioSummary = radioSummary(parameters, node),
        presetSource = presetSource(node),
        averageWorstMargin = avgWorst?.let { "${formatDecimal(it)} dB" },
        averageExtraLoss = avgExtra?.takeIf { !avgExtraBad }?.let { "${formatDecimal(it)} dB" },
        extraLossNote = when {
            parameters.distanceKm == null -> DISTANCE_MISSING_FOR_COMPARISON
            avgExtraBad -> "Revisá la distancia o las antenas"
            else -> "vs. espacio libre a ${formatDistance(parameters.distanceKm, distanceUnit)}"
        },
        overallLevel = overall,
        overallLevelLabel = overall?.label(),
        overallCaption = if (avgWorst == null) {
            // si hubo paquetes pero se descartaron, decirlo: si no, parece que no llegó nada
            if (received.isEmpty()) "Todavía no hay mediciones válidas"
            else "Todavía no hay mediciones válidas · " + count(received.size, "descartada", "descartadas")
        } else {
            "${count(rows.size, "medición válida", "mediciones válidas")} · " +
                count(received.size - valid.size, "descartada", "descartadas")
        },
        warnings = warnings,
        chart = chart,
        chartDescription = if (chart.isEmpty()) "" else
            "Margen de las últimas ${chart.size} mediciones, entre ${formatDecimal(chart.minOf { it.marginDb })} " +
                "y ${formatDecimal(chart.maxOf { it.marginDb })} dB",
        solidDb = thresholds.solidDb,
        acceptableDb = thresholds.acceptableDb,
        // espacio irrompible entre número y unidad
        criteriaSummary = "Sólido ≥ ${formatInputComma(thresholds.solidDb)} dB · Aceptable ≥ ${formatInputComma(thresholds.acceptableDb)} dB · " +
            "Frágil ≥ ${formatInputComma(thresholds.fragileDb)} dB",
        thresholdFields = ThresholdField.entries.map { f ->
            val value = when (f) {
                ThresholdField.SOLID -> thresholds.solidDb
                ThresholdField.ACCEPTABLE -> thresholds.acceptableDb
            }
            val text = drafts[f] ?: formatInputComma(value)
            ThresholdFieldUi(f, text, isError = parseDecimal(text) == null || f in thresholdErrors)
        },
        thresholdError = if (thresholdErrors.isEmpty()) null else
            "Debe cumplirse: sólido ≥ aceptable ≥ ${formatInputComma(thresholds.fragileDb)} dB",
        acceptUnknownHops = acceptUnknownHops,
        canExport = messages.isNotEmpty(),
        exportNotice = exportedAt?.takeIf { it == exportKey(messages) }?.let {
            "CSV copiado al portapapeles. Mensajes: ${messages.size}"
        },
    )
}

// cambia con cada mensaje nuevo y con cada medición nueva (un ACK también mide el enlace)
private fun exportKey(messages: List<Message>): Pair<Int, Int> =
    messages.size to messages.count { it.linkSample() != null }

private fun count(n: Int, singular: String, plural: String) = "$n ${if (n == 1) singular else plural}"

private fun MeasurementSnapshot.row(m: Message, s: LinkSample): MeasurementRow {
    val q = s.quality
    val e = q.evaluate(parameters, thresholds)
    val extra = e.extraLossDb
    return MeasurementRow(
        messageId = m.id,
        fromLabel = nodeLabel(s.nodeNum, nodes, myNodeNum) + if (s.fromAck) " (ACK)" else "",
        elapsed = formatElapsed(sessionStartMs, m.timeStampMs),
        evaluation = e,
        rssi = "${formatDecimal(q.rssiDbm.toDouble(), 0)} dBm",
        snr = "${formatDecimal(q.snrDb.toDouble())} dB",
        rssiMargin = "${formatDecimal(e.margin.rssiMarginDb)} dB",
        snrMargin = "${formatDecimal(e.margin.snrMarginDb)} dB",
        worstMargin = "${formatDecimal(e.margin.worstDb)} dB",
        level = e.level,
        levelLabel = e.level.label(),
        presetLabel = (q.preset ?: parameters.preset).label,
        expectedRssi = e.expectedRssiDbm?.let { "${formatDecimal(it)} dBm" },
        extraLoss = extra?.takeIf { !e.betterThanFreeSpace }?.let { "${formatDecimal(it)} dB" },
        comparisonNote = when {
            extra == null -> DISTANCE_MISSING_FOR_COMPARISON
            e.betterThanFreeSpace -> BETTER_THAN_FREE_SPACE
            else -> null
        },
        strongSignalNote = STRONG_SIGNAL_NOTE.takeIf { e.strongSignal },
    )
}

class MeasurementViewModel(
    private val repository: MeshRepository,
    private val settings: LinkSettingsRepository,
    private val sessionStartMs: Long,
) : ViewModel(), MeasurementActions {

    private data class Inputs(
        val messages: List<Message>,
        val nodes: List<MeshNode>,
        val myNodeNum: Int?,
    )

    private data class Criteria(
        val parameters: LinkParameters,
        val thresholds: LinkThresholds,
        val acceptUnknownHops: Boolean,
        val selectedPeer: Int?,
    )

    private data class Editing(
        val drafts: Map<ThresholdField, String>,
        val thresholdErrors: Set<ThresholdField>,
        val exportedAt: Pair<Int, Int>?,
    )

    private data class Radio(val node: LoraSettings?, val distanceUnit: DistanceUnit, val distanceDraft: String?)

    private val drafts = MutableStateFlow<Map<ThresholdField, String>>(emptyMap())
    private val thresholdErrors = MutableStateFlow<Set<ThresholdField>>(emptySet())
    private val exportedAt = MutableStateFlow<Pair<Int, Int>?>(null)
    private val distance = DistanceEditor(settings)

    private val inputs = combine(repository.messages, repository.remoteNodes, repository.state) { m, n, s ->
        Inputs(m, n, (s as? MeshState.Ready)?.myNodeNum)
    }

    private val criteria = combine(
        settings.parameters,
        settings.thresholds,
        settings.acceptUnknownHops,
        settings.peerNode,
        ::Criteria,
    )

    private val editing = combine(drafts, thresholdErrors, exportedAt, ::Editing)
    private val radio = combine(settings.node, settings.distanceUnit, distance.draft, ::Radio)

    val uiState: StateFlow<MeasurementUiState> =
        combine(inputs, criteria, editing, radio) { inputs, criteria, editing, radio ->
            MeasurementSnapshot(
                messages = inputs.messages,
                nodes = inputs.nodes,
                myNodeNum = inputs.myNodeNum,
                peerNodeNum = effectivePeer(criteria.selectedPeer, inputs.nodes.map { it.num }),
                parameters = criteria.parameters,
                thresholds = criteria.thresholds,
                acceptUnknownHops = criteria.acceptUnknownHops,
                drafts = editing.drafts,
                thresholdErrors = editing.thresholdErrors,
                exportedAt = editing.exportedAt,
                sessionStartMs = sessionStartMs,
                node = radio.node,
                distanceUnit = radio.distanceUnit,
                distanceDraft = radio.distanceDraft,
            ).toUiState()
        }.stateIn(viewModelScope, SharingStarted.Eagerly, MeasurementUiState())

    // los dos umbrales se validan juntos: cambiar uno puede resolver o crear un error en el otro.
    // un campo sin número válido usa el umbral guardado; si el par no cumple, se marca el campo editado
    // y los que ya estaban marcados (hasta corregir el par).
    override fun onThresholdChange(field: ThresholdField, text: String) {
        drafts.update { it + (field to text) }
        val current = settings.thresholds.value
        val solid = drafts.value[ThresholdField.SOLID]?.let(::parseDecimal) ?: current.solidDb
        val acceptable = drafts.value[ThresholdField.ACCEPTABLE]?.let(::parseDecimal) ?: current.acceptableDb
        try {
            settings.setThresholds(current.copy(solidDb = solid, acceptableDb = acceptable))
            thresholdErrors.value = emptySet()
        } catch (e: IllegalArgumentException) {
            thresholdErrors.update { it + field }
        }
    }

    override fun onAcceptUnknownHopsChange(accept: Boolean) = settings.setAcceptUnknownHops(accept)

    override fun onDistanceChange(text: String) = distance.onTextChange(text)

    override fun onDistanceUnitChange(unit: DistanceUnit) = distance.onUnitChange(unit)

    // la sesión completa, para pegarla en una planilla
    override fun exportCsv(): String {
        val me = (repository.state.value as? MeshState.Ready)?.myNodeNum
        val nodes = repository.remoteNodes.value
        val messages = repository.messages.value
        val peer = effectivePeer(settings.peerNode.value, nodes.map { it.num })
        exportedAt.value = exportKey(messages)
        return SessionCsv.build(
            messages,
            settings.parameters.value,
            settings.thresholds.value,
            settings.acceptUnknownHops.value,
            peerNodeNum = peer,
        ) { nodeLabel(it, nodes, me) }
    }
}
