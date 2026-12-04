package com.example.meshviability.ui.measurement

import com.example.meshviability.domain.link.DistanceUnit
import com.example.meshviability.domain.link.LinkLevel
import com.example.meshviability.domain.link.ModemPreset
import com.example.meshviability.ui.TestSession
import org.meshtastic.proto.Config
import org.meshtastic.proto.FromRadio
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class MeasurementViewModelTest {

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private suspend fun TestScope.connected(): Pair<TestSession, MeasurementViewModel> {
        val session = TestSession(backgroundScope)
        val vm = MeasurementViewModel(session.repository, session.settings, sessionStartMs = 0L)
        session.repository.connect("fake")
        runCurrent()
        return session to vm
    }

    // RSSI −95, SNR 4 a 1 km: márgenes 36,5 y 21,5; se esperaban −71,7 dBm
    @Test
    fun medicionDirectaConSemaforoYComparacion() = runTest {
        val (session, vm) = connected()
        vm.onDistanceUnitChange(DistanceUnit.KILOMETERS)
        vm.onDistanceChange("1")
        session.pushText("hola", rssi = -95, snr = 4f)
        runCurrent()

        val row = vm.uiState.value.rows.single()
        assertEquals("Nodo B", row.fromLabel)
        assertEquals("36,5 dB", row.rssiMargin)
        assertEquals("21,5 dB", row.snrMargin)
        assertEquals("21,5 dB", row.worstMargin)
        assertEquals(LinkLevel.SOLID, row.level)
        assertEquals("Sólido", row.levelLabel)
        assertEquals("-71,7 dBm", row.expectedRssi)
        assertEquals("23,3 dB", row.extraLoss)
        assertEquals("Sólido", vm.uiState.value.overallLevelLabel)
        assertEquals("1 medición válida · 0 descartadas", vm.uiState.value.overallCaption)
        val bar = vm.uiState.value.chart.single()
        assertEquals(LinkLevel.SOLID, bar.level)
        assertEquals(21.5, bar.marginDb, 0.1)
    }

    @Test
    fun sinDistanciaNoSeCalculaLaPerdidaExtra() = runTest {
        val (session, vm) = connected()
        session.pushText("hola", rssi = -95, snr = 4f)
        runCurrent()

        val s = vm.uiState.value
        val row = s.rows.single()
        assertNull(row.expectedRssi)
        assertNull(row.extraLoss)
        assertEquals("Ingresá la distancia para comparar", row.comparisonNote)
        assertNull(s.averageExtraLoss)
        assertEquals("Ingresá la distancia para comparar", s.extraLossNote)
        // el margen y el semáforo no dependen de la distancia
        assertEquals("21,5 dB", row.worstMargin)
        assertEquals("Sólido", s.overallLevelLabel)
    }

    // a 1 km se esperan −71,7 dBm: medir −60 dBm es imposible en espacio libre
    @Test
    fun perdidaExtraNegativaSeMuestraComoAdvertencia() = runTest {
        val (session, vm) = connected()
        vm.onDistanceUnitChange(DistanceUnit.KILOMETERS)
        vm.onDistanceChange("1")
        session.pushText("hola", rssi = -60, snr = 8f)
        runCurrent()

        val s = vm.uiState.value
        val row = s.rows.single()
        assertNull(row.extraLoss)
        assertEquals(BETTER_THAN_FREE_SPACE, row.comparisonNote)
        assertNull(s.averageExtraLoss)
        assertTrue(BETTER_THAN_FREE_SPACE in s.warnings)
    }

    // SF11, RSSI −25 dBm y SNR 6 dB: margen por SNR 23,5 dB (Sólido), pero los nodos están casi pegados
    @Test
    fun senalMuyFuerteAvisaQueElSnrNoRepresentaElAlcance() = runTest {
        val (session, vm) = connected()
        session.pushText("cerca", rssi = -25, snr = 6f)
        runCurrent()

        val s = vm.uiState.value
        val row = s.rows.single()
        assertEquals("23,5 dB", row.snrMargin)
        assertEquals("106,5 dB", row.rssiMargin)
        assertEquals(LinkLevel.SOLID, row.level)
        assertEquals(STRONG_SIGNAL_NOTE, row.strongSignalNote)
        assertTrue(s.warnings.any { it.contains(STRONG_SIGNAL_NOTE) })
    }

    // el nodo pasa de Long Fast a Medium Fast: lo medido antes no se mezcla con lo nuevo
    @Test
    fun medicionesDeOtroPresetNoSeMezclan() = runTest {
        val (session, vm) = connected()
        session.pushText("con long fast")
        runCurrent()
        assertEquals("Long Fast", vm.uiState.value.rows.single().presetLabel)

        session.fake.push(
            FromRadio(config = Config(lora = Config.LoRaConfig(use_preset = true, modem_preset = Config.LoRaConfig.ModemPreset.MEDIUM_FAST))),
        )
        session.pushText("con medium fast")
        runCurrent()

        val s = vm.uiState.value
        assertEquals(ModemPreset.MEDIUM_FAST, session.settings.parameters.value.preset)
        assertEquals("Medium Fast", s.rows.single().presetLabel)
        assertEquals(1, s.discarded)
        assertTrue(s.warnings.any { it.startsWith("Hay 1 medición con otro preset (Long Fast)") })
    }

    @Test
    fun muestraConQuePresetYFrecuenciaSeCalcula() = runTest {
        val (_, vm) = connected()
        val s = vm.uiState.value
        assertEquals("Informado por el nodo", s.presetSource)
        assertEquals("Cálculo con Long Fast (SF11 · 250 kHz) a 915 MHz · estimada por la región del nodo (canal central)", s.radioSummary)
    }

    @Test
    fun laDistanciaSeComparteConPrediccion() = runTest {
        val (session, vm) = connected()
        vm.onDistanceChange("300")
        assertEquals(0.3, session.settings.parameters.value.distanceKm!!, 1e-9)
        assertEquals("300", vm.uiState.value.distance.text)
        assertEquals("vs. espacio libre a 300 m", vm.uiState.value.extraLossNote)
    }

    @Test
    fun retransmitidosYSinSaltosSeDescartan() = runTest {
        val (session, vm) = connected()
        session.pushText("repetido", hopStart = 3, hopLimit = 1)
        session.pushText("viejo", hopStart = 0, hopLimit = 0)
        runCurrent()

        assertTrue(vm.uiState.value.rows.isEmpty())
        assertEquals(2, vm.uiState.value.discarded)

        vm.onAcceptUnknownHopsChange(true)
        assertEquals(1, vm.uiState.value.rows.size)
        assertEquals(1, vm.uiState.value.discarded)
    }

    @Test
    fun soloCuentanLasMedicionesDelNodoB() = runTest {
        val (session, vm) = connected()
        session.pushText("hola")
        session.pushText("ajeno", from = 0x9999)
        runCurrent()

        assertEquals(1, vm.uiState.value.rows.size)
        assertEquals(1, vm.uiState.value.discarded)
        assertEquals("Nodo B", vm.uiState.value.peerLabel)
    }

    // el otro nodo solo confirma y no contesta: su ACK igual mide el enlace
    @Test
    fun elAckDelNodoBCuentaComoMedicion() = runTest {
        val (session, vm) = connected()
        session.repository.sendText("hola B", to = 0x5678)
        val id = session.repository.messages.value.single().id
        session.pushAck(id, rssi = -95, snr = 4f)
        runCurrent()

        val row = vm.uiState.value.rows.single()
        assertEquals("Nodo B (ACK)", row.fromLabel)
        assertEquals("21,5 dB", row.worstMargin)
        assertEquals(0, vm.uiState.value.discarded)
    }

    @Test
    fun sinMedicionesValidasDiceCuantasSeDescartaron() = runTest {
        val (session, vm) = connected()
        session.pushText("repetido", hopStart = 3, hopLimit = 1)
        runCurrent()

        assertEquals("Todavía no hay mediciones válidas · 1 descartada", vm.uiState.value.overallCaption)
    }

    @Test
    fun elUmbralDeSolidoEsConfigurable() = runTest {
        val (session, vm) = connected()
        session.pushText("hola", rssi = -95, snr = 4f)
        runCurrent()

        vm.onThresholdChange(ThresholdField.SOLID, "25")
        assertEquals(LinkLevel.ACCEPTABLE, vm.uiState.value.rows.single().level)
    }

    @Test
    fun umbralesDesordenadosSeRechazan() = runTest {
        val (session, vm) = connected()
        vm.onThresholdChange(ThresholdField.ACCEPTABLE, "30")

        val s = vm.uiState.value
        assertNotNull(s.thresholdError)
        assertTrue(s.thresholdFields.single { it.field == ThresholdField.ACCEPTABLE }.isError)
        assertEquals(10.0, session.settings.thresholds.value.acceptableDb)
    }

    @Test
    fun exportarLaSesionComoCsv() = runTest {
        val (session, vm) = connected()
        session.pushText("hola")
        runCurrent()

        val lines = vm.exportCsv().trimEnd().split("\r\n")
        assertEquals(2, lines.size)
        assertTrue(lines[1].contains("Nodo B"))
        assertEquals("CSV copiado al portapapeles. Mensajes: 1", vm.uiState.value.exportNotice)
    }

    // el aviso cuenta mensajes viejos: un mensaje nuevo lo borra
    @Test
    fun elAvisoDeExportacionSeLimpiaConUnMensajeNuevo() = runTest {
        val (session, vm) = connected()
        session.pushText("hola")
        runCurrent()
        vm.exportCsv()
        assertEquals("CSV copiado al portapapeles. Mensajes: 1", vm.uiState.value.exportNotice)

        session.pushText("otro")
        runCurrent()
        assertNull(vm.uiState.value.exportNotice)
    }

    // el error de un umbral no se borra al editar el otro, aunque ese otro sea válido
    @Test
    fun elErrorDeUnUmbralSigueHastaQueSeCorrijaElPar() = runTest {
        val (_, vm) = connected()
        vm.onThresholdChange(ThresholdField.ACCEPTABLE, "30")
        vm.onThresholdChange(ThresholdField.SOLID, "28")

        val s = vm.uiState.value
        assertNotNull(s.thresholdError)
        assertTrue(s.thresholdFields.single { it.field == ThresholdField.ACCEPTABLE }.isError)
        assertTrue(s.thresholdFields.single { it.field == ThresholdField.SOLID }.isError)
    }

    @Test
    fun alCorregirElParSeLimpiaElError() = runTest {
        val (session, vm) = connected()
        vm.onThresholdChange(ThresholdField.ACCEPTABLE, "30")
        vm.onThresholdChange(ThresholdField.SOLID, "35")

        val s = vm.uiState.value
        assertNull(s.thresholdError)
        assertTrue(s.thresholdFields.none { it.isError })
        assertEquals(35.0, session.settings.thresholds.value.solidDb)
        assertEquals(30.0, session.settings.thresholds.value.acceptableDb)
    }
}
