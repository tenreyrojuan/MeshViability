package com.example.meshviability.ui.messaging

import com.example.meshviability.data.transport.RadioDevice
import com.example.meshviability.data.transport.ScanResult
import com.example.meshviability.domain.entities.MessageStatus
import com.example.meshviability.domain.link.LinkLevel
import com.example.meshviability.ui.TestScanner
import com.example.meshviability.ui.TestSession
import kotlinx.coroutines.CompletableDeferred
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
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class MessagingViewModelTest {

    private val nodoB = RadioDevice("fake", "Nodo B")

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.viewModel(
        session: TestSession = TestSession(backgroundScope),
        scanner: TestScanner = TestScanner { ScanResult(listOf(nodoB), emptyList()) },
        utcOffsetMsAt: (Long) -> Long = { 0L },
    ) = MessagingViewModel(session.repository, session.settings, scanner, utcOffsetMsAt)

    @Test
    fun conectarYEnviarUnicastAlNodoB() = runTest {
        val session = TestSession(backgroundScope)
        val vm = viewModel(session)

        vm.scan()
        runCurrent()
        assertEquals(listOf(nodoB), vm.uiState.value.devices)

        vm.connect(nodoB)
        runCurrent()
        val conectado = vm.uiState.value
        assertTrue(conectado.isConnected)
        assertEquals("Conectado", conectado.statusText)
        assertEquals(0x5678, conectado.destination)
        assertEquals("2.6.11.fake", conectado.firmwareVersion)

        vm.onDraftChange("hola B")
        assertTrue(vm.uiState.value.canSend)
        vm.send()
        runCurrent()

        val msg = vm.uiState.value.messages.single()
        assertTrue(msg.mine)
        assertEquals("Nodo B", msg.toLabel)
        assertEquals(MessageStatus.PENDING, msg.status)
        assertEquals("Pendiente", msg.statusLabel)
        assertEquals("", vm.uiState.value.draft)
        assertEquals(0x5678, session.fake.sent.last().packet!!.to)
    }

    @Test
    fun loQueSeEscribeMientrasSeEnviaNoSeBorra() = runTest {
        val session = TestSession(backgroundScope)
        val vm = viewModel(session)
        vm.connect(nodoB)
        runCurrent()

        // el envío queda colgado hasta que completemos el deferred
        val escribiendo = CompletableDeferred<Unit>()
        session.fake.holdPacketSends = escribiendo
        vm.onDraftChange("hola B")
        vm.send()
        runCurrent()

        // mientras el envío está en curso, el usuario sigue escribiendo
        vm.onDraftChange("hola B, segundo mensaje")
        escribiendo.complete(Unit)
        runCurrent()

        assertEquals("hola B, segundo mensaje", vm.uiState.value.draft)
        assertEquals(1, vm.uiState.value.messages.size)
    }

    @Test
    fun laBurbujaMuestraLaHoraDeRelojEnLaZonaDelDispositivo() = runTest {
        // TestSession fija la hora en 5 s después de la medianoche UTC del 1/1/1970
        val argentina = -3 * 60 * 60 * 1000L
        val session = TestSession(backgroundScope)
        val vm = viewModel(session, utcOffsetMsAt = { argentina })
        vm.connect(nodoB)
        runCurrent()

        session.pushText("hola")
        runCurrent()

        assertEquals("21:00", vm.uiState.value.messages.single().time)
    }

    @Test
    fun enviarSinConexionMuestraError() = runTest {
        val vm = viewModel()
        vm.onDraftChange("hola")
        vm.send()
        runCurrent()

        assertFalse(vm.uiState.value.canSend)
        assertEquals("Nodo desconectado: conectate antes de enviar", vm.uiState.value.error)
    }

    @Test
    fun permisoDenegadoAlBuscarNodos() = runTest {
        val vm = viewModel(scanner = TestScanner { ScanResult(listOf(nodoB), listOf("Falta el permiso de Bluetooth")) })
        vm.scan()
        runCurrent()

        assertEquals(listOf(nodoB), vm.uiState.value.devices)
        assertEquals("Falta el permiso de Bluetooth", vm.uiState.value.error)
        assertFalse(vm.uiState.value.isBusy)
    }

    @Test
    fun puertoNoDisponibleAlConectar() = runTest {
        val vm = viewModel(TestSession(backgroundScope, connectError = "Puerto USB no disponible"))
        vm.connect(nodoB)
        runCurrent()

        assertEquals("Error de conexión", vm.uiState.value.statusText)
        assertEquals("Puerto USB no disponible", vm.uiState.value.detailText)
        assertEquals(ConnectionKind.ERROR, vm.uiState.value.connection)
        assertFalse(vm.uiState.value.isConnected)
    }

    @Test
    fun mensajeDirectoEsValidoYRetransmitidoNo() = runTest {
        val session = TestSession(backgroundScope)
        val vm = viewModel(session)
        vm.connect(nodoB)
        runCurrent()

        session.pushText("directo", hopStart = 3, hopLimit = 3)
        session.pushText("repetido", hopStart = 3, hopLimit = 2)
        runCurrent()

        val (directo, repetido) = vm.uiState.value.messages
        assertTrue(directo.validForMeasurement)
        assertEquals("RSSI -95 dBm · SNR 4,0 dB · directo", directo.signal)
        assertEquals(LinkLevel.SOLID, directo.level)
        assertEquals("RSSI -95 dBm · SNR 4,0 dB · 1 salto", repetido.signal)
        assertEquals(null, repetido.level)
        assertFalse(repetido.validForMeasurement)
        assertNotNull(repetido.validityNote)
        assertTrue(repetido.validityNote!!.startsWith("No válido para medición"))
    }

    @Test
    fun broadcastSeOfreceComoOpcion() = runTest {
        val vm = viewModel()
        vm.connect(nodoB)
        runCurrent()

        assertEquals(listOf(0x5678, -1), vm.uiState.value.destinations.map { it.num })
        vm.onDestinationSelected(-1)
        assertEquals(-1, vm.uiState.value.destination)
    }

    @Test
    fun elegirUnDestinoFijaElNodoBPeroElBroadcastNo() = runTest {
        val session = TestSession(backgroundScope)
        val vm = viewModel(session)
        vm.connect(nodoB)
        runCurrent()

        vm.onDestinationSelected(0x5678)
        assertEquals(0x5678, session.settings.peerNode.value)
        vm.onDestinationSelected(-1)
        assertEquals(0x5678, session.settings.peerNode.value)
    }
}
