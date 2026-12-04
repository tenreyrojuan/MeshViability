package com.example.meshviability.ui.prediction

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.meshviability.data.repository.LinkSettingsRepository
import com.example.meshviability.domain.entities.LoraSettings
import com.example.meshviability.domain.link.DistanceUnit
import com.example.meshviability.domain.link.LinkLevel
import com.example.meshviability.domain.link.LinkParameters
import com.example.meshviability.domain.link.LinkThresholds
import com.example.meshviability.domain.link.ModemPreset
import com.example.meshviability.domain.link.predict
import com.example.meshviability.ui.DISTANCE_MISSING_FOR_PREDICTION
import com.example.meshviability.ui.DistanceEditor
import com.example.meshviability.ui.DistanceUi
import com.example.meshviability.ui.detail
import com.example.meshviability.ui.distanceUi
import com.example.meshviability.ui.formatDecimal
import com.example.meshviability.ui.formatDistance
import com.example.meshviability.ui.formatInput
import com.example.meshviability.ui.formatInputComma
import com.example.meshviability.ui.frequencySource
import com.example.meshviability.ui.measurement.label
import com.example.meshviability.ui.parseDecimal
import com.example.meshviability.ui.presetSource
import com.example.meshviability.ui.radioSummary
import com.example.meshviability.ui.txPowerSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlin.math.abs

private const val NO_NODE_SUMMARY = "Sin nodo conectado: los valores se ingresan a mano"

enum class LinkSection(val title: String) {
    RADIO("Radio"),
    TRANSMITTER("Transmisor (nodo A)"),
    RECEIVER("Receptor (nodo B)"),
    PATH("Frecuencia"),
}

// campos numéricos editables, con el rango que se acepta. SF y ancho de banda no están: los fija el preset.
enum class LinkField(
    val label: String,
    val unit: String,
    val section: LinkSection,
    val hint: String?,
    val min: Double,
    val max: Double,
    val read: (LinkParameters) -> Double,
    val write: (LinkParameters, Double) -> LinkParameters,
) {
    TX_POWER("Potencia", "dBm", LinkSection.TRANSMITTER, "Heltec V3: hasta 22 dBm", -10.0, 30.0, { it.txPowerDbm }, { p, v -> p.copy(txPowerDbm = v) }),
    TX_CABLE_LOSS("Pérdida cable", "dB", LinkSection.TRANSMITTER, null, 0.0, 20.0, { it.txCableLossDb }, { p, v -> p.copy(txCableLossDb = v) }),
    TX_ANTENNA_GAIN("Ganancia antena", "dBi", LinkSection.TRANSMITTER, null, -10.0, 20.0, { it.txAntennaGainDbi }, { p, v -> p.copy(txAntennaGainDbi = v) }),
    RX_ANTENNA_GAIN("Ganancia antena", "dBi", LinkSection.RECEIVER, null, -10.0, 20.0, { it.rxAntennaGainDbi }, { p, v -> p.copy(rxAntennaGainDbi = v) }),
    RX_CABLE_LOSS("Pérdida cable", "dB", LinkSection.RECEIVER, null, 0.0, 20.0, { it.rxCableLossDb }, { p, v -> p.copy(rxCableLossDb = v) }),
    FREQUENCY("Frecuencia", "MHz", LinkSection.PATH, "Por defecto 915 MHz (banda ISM de la región US)", 137.0, 2500.0, { it.frequencyMhz }, { p, v -> p.copy(frequencyMhz = v) }),
    NOISE_FIGURE("Factor de ruido (NF)", "dB", LinkSection.RADIO, "Típico 6 dB · Heltec V3 ≈ 9 dB", 0.0, 20.0, { it.noiseFigureDb }, { p, v -> p.copy(noiseFigureDb = v) }),
    ;

    fun parse(text: String): Double? = parseDecimal(text)?.takeIf { it in min..max }

    fun error(text: String): String? = when {
        parseDecimal(text) == null -> "Ingresá un número"
        parse(text) == null -> "Tiene que estar entre ${number(min)} y ${number(max)} $unit"
        else -> null
    }
}

// "−10", "2,5": como se lee, con signo menos tipográfico y coma decimal
private fun number(value: Double): String = formatInput(value).replace('-', '−').replace('.', ',')

data class FieldUi(
    val field: LinkField,
    val text: String,
    val isError: Boolean,
    val fromNode: Boolean,
    val supportingText: String?,
)

data class FieldSectionUi(val section: LinkSection, val fields: List<FieldUi>)

// una opción del selector de preset
data class PresetOptionUi(val preset: ModemPreset, val label: String, val detail: String, val selected: Boolean)

