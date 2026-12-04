package com.example.meshviability.data.repository

import com.example.meshviability.data.log.MeshLog
import com.example.meshviability.data.protocol.MeshProtocolClient
import com.example.meshviability.data.transport.FakeTransport
import com.example.meshviability.domain.entities.MessageStatus
import com.example.meshviability.domain.link.ModemPreset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okio.ByteString.Companion.encodeUtf8
import org.meshtastic.proto.Data
import org.meshtastic.proto.FromRadio
import org.meshtastic.proto.MeshPacket
import org.meshtastic.proto.PortNum
import org.meshtastic.proto.Routing
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MeshRepositoryTest {

    // simula un paquete que llega desde la malla
    // eliminar en el futuro (cuando tengamos las placas)
    // hop_limit = 3 es directo (sale con 3 y llega con 3); uno menor es retransmitido
    private fun paquete(
        portnum: PortNum,
        texto: String,
        from: Int = 0x5678,
        hopLimit: Int = 3,
        viaMqtt: Boolean = false,
    ) = FromRadio(
        packet = MeshPacket(
            from = from,
            to = -1,
            id = 77,
            rx_rssi = -95,
            rx_snr = 4.25f,
            hop_start = 3,
            hop_limit = hopLimit,
            via_mqtt = viaMqtt,
            decoded = Data(portnum = portnum, payload = texto.encodeUtf8()),
        ),
    )

    // simulacion de confirmacion. Esto entregaria el nodo
    // remover en el futuro.
    // es para hacer prubeas
    private fun confirmacion(requestId: Int, error: Routing.Error = Routing.Error.NONE, from: Int = 0x1234)
            = FromRadio(
        packet = MeshPacket(
            from = from,
            to = 0x1234,
            decoded = Data(
                portnum = PortNum.ROUTING_APP,
                request_id = requestId,
                payload = Routing(error_reason = error).encodeByteString(),
            ),
        ),
    )

    @Test
    fun mensajeRecibidoApareceEnLaLista() = runTest {
        val fake = FakeTransport()
        val repo = MeshRepository(MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L })
        repo.connect("fake")
        runCurrent()

        fake.push(paquete(PortNum.TEXT_MESSAGE_APP, "hola desde B"))
        runCurrent()

        val msg = repo.messages.value.single()
        assertEquals("hola desde B", msg.content)
        assertEquals(0x5678, msg.fromNodeId)
        assertEquals(1000L, msg.timeStampMs)
        assertEquals(-95f, msg.signalQuality!!.rssiDbm)
        assertEquals(0, msg.signalQuality!!.hops)   // llegó directo
    }

    @Test
    fun mensajeEnviadoQuedaPendiente() = runTest {
        val fake = FakeTransport()
        val repo = MeshRepository(MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L })
        repo.connect("fake")
        runCurrent()

        repo.sendText("hola malla")

        val msg = repo.messages.value.single()
        assertEquals("hola malla", msg.content)
        assertEquals(0x1234, msg.fromNodeId)          // el número del nodo falso
        assertEquals(MessageStatus.PENDING, msg.status)
        assertEquals(fake.sent.last().packet!!.id, msg.id)
        assertNull(msg.signalQuality)
    }

    @Test
    fun paquetesQueNoSonTextoSeIgnoran() = runTest {
        val fake = FakeTransport()
        val repo = MeshRepository(MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L })
        repo.connect("fake")
        runCurrent()

        fake.push(paquete(PortNum.POSITION_APP, "no soy texto"))
        runCurrent()

        assertTrue(repo.messages.value.isEmpty())
    }

    // el nodo puede re-enviar paquetes ya recibidos (por ejemplo tras reconectar): no se duplican
    @Test
    fun mensajeRepetidoSeIgnora() = runTest {
        val fake = FakeTransport()
        val repo = MeshRepository(MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L })
        repo.connect("fake")
        runCurrent()

        fake.push(paquete(PortNum.TEXT_MESSAGE_APP, "hola desde B"))
        fake.push(paquete(PortNum.TEXT_MESSAGE_APP, "hola desde B"))
        runCurrent()

        assertEquals(1, repo.messages.value.size)
    }

    // mismo id pero de otro nodo no es el mismo mensaje
    @Test
    fun mismoIdDeOtroNodoNoEsRepetido() = runTest {
        val fake = FakeTransport()
        val repo = MeshRepository(MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L })
        repo.connect("fake")
        runCurrent()

        fake.push(paquete(PortNum.TEXT_MESSAGE_APP, "hola desde B"))
        fake.push(paquete(PortNum.TEXT_MESSAGE_APP, "hola desde C", from = 0x9999))
        runCurrent()

        assertEquals(2, repo.messages.value.size)
    }

    // la misma radiodifusión puede llegar por dos caminos: la medición que vale es la directa
    @Test
    fun copiaDirectaReemplazaLaMedicionRetransmitida() = runTest {
        val fake = FakeTransport()
        val repo = MeshRepository(MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L })
        repo.connect("fake")
        runCurrent()

        fake.push(paquete(PortNum.TEXT_MESSAGE_APP, "hola desde B", hopLimit = 1))
        runCurrent()
        assertEquals(2, repo.messages.value.single().signalQuality!!.hops)

        fake.push(paquete(PortNum.TEXT_MESSAGE_APP, "hola desde B"))
        runCurrent()

        val msg = repo.messages.value.single()
        assertEquals(0, msg.signalQuality!!.hops)
        assertEquals(ModemPreset.LONG_FAST, msg.signalQuality!!.preset)
    }

    @Test
    fun copiaRetransmitidaNoPisaLaMedicionDirecta() = runTest {
        val fake = FakeTransport()
        val repo = MeshRepository(MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L })
        repo.connect("fake")
        runCurrent()

        fake.push(paquete(PortNum.TEXT_MESSAGE_APP, "hola desde B"))
        runCurrent()
        fake.push(paquete(PortNum.TEXT_MESSAGE_APP, "hola desde B", hopLimit = 1))
        runCurrent()

        val msg = repo.messages.value.single()
        assertEquals(0, msg.signalQuality!!.hops)
    }

    // una copia por MQTT no es directa aunque tenga 0 saltos: no reemplaza a la de radio
    @Test
    fun copiaPorMqttNoPisaLaDirectaNiReemplazaLaRetransmitida() = runTest {
        val fake = FakeTransport()
        val repo = MeshRepository(MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L })
        repo.connect("fake")
        runCurrent()

        fake.push(paquete(PortNum.TEXT_MESSAGE_APP, "hola desde B", hopLimit = 1))
        runCurrent()
        fake.push(paquete(PortNum.TEXT_MESSAGE_APP, "hola desde B", viaMqtt = true))
        runCurrent()

        val msg = repo.messages.value.single()
        assertEquals(2, msg.signalQuality!!.hops)
        assertEquals(false, msg.signalQuality!!.viaMqtt)
    }

    @Test
    fun copiasRetransmitidasRepetidasNoDuplicanElMensaje() = runTest {
        val fake = FakeTransport()
        val repo = MeshRepository(MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L })
        repo.connect("fake")
        runCurrent()

        fake.push(paquete(PortNum.TEXT_MESSAGE_APP, "hola desde B", hopLimit = 1))
        fake.push(paquete(PortNum.TEXT_MESSAGE_APP, "hola desde B", hopLimit = 1))
        runCurrent()

        assertEquals(1, repo.messages.value.size)
        assertEquals(2, repo.messages.value.single().signalQuality!!.hops)
    }

    @Test
    fun ackMarcaElMensajeComoEntregado() = runTest {
        val fake = FakeTransport()
        val repo = MeshRepository(MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L })
        repo.connect("fake")
        runCurrent()

        repo.sendText("hola malla")
        val id = repo.messages.value.single().id

        fake.push(confirmacion(requestId = id))
        runCurrent()

        assertEquals(MessageStatus.DELIVERED, repo.messages.value.single().status)
    }

    @Test
    fun nakPorReintentosAgotadosMarcaFallido() = runTest {
        val fake = FakeTransport()
        val repo = MeshRepository(MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L })
        repo.connect("fake")
        runCurrent()

        repo.sendText("hola malla")
        val id = repo.messages.value.single().id

        fake.push(confirmacion(requestId = id, error = Routing.Error.MAX_RETRANSMIT))
        runCurrent()

        assertEquals(MessageStatus.FAILED, repo.messages.value.single().status)
    }

    @Test
    fun errorQueImpideLaEntregaMarcaElMensajeComoFallido() = runTest {
        val fake = FakeTransport()
        val repo = MeshRepository(MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L })
        repo.connect("fake")
        runCurrent()

        repo.sendText("hola malla")
        val id = repo.messages.value.single().id

        fake.push(confirmacion(requestId = id, error = Routing.Error.NO_CHANNEL))
        runCurrent()

        assertEquals(MessageStatus.FAILED, repo.messages.value.single().status)
    }

    // la carrera del problema: el timeout de nuestro nodo gana al ACK del destinatario, que llega tarde
    @Test
    fun ackTardioDelDestinatarioGanaAlTimeout() = runTest {
        val fake = FakeTransport()
        val repo = MeshRepository(MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L })
        repo.connect("fake")
        runCurrent()

        repo.sendText("hola B", to = 0x5678)
        val id = repo.messages.value.single().id

        fake.push(confirmacion(requestId = id, error = Routing.Error.MAX_RETRANSMIT, from = 0x1234))
        runCurrent()
        assertEquals(MessageStatus.FAILED, repo.messages.value.single().status)

        fake.push(confirmacion(requestId = id, from = 0x5678))
        runCurrent()
        assertEquals(MessageStatus.DELIVERED, repo.messages.value.single().status)
    }

    @Test
    fun unErrorNoPisaUnaEntregaConfirmada() = runTest {
        val fake = FakeTransport()
        val repo = MeshRepository(MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L })
        repo.connect("fake")
        runCurrent()

        repo.sendText("hola B", to = 0x5678)
        val id = repo.messages.value.single().id

        fake.push(confirmacion(requestId = id, from = 0x5678))
        fake.push(confirmacion(requestId = id, error = Routing.Error.MAX_RETRANSMIT, from = 0x1234))
        runCurrent()

        assertEquals(MessageStatus.DELIVERED, repo.messages.value.single().status)
    }

    // la otra carrera: la confirmación llega mientras send() todavía está escribiendo al nodo
    @Test
    fun confirmacionQueLlegaDuranteElEnvioNoSePierde() = runTest {
        val fake = FakeTransport()
        val repo = MeshRepository(MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L })
        repo.connect("fake")
        runCurrent()

        val escribiendo = CompletableDeferred<Unit>()
        fake.holdPacketSends = escribiendo
        launch { repo.sendText("hola B", to = 0x5678) }
        runCurrent()                                   // send() quedó suspendido

        fake.push(confirmacion(requestId = fake.sent.last().packet!!.id, from = 0x5678))
        runCurrent()                                   // el ACK se procesa antes de que send() vuelva
        escribiendo.complete(Unit)
        runCurrent()

        assertEquals(MessageStatus.DELIVERED, repo.messages.value.single().status)
    }

    // el ACK llegó durante el envío y después la escritura falla: una entrega confirmada no vuelve a fallida
    @Test
    fun siLaEscrituraFallaDespuesDeUnAckElMensajeQuedaEntregado() = runTest {
        val fake = FakeTransport()
        val repo = MeshRepository(MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L })
        repo.connect("fake")
        runCurrent()

        val escribiendo = CompletableDeferred<Unit>()
        fake.holdPacketSends = escribiendo
        launch { runCatching { repo.sendText("hola B", to = 0x5678) } }
        runCurrent()

        fake.push(confirmacion(requestId = fake.sent.last().packet!!.id, from = 0x5678))
        runCurrent()
        escribiendo.completeExceptionally(IllegalStateException("Puerto USB desconectado"))
        runCurrent()

        assertEquals(MessageStatus.DELIVERED, repo.messages.value.single().status)
    }

    @Test
    fun siNoSePuedeEscribirAlNodoElMensajeFalla() = runTest {
        val fake = FakeTransport()
        val repo = MeshRepository(MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L })
        repo.connect("fake")
        runCurrent()

        val escribiendo = CompletableDeferred<Unit>()
        fake.holdPacketSends = escribiendo
        escribiendo.completeExceptionally(IllegalStateException("Puerto USB desconectado"))

        val error = assertFailsWith<IllegalStateException> { repo.sendText("hola B", to = 0x5678) }
        assertEquals("Puerto USB desconectado", error.message)
        assertEquals(MessageStatus.FAILED, repo.messages.value.single().status)
    }

    @Test
    fun ackDeOtroMensajeNoCambiaNada() = runTest {
        val fake = FakeTransport()
        val repo = MeshRepository(MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L })
        repo.connect("fake")
        runCurrent()

        repo.sendText("hola malla")
        val id = repo.messages.value.single().id

        fake.push(confirmacion(requestId = id + 1))
        runCurrent()

        assertEquals(MessageStatus.PENDING, repo.messages.value.single().status)
    }

    @Test
    fun pendientesFallanAlPerderLaConexion() = runTest {
        val fake = FakeTransport()
        val repo = MeshRepository(MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L })
        repo.connect("fake")
        runCurrent()

        repo.sendText("hola malla")

        fake.drop()
        runCurrent()

        assertEquals(MessageStatus.FAILED, repo.messages.value.single().status)
    }

    @Test
    fun reconectarAlMismoNodoConservaElHistorial() = runTest {
        val fake = FakeTransport()
        val repo = MeshRepository(MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L })
        repo.connect("fake")
        runCurrent()

        repo.sendText("hola malla")

        fake.drop()
        runCurrent()

        repo.connect("fake")
        runCurrent()

        assertEquals(1, repo.messages.value.size)
        assertEquals("hola malla", repo.messages.value.single().content)
    }

    @Test
    fun sinRespuestaElTimeoutDeLaAppMarcaFallido() = runTest {
        val fake = FakeTransport()
        val repo = MeshRepository(
            MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L },
            ackTimeoutMs = 10_000L,
        )
        repo.connect("fake")
        runCurrent()

        repo.sendText("hola malla")

        advanceTimeBy(9_999)
        runCurrent()
        assertEquals(MessageStatus.PENDING, repo.messages.value.single().status)

        advanceTimeBy(2)
        runCurrent()
        assertEquals(MessageStatus.FAILED, repo.messages.value.single().status)
    }

    @Test
    fun ackTardioDespuesDelTimeoutDeLaAppMarcaEntregado() = runTest {
        val fake = FakeTransport()
        val repo = MeshRepository(
            MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L },
            ackTimeoutMs = 10_000L,
        )
        repo.connect("fake")
        runCurrent()

        repo.sendText("hola B", to = 0x5678)
        val id = repo.messages.value.single().id

        advanceTimeBy(10_001)
        runCurrent()
        assertEquals(MessageStatus.FAILED, repo.messages.value.single().status)

        fake.push(confirmacion(requestId = id, from = 0x5678))
        runCurrent()
        assertEquals(MessageStatus.DELIVERED, repo.messages.value.single().status)
    }

    @Test
    fun elAckAntesDelTimeoutNoSeVuelveFallido() = runTest {
        val fake = FakeTransport()
        val repo = MeshRepository(MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L })
        repo.connect("fake")
        runCurrent()

        repo.sendText("hola B", to = 0x5678)
        val id = repo.messages.value.single().id

        fake.push(confirmacion(requestId = id, from = 0x5678))
        runCurrent()

        advanceTimeBy(MeshRepository.ACK_TIMEOUT_MS + 1)
        runCurrent()

        assertEquals(MessageStatus.DELIVERED, repo.messages.value.single().status)
    }

    @Test
    fun unaEntregaConfirmadaNoCambiaAlDesconectar() = runTest {
        val fake = FakeTransport()
        val repo = MeshRepository(MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L })
        repo.connect("fake")
        runCurrent()

        repo.sendText("hola B", to = 0x5678)
        val id = repo.messages.value.single().id
        fake.push(confirmacion(requestId = id, from = 0x5678))
        runCurrent()

        fake.drop("Bluetooth apagado")
        runCurrent()

        assertEquals(MessageStatus.DELIVERED, repo.messages.value.single().status)
    }

    @Test
    fun laConfiguracionLoraLlegaEnElHandshake() = runTest {
        val fake = FakeTransport()
        val repo = MeshRepository(MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L })
        repo.connect("fake")
        runCurrent()

        val settings = repo.loraSettings.value
        assertEquals(ModemPreset.LONG_FAST, settings!!.preset)
        assertEquals(20, settings!!.txPowerDbm)
    }

    // desconectado, la config que quedó ya no manda: la UI vuelve a modo manual
    @Test
    fun sinConexionNoHayConfiguracionDelNodo() = runTest {
        val fake = FakeTransport()
        val repo = MeshRepository(MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L })
        repo.connect("fake")
        runCurrent()
        assertEquals(ModemPreset.LONG_FAST, repo.loraSettings.value?.preset)

        fake.drop()
        runCurrent()

        assertNull(repo.loraSettings.value)
    }

    @Test
    fun cadaMedicionGuardaElPresetConElQueLlego() = runTest {
        val fake = FakeTransport()
        val repo = MeshRepository(MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L })
        repo.connect("fake")
        runCurrent()

        fake.push(paquete(PortNum.TEXT_MESSAGE_APP, "hola"))
        runCurrent()

        assertEquals(ModemPreset.LONG_FAST, repo.messages.value.single().signalQuality!!.preset)
    }

    @Test
    fun unicastSeConfirmaConElAckDelDestinatario() = runTest {
        val fake = FakeTransport()
        val repo = MeshRepository(MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L })
        repo.connect("fake")
        runCurrent()

        repo.sendText("hola B", to = 0x5678)
        val msg = repo.messages.value.single()
        assertEquals(0x5678, msg.toNodeId)

        fake.push(confirmacion(requestId = msg.id, from = 0x1234))
        runCurrent()
        assertEquals(MessageStatus.PENDING, repo.messages.value.single().status)

        fake.push(confirmacion(requestId = msg.id, from = 0x5678))
        runCurrent()
        assertEquals(MessageStatus.DELIVERED, repo.messages.value.single().status)
    }

    @Test
    fun elAckDelDestinatarioGuardaSuSenal() = runTest {
        val fake = FakeTransport()
        val repo = MeshRepository(MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L })
        repo.connect("fake")
        runCurrent()

        repo.sendText("hola B", to = 0x5678)
        val id = repo.messages.value.single().id
        // primero el de nuestro nodo (no pasó por la radio), después el de B por radio
        fake.push(confirmacion(requestId = id, from = 0x1234))
        runCurrent()
        assertNull(repo.messages.value.single().ackSignal)

        val ackDeB = confirmacion(requestId = id, from = 0x5678)
        fake.push(ackDeB.copy(packet = ackDeB.packet!!.copy(rx_rssi = -90, rx_snr = 5.5f, hop_start = 2, hop_limit = 2)))
        runCurrent()

        val signal = repo.messages.value.single().ackSignal!!
        assertEquals(-90f, signal.rssiDbm)
        assertEquals(5.5f, signal.snrDb)
        assertEquals(0, signal.hops)
        // un mensaje propio no tiene señal propia: solo la del ACK
        assertNull(repo.messages.value.single().signalQuality)
    }

    // el ACK de B llega retransmitido y después directo: la señal que queda es la directa
    @Test
    fun elAckDirectoDelDestinatarioReemplazaSuSenalRetransmitida() = runTest {
        val fake = FakeTransport()
        val repo = MeshRepository(MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L })
        repo.connect("fake")
        runCurrent()

        repo.sendText("hola B", to = 0x5678)
        val id = repo.messages.value.single().id
        val ackDeB = confirmacion(requestId = id, from = 0x5678)
        fake.push(ackDeB.copy(packet = ackDeB.packet!!.copy(rx_rssi = -100, rx_snr = 2f, hop_start = 2, hop_limit = 1)))
        runCurrent()
        assertEquals(1, repo.messages.value.single().ackSignal!!.hops)

        fake.push(ackDeB.copy(packet = ackDeB.packet!!.copy(rx_rssi = -90, rx_snr = 5.5f, hop_start = 2, hop_limit = 2)))
        runCurrent()

        val signal = repo.messages.value.single().ackSignal!!
        assertEquals(-90f, signal.rssiDbm)
        assertEquals(0, signal.hops)
    }

    // al revés: la directa llega primero y la retransmitida después no la pisa
    @Test
    fun elAckRetransmitidoNoPisaLaSenalDirectaDelDestinatario() = runTest {
        val fake = FakeTransport()
        val repo = MeshRepository(MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L })
        repo.connect("fake")
        runCurrent()

        repo.sendText("hola B", to = 0x5678)
        val id = repo.messages.value.single().id
        val ackDeB = confirmacion(requestId = id, from = 0x5678)
        fake.push(ackDeB.copy(packet = ackDeB.packet!!.copy(rx_rssi = -90, rx_snr = 5.5f, hop_start = 2, hop_limit = 2)))
        runCurrent()
        fake.push(ackDeB.copy(packet = ackDeB.packet!!.copy(rx_rssi = -100, rx_snr = 2f, hop_start = 2, hop_limit = 1)))
        runCurrent()

        val signal = repo.messages.value.single().ackSignal!!
        assertEquals(-90f, signal.rssiDbm)
        assertEquals(0, signal.hops)
    }

    @Test
    fun unicastFallaAunqueElErrorLoInformeNuestroNodo() = runTest {
        val fake = FakeTransport()
        val repo = MeshRepository(MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L })
        repo.connect("fake")
        runCurrent()

        repo.sendText("hola B", to = 0x5678)
        val id = repo.messages.value.single().id
        fake.push(confirmacion(requestId = id, error = Routing.Error.MAX_RETRANSMIT, from = 0x1234))
        runCurrent()

        assertEquals(MessageStatus.FAILED, repo.messages.value.single().status)
    }

    @Test
    fun confirmacionCorruptaSeIgnora() = runTest {
        val fake = FakeTransport()
        val repo = MeshRepository(MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L })
        repo.connect("fake")
        runCurrent()

        repo.sendText("hola malla")
        val id = repo.messages.value.single().id
        fake.push(
            FromRadio(
                packet = MeshPacket(
                    from = 0x1234,
                    decoded = Data(
                        portnum = PortNum.ROUTING_APP,
                        request_id = id,
                        payload = okio.ByteString.of(0xFF.toByte(), 0xFF.toByte()),
                    ),
                ),
            ),
        )
        fake.push(paquete(PortNum.TEXT_MESSAGE_APP, "sigo vivo"))
        runCurrent()

        assertEquals(MessageStatus.PENDING, repo.messages.value.first().status)
        assertEquals("sigo vivo", repo.messages.value.last().content)
    }

    @Test
    fun losNodosRemotosNoIncluyenAlNuestro() = runTest {
        val fake = FakeTransport(fakeNodeValue = 0x1234, remoteNodeValue = 0x5678)
        val repo = MeshRepository(MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L })
        repo.connect("fake")
        runCurrent()

        assertEquals(listOf(0x5678), repo.remoteNodes.value.map { it.num })
    }

    @Test
    fun losCambiosDeEstadoQuedanEnElLog() = runTest {
        val lineas = mutableListOf<String>()
        val sinkOriginal = MeshLog.sink
        MeshLog.sink = { lineas += it }
        try {
            val fake = FakeTransport()
            val repo = MeshRepository(MeshProtocolClient(fake, backgroundScope), backgroundScope, now = { 1000L })
            repo.connect("fake")
            runCurrent()

            repo.sendText("hola B", to = 0x5678)
            val id = repo.messages.value.single().id

            fake.push(confirmacion(requestId = id, from = 0x5678))
            runCurrent()

            assertTrue(lineas.any { "PENDING → DELIVERED" in it && "ACK de !00005678" in it }, lineas.joinToString("\n"))
        } finally {
            MeshLog.sink = sinkOriginal
        }
    }
}
