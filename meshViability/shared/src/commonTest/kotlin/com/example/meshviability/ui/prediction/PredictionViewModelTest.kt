package com.example.meshviability.ui.prediction

import com.example.meshviability.data.repository.LinkSettingsRepository
import com.example.meshviability.domain.entities.LoraSettings
import com.example.meshviability.domain.link.DistanceUnit
import com.example.meshviability.domain.link.LinkLevel
import com.example.meshviability.domain.link.ModemPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class PredictionViewModelTest {

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private fun PredictionUiState.field(f: LinkField) = fields.single { it.field == f }

    private fun nodoCon(preset: ModemPreset?, reported: String = preset?.name ?: "TINY_FAST", txPower: Int? = null) =
        LoraSettings(preset = preset, reportedRadio = reported, txPowerDbm = txPower, frequencyMhz = null, region = "US")

    private data class Setup(val node: MutableStateFlow<LoraSettings?>, val settings: LinkSettingsRepository, val vm: PredictionViewModel)

    private fun TestScope.setup(): Setup {
        val node = MutableStateFlow<LoraSettings?>(null)
        val settings = LinkSettingsRepository(node, backgroundScope)
        return Setup(node, settings, PredictionViewModel(settings, node))
    }

    // con 1 km: los valores de referencia del enunciado
    @Test
    fun resultadoA1km() = runTest {
        val vm = setup().vm
        vm.onDistanceUnitChange(DistanceUnit.KILOMETERS)
        vm.onDistanceChange("1")

        val r = vm.uiState.value.result!!
        assertEquals("-120,0 dBm", r.noise)
        assertEquals("-131,5 dBm", r.sensitivity)
        assertEquals("91,7 dB", r.pathLoss)
        assertEquals("-71,7 dBm", r.rxPower)
        assertEquals("59,8 dB", r.margin)
        assertEquals("Margen previsto a 1 km", r.marginCaption)
    }

    @Test
    fun sinDistanciaPideIngresarlaYNoCalculaElMargen() = runTest {
        val vm = setup().vm

        val s = vm.uiState.value
        assertEquals("", s.distance.text)
        assertFalse(s.distance.isError)
        assertEquals("Ingresá la distancia para calcular el margen", s.distance.supportingText)
        val r = s.result!!
        assertNull(r.margin)
        assertNull(r.rxPower)
        assertNull(r.level)
        assertEquals("-131,5 dBm", r.sensitivity)
        assertEquals("Ingresá la distancia para calcular el margen", r.marginCaption)
        assertTrue(s.budget.isEmpty())
    }

    @Test
    fun distanciaEnMetros() = runTest {
        val (_, settings, vm) = setup()
        vm.onDistanceChange("300")

        assertEquals(0.3, settings.parameters.value.distanceKm!!, 1e-9)
        assertEquals("Margen previsto a 300 m", vm.uiState.value.result!!.marginCaption)
    }

    @Test
    fun distanciaInvalidaMarcaError() = runTest {
        val (_, settings, vm) = setup()
        vm.onDistanceChange("0")
        assertTrue(vm.uiState.value.distance.isError)
        assertEquals("Tiene que ser mayor que 0", vm.uiState.value.distance.supportingText)
        assertNull(vm.uiState.value.result)
        assertNull(settings.parameters.value.distanceKm)

        vm.onDistanceChange("abc")
        assertEquals("abc", vm.uiState.value.distance.text)
        assertEquals("Ingresá un número", vm.uiState.value.distance.supportingText)
    }

    // el número se convierte a la unidad nueva: la distancia física no cambia
    @Test
    fun cambiarLaUnidadConvierteElNumero() = runTest {
        val (_, settings, vm) = setup()
        vm.onDistanceChange("2")
        assertEquals(0.002, settings.parameters.value.distanceKm!!, 1e-12)
        val pathLoss = vm.uiState.value.result!!.pathLoss

        vm.onDistanceUnitChange(DistanceUnit.KILOMETERS)
        assertEquals("0,002", vm.uiState.value.distance.text)
        assertEquals(0.002, settings.parameters.value.distanceKm!!, 1e-12)
        assertEquals(pathLoss, vm.uiState.value.result!!.pathLoss)
    }

    @Test
    fun modoManualSinNodo() = runTest {
        val vm = setup().vm

        var s = vm.uiState.value
        assertEquals(ModemPreset.LONG_FAST, s.preset)
        assertFalse(s.presetLocked)
        assertEquals("Sin nodo conectado: elegí el preset que usan tus nodos", s.presetSupportingText)
        assertEquals(ModemPreset.entries.size, s.presetOptions.size)

        vm.onPresetChange(ModemPreset.SHORT_FAST)
        s = vm.uiState.value
        assertEquals(ModemPreset.SHORT_FAST, s.preset)
        // SF7 con 250 kHz: −120 + 6 − 7,5
        assertEquals("-121,5 dBm", s.result!!.sensitivity)
        assertEquals("SF7 · 250 kHz · CR 4/5 · SNR mínimo −7,5 dB", s.presetDetail)
    }

    @Test
    fun presetBloqueadoConNodo() = runTest {
        val (node, settings, vm) = setup()
        node.value = nodoCon(ModemPreset.LONG_FAST)
        runCurrent()

        vm.onPresetChange(ModemPreset.SHORT_FAST)

        val s = vm.uiState.value
        assertTrue(s.presetLocked)
        assertEquals(ModemPreset.LONG_FAST, s.preset)
        assertEquals(ModemPreset.LONG_FAST, settings.parameters.value.preset)
        assertEquals("Informado por el nodo", s.presetSupportingText)
        assertEquals("-131,5 dBm", s.result!!.sensitivity)
    }

    // al desconectarse queda el último preset, pero se vuelve a poder elegir
    @Test
    fun alDesconectarseElPresetSeDesbloquea() = runTest {
        val (node, _, vm) = setup()
        node.value = nodoCon(ModemPreset.MEDIUM_FAST)
        runCurrent()
        node.value = null
        runCurrent()

        assertFalse(vm.uiState.value.presetLocked)
        assertEquals(ModemPreset.MEDIUM_FAST, vm.uiState.value.preset)
        vm.onPresetChange(ModemPreset.LONG_FAST)
        assertEquals(ModemPreset.LONG_FAST, vm.uiState.value.preset)
    }

    // el nodo usa una radio que la app no soporta: sigue bloqueada, no se calcula con un preset inventado
    @Test
    fun presetDesconocidoDelNodoBloqueaYNoCalcula() = runTest {
        val (node, settings, vm) = setup()
        node.value = nodoCon(preset = null, reported = "TINY_FAST")
        runCurrent()

        val s = vm.uiState.value
        assertTrue(s.presetLocked)
        assertEquals("TINY_FAST", s.unsupportedRadio)
        assertEquals("El nodo usa TINY_FAST, que la app no soporta: no se calcula ni se mide con esa radio", s.presetSupportingText)
        assertNull(s.result)
        assertTrue(s.budget.isEmpty())
        assertEquals("", s.radioSummary)
        assertTrue(s.presetOptions.none { it.selected })

        vm.onPresetChange(ModemPreset.SHORT_FAST)
        assertEquals(ModemPreset.LONG_FAST, settings.parameters.value.preset)
    }

    @Test
    fun presetDeLaDocumentacionDelNodoSeUsaYBloquea() = runTest {
        val (node, _, vm) = setup()
        node.value = nodoCon(ModemPreset.NARROW_FAST)
        runCurrent()

        val s = vm.uiState.value
        assertTrue(s.presetLocked)
        assertNull(s.unsupportedRadio)
        assertEquals(ModemPreset.NARROW_FAST, s.preset)
        assertEquals("-127,5 dBm", s.result!!.sensitivity)
    }

    @Test
    fun siElPresetDelNodoCambiaSeRecalcula() = runTest {
        val (node, _, vm) = setup()
        node.value = nodoCon(ModemPreset.LONG_FAST)
        runCurrent()
        assertEquals("-131,5 dBm", vm.uiState.value.result!!.sensitivity)

        node.value = nodoCon(ModemPreset.MEDIUM_FAST)
        runCurrent()
        // SF9 con 250 kHz: −120 + 6 − 12,5
        assertEquals("-126,5 dBm", vm.uiState.value.result!!.sensitivity)
    }

    @Test
    fun aceptaComaDecimal() = runTest {
        val vm = setup().vm

        vm.onFieldChange(LinkField.NOISE_FIGURE, "9,0")
        assertEquals("9,0", vm.uiState.value.field(LinkField.NOISE_FIGURE).text)
        assertEquals("-128,5 dBm", vm.uiState.value.result!!.sensitivity)
    }

    @Test
    fun atajoHeltecV3DelFactorDeRuido() = runTest {
        val vm = setup().vm
        val heltec = vm.uiState.value.noiseFigureOptions.single { it.label == "Heltec V3 (≈ 9 dB)" }
        assertFalse(heltec.selected)
        assertTrue(vm.uiState.value.noiseFigureOptions.single { it.label == "Típico (6 dB)" }.selected)

        vm.onFieldChange(LinkField.NOISE_FIGURE, heltec.text)

        assertTrue(vm.uiState.value.noiseFigureOptions.single { it.label == "Heltec V3 (≈ 9 dB)" }.selected)
        assertEquals("-128,5 dBm", vm.uiState.value.result!!.sensitivity)
    }

    @Test
    fun valoresFueraDeRangoMarcanErrorEnEspanol() = runTest {
        val vm = setup().vm

        vm.onFieldChange(LinkField.TX_POWER, "40")
        val tx = vm.uiState.value.field(LinkField.TX_POWER)
        assertTrue(tx.isError)
        assertEquals("Tiene que estar entre −10 y 30 dBm", tx.supportingText)
        assertNull(vm.uiState.value.result)

        vm.onFieldChange(LinkField.TX_POWER, "20")
        vm.onFieldChange(LinkField.TX_CABLE_LOSS, "-1")
        assertEquals("Tiene que estar entre 0 y 20 dB", vm.uiState.value.field(LinkField.TX_CABLE_LOSS).supportingText)

        vm.onFieldChange(LinkField.TX_CABLE_LOSS, "0")
        vm.onFieldChange(LinkField.NOISE_FIGURE, "abc")
        assertEquals("Ingresá un número", vm.uiState.value.field(LinkField.NOISE_FIGURE).supportingText)
    }

    @Test
    fun laConfiguracionDelNodoReemplazaLoIngresado() = runTest {
        val (node, _, vm) = setup()
        vm.onFieldChange(LinkField.TX_POWER, "17")

        node.value = nodoCon(ModemPreset.MEDIUM_FAST, txPower = 14)
        runCurrent()

        val s = vm.uiState.value
        assertEquals("14", s.field(LinkField.TX_POWER).text)
        assertTrue(s.field(LinkField.TX_POWER).fromNode)
        assertFalse(s.field(LinkField.FREQUENCY).fromNode)
        assertEquals(ModemPreset.MEDIUM_FAST, s.preset)
        assertTrue(s.presetLocked)
        assertEquals("Nodo conectado: radio MEDIUM_FAST · Región US", s.nodeSummary)
        assertEquals("Informada por el nodo", s.field(LinkField.TX_POWER).supportingText)
    }

    @Test
    fun muestraLaFrecuenciaUsadaEnElCalculo() = runTest {
        val vm = setup().vm
        assertEquals("Cálculo con Long Fast (SF11 · 250 kHz) a 915 MHz · por defecto", vm.uiState.value.radioSummary)

        vm.onFieldChange(LinkField.FREQUENCY, "916,5")
        assertEquals("Cálculo con Long Fast (SF11 · 250 kHz) a 916,5 MHz · ingresada a mano", vm.uiState.value.radioSummary)
    }

    @Test
    fun sinNodoLosCamposMuestranSuPista() = runTest {
        val s = setup().vm.uiState.value
        assertEquals("Por defecto 915 MHz (banda ISM de la región US)", s.field(LinkField.FREQUENCY).supportingText)
        assertEquals("Heltec V3: hasta 22 dBm", s.field(LinkField.TX_POWER).supportingText)
    }

    @Test
    fun frecuenciaEstimadaSeRotulaComoEstimada() = runTest {
        val (node, _, vm) = setup()
        node.value = LoraSettings(
            preset = ModemPreset.LONG_FAST, reportedRadio = "LONG_FAST", txPowerDbm = 20, frequencyMhz = 915.0,
            region = "US", frequencyEstimated = true,
        )
        runCurrent()

        val s = vm.uiState.value
        assertEquals("Estimada por la región del nodo (canal central)", s.field(LinkField.FREQUENCY).supportingText)
        assertTrue(s.field(LinkField.FREQUENCY).fromNode)
        assertEquals("Cálculo con Long Fast (SF11 · 250 kHz) a 915 MHz · estimada por la región del nodo (canal central)", s.radioSummary)
    }

    @Test
    fun potenciaEstimadaSeRotulaConElTopeDelChip() = runTest {
        val (node, _, vm) = setup()
        node.value = LoraSettings(
            preset = ModemPreset.LONG_FAST, reportedRadio = "LONG_FAST", txPowerDbm = 22, frequencyMhz = 915.0,
            region = "US", txPowerEstimated = true, frequencyEstimated = true,
        )
        runCurrent()

        assertEquals(
            "Estimada: máxima de la región, con tope de 22 dBm del chip",
            vm.uiState.value.field(LinkField.TX_POWER).supportingText,
        )
    }

    // el nodo no informa frecuencia: el valor de la UI sigue, pero el texto deja claro que no viene del nodo
    @Test
    fun frecuenciaNoEstimableSeRotulaYSigueEditable() = runTest {
        val (node, settings, vm) = setup()
        node.value = LoraSettings(
            preset = ModemPreset.LONG_FAST, reportedRadio = "LONG_FAST", txPowerDbm = null, frequencyMhz = null,
            region = "MY_919",
        )
        runCurrent()

        val s = vm.uiState.value
        assertEquals("No se pudo estimar: ingresala a mano", s.field(LinkField.FREQUENCY).supportingText)
        assertFalse(s.field(LinkField.FREQUENCY).fromNode)
        assertEquals("No informada: ajustala a mano", s.field(LinkField.TX_POWER).supportingText)
        assertEquals("Cálculo con Long Fast (SF11 · 250 kHz) a 915 MHz · no se pudo estimar: ingresala a mano", s.radioSummary)

        vm.onFieldChange(LinkField.FREQUENCY, "916,5")
        assertEquals(916.5, settings.parameters.value.frequencyMhz, 1e-9)
        assertEquals("916,5", vm.uiState.value.field(LinkField.FREQUENCY).text)
    }

    // el campo de potencia también vuelve a ser editable cuando el nodo no la informa
    @Test
    fun potenciaNoInformadaSigueEditable() = runTest {
        val (node, settings, vm) = setup()
        node.value = LoraSettings(preset = ModemPreset.LONG_FAST, reportedRadio = "LONG_FAST", txPowerDbm = null, frequencyMhz = 915.0, region = "XX")
        runCurrent()

        vm.onFieldChange(LinkField.TX_POWER, "17,5")
        assertEquals(17.5, settings.parameters.value.txPowerDbm, 1e-9)
        assertEquals("17,5", vm.uiState.value.field(LinkField.TX_POWER).text)
    }

    @Test
    fun balanceDelEnlaceYNivelPrevisto() = runTest {
        val vm = setup().vm
        vm.onDistanceUnitChange(DistanceUnit.KILOMETERS)
        vm.onDistanceChange("1")

        val s = vm.uiState.value
        assertNotNull(s.result)
        assertEquals(LinkLevel.SOLID, s.result!!.level)
        assertEquals("−71,7 dBm", s.budget.single { it.label == "Potencia recibida (Prx)" }.value)
        assertEquals("+59,8 dB", s.budget.last().value)
        assertEquals("−0,0 dB", s.budget.single { it.label == "Pérdida en cables" }.value)
        assertEquals(LinkSection.entries, s.sections.map { it.section })
    }

    // −0,04 dB se redondea a 0,0: no lleva signo menos
    @Test
    fun elSignoNoAparecePorUnRedondeoACero() = runTest {
        val vm = setup().vm
        vm.onDistanceUnitChange(DistanceUnit.KILOMETERS)
        vm.onDistanceChange("1")
        vm.onFieldChange(LinkField.TX_ANTENNA_GAIN, "-0,04")

        assertEquals("0,0 dBi", vm.uiState.value.budget.single { it.label == "Ganancia de antenas" }.value)
    }
}