// atajo para el factor de ruido: un toque y queda cargado
data class NoiseFigureOptionUi(val label: String, val text: String, val selected: Boolean)

// una línea del balance: Ptx − cables + antenas − L0 = Prx; Prx − S = M
data class BudgetLine(val label: String, val value: String, val isTotal: Boolean = false)

// lo que depende de la distancia (pérdida, Prx, margen, nivel) es null si todavía no se ingresó
data class PredictionResultUi(
    val noise: String,
    val sensitivity: String,
    val maxRange: String,
    val pathLoss: String?,
    val rxPower: String?,
    val margin: String?,
    val level: LinkLevel?,
    val levelLabel: String?,
    val marginCaption: String,
)

data class PredictionUiState(
    val sections: List<FieldSectionUi> = emptyList(),
    val preset: ModemPreset = ModemPreset.DEFAULT,
    val presetOptions: List<PresetOptionUi> = emptyList(),
    val presetLocked: Boolean = false,
    // radio que informó el nodo y la app no soporta; si hay, no se calcula nada
    val unsupportedRadio: String? = null,
    val presetSupportingText: String = presetSource(null),
    val presetDetail: String = "",
    val noiseFigureOptions: List<NoiseFigureOptionUi> = emptyList(),
    val distance: DistanceUi = DistanceUi("", DistanceUnit.METERS, isError = false, supportingText = DISTANCE_MISSING_FOR_PREDICTION),
    val nodeSummary: String = NO_NODE_SUMMARY,
    val radioSummary: String = "",
    val result: PredictionResultUi? = null,
    val budget: List<BudgetLine> = emptyList(),
) {
    val fields: List<FieldUi> get() = sections.flatMap { it.fields }
}

internal data class PredictionSnapshot(
    val parameters: LinkParameters,
    val drafts: Map<LinkField, String> = emptyMap(),
    val node: LoraSettings? = null,
    val thresholds: LinkThresholds = LinkThresholds(),
    val distanceUnit: DistanceUnit = DistanceUnit.METERS,
    val distanceDraft: String? = null,
)

private val NOISE_FIGURE_OPTIONS = listOf(
    "Típico (6 dB)" to ModemPreset.DEFAULT_NOISE_FIGURE_DB,
    "Heltec V3 (≈ 9 dB)" to ModemPreset.HELTEC_V3_NOISE_FIGURE_DB,
)

internal fun PredictionSnapshot.toUiState(): PredictionUiState {
    val fromNode = fieldsFromNode(node)
    val fields = LinkField.entries.map { field ->
        val text = shownText(field, parameters, drafts[field])
        val error = field.error(text)
        // con nodo, la fuente del valor (informado, estimado o no estimable) reemplaza la pista del campo
        val source = when (field) {
            LinkField.TX_POWER -> txPowerSource(node)
            LinkField.FREQUENCY -> frequencySource(node)
            else -> null
        }
        FieldUi(
            field = field,
            text = text,
            isError = error != null,
            fromNode = field in fromNode,
            supportingText = error ?: source?.replaceFirstChar { it.uppercaseChar() } ?: field.hint,
        )
    }
    val distance = distanceUi(parameters.distanceKm, distanceUnit, distanceDraft, DISTANCE_MISSING_FOR_PREDICTION)
    val valid = fields.none { it.isError } && !distance.isError
    val p = parameters.predict()
    val margin = p.marginDb
    val level = margin?.let { thresholds.classify(it) }
    val preset = parameters.preset
    // con radio que la app no soporta, el preset guardado no es el del nodo: no se muestra como si lo fuera
    val unsupported = node?.takeIf { it.preset == null }?.reportedRadio
    return PredictionUiState(
        sections = LinkSection.entries.map { section -> FieldSectionUi(section, fields.filter { it.field.section == section }) },
        preset = preset,
        presetOptions = ModemPreset.entries.map { PresetOptionUi(it, it.label, it.detail(), selected = unsupported == null && it == preset) },
        presetLocked = node != null,
        unsupportedRadio = unsupported,
        presetSupportingText = presetSource(node),
        presetDetail = if (unsupported != null) "" else "${preset.detail()} · CR ${preset.codingRate} · SNR mínimo ${signed(preset.spreadingFactor.requiredSnrDb)} dB",
        noiseFigureOptions = NOISE_FIGURE_OPTIONS.map { (label, value) ->
            NoiseFigureOptionUi(label, formatInputComma(value), selected = parameters.noiseFigureDb == value)
        },
        distance = distance,
        nodeSummary = node?.let { s -> "Nodo conectado: radio ${s.reportedRadio} · Región ${s.region}" } ?: NO_NODE_SUMMARY,
        radioSummary = if (unsupported != null) "" else radioSummary(parameters, node),
        result = if (!valid || unsupported != null) null else PredictionResultUi(
            noise = "${formatDecimal(p.noiseDbm)} dBm",
            sensitivity = "${formatDecimal(p.sensitivityDbm)} dBm",
            maxRange = "${formatDecimal(p.maxRangeKm)} km",
            pathLoss = p.pathLossDb?.let { "${formatDecimal(it)} dB" },
            rxPower = p.rxPowerDbm?.let { "${formatDecimal(it)} dBm" },
            margin = margin?.let { "${formatDecimal(it)} dB" },
            level = level,
            levelLabel = level?.label(),
            marginCaption = parameters.distanceKm
                ?.let { "Margen previsto a ${formatDistance(it, distanceUnit)}" }
                ?: DISTANCE_MISSING_FOR_PREDICTION,
        ),
        budget = if (!valid || margin == null || unsupported != null) emptyList() else with(parameters) {
            listOf(
                BudgetLine("Potencia de transmisión", "${signed(txPowerDbm)} dBm"),
                BudgetLine("Pérdida en cables", "${loss(txCableLossDb + rxCableLossDb)} dB"),
                BudgetLine("Ganancia de antenas", "${signed(txAntennaGainDbi + rxAntennaGainDbi)} dBi"),
                BudgetLine("Pérdida en espacio libre (L0)", "${loss(p.pathLossDb ?: 0.0)} dB"),
                BudgetLine("Potencia recibida (Prx)", "${signed(p.rxPowerDbm ?: 0.0)} dBm", isTotal = true),
                BudgetLine("Sensibilidad (S)", "${signed(p.sensitivityDbm)} dBm"),
                BudgetLine("Margen (Prx − S)", "${signed(margin)} dB", isTotal = true),
            )
        },
    )
}

// el signo sale del texto redondeado: −0,04 se muestra como "0,0", sin signo
private fun signed(value: Double): String {
    val text = formatDecimal(value)
    return when {
        text.startsWith("-") -> "−" + text.drop(1)
        text == formatDecimal(0.0) -> text
        else -> "+$text"
    }
}

// una pérdida siempre resta, aunque valga 0
private fun loss(value: Double): String = "−" + formatDecimal(abs(value))

// si el valor cambió por otro lado (por ejemplo, llegó la config del nodo), se muestra el nuevo
private fun shownText(field: LinkField, params: LinkParameters, draft: String?): String {
    val value = field.read(params)
    if (draft == null) return formatInputComma(value)
    val parsed = field.parse(draft) ?: return draft
    return if (parsed == value) draft else formatInputComma(value)
}

private fun fieldsFromNode(node: LoraSettings?): Set<LinkField> = buildSet {
    if (node == null) return@buildSet
    if (node.txPowerDbm != null) add(LinkField.TX_POWER)
    if (node.frequencyMhz != null) add(LinkField.FREQUENCY)
}

interface PredictionActions {
    fun onFieldChange(field: LinkField, text: String)
    fun onPresetChange(preset: ModemPreset)
    fun onDistanceChange(text: String)
    fun onDistanceUnitChange(unit: DistanceUnit)
}

class PredictionViewModel(
    private val settings: LinkSettingsRepository,
    nodeSettings: StateFlow<LoraSettings?>,
) : ViewModel(), PredictionActions {

    // lo que el usuario escribió, aunque todavía no sea un número válido
    private val drafts = MutableStateFlow<Map<LinkField, String>>(emptyMap())
    private val distance = DistanceEditor(settings)

    private val distanceInput = combine(settings.distanceUnit, distance.draft, ::Pair)

    val uiState: StateFlow<PredictionUiState> =
        combine(settings.parameters, drafts, nodeSettings, settings.thresholds, distanceInput) { params, drafts, node, thresholds, (unit, draft) ->
            PredictionSnapshot(params, drafts, node, thresholds, unit, draft).toUiState()
        }.stateIn(viewModelScope, SharingStarted.Eagerly, PredictionUiState())

    override fun onFieldChange(field: LinkField, text: String) {
        drafts.update { it + (field to text) }
        field.parse(text)?.let { value -> settings.updateParameters { field.write(it, value) } }
    }

    // con un nodo que informa su preset, el cambio se ignora (el selector además está bloqueado)
    override fun onPresetChange(preset: ModemPreset) {
        settings.setPreset(preset)
    }

    override fun onDistanceChange(text: String) = distance.onTextChange(text)

    override fun onDistanceUnitChange(unit: DistanceUnit) = distance.onUnitChange(unit)
}
