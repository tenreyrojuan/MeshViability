package com.example.meshviability.data.protocol

import com.example.meshviability.data.log.MeshLog
import com.example.meshviability.data.transport.ConnectionState
import com.example.meshviability.data.transport.FakeTransport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.meshtastic.proto.FromRadio
import org.meshtastic.proto.MeshPacket
import org.meshtastic.proto.MyNodeInfo
import org.meshtastic.proto.PortNum
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MeshProtocolClientTest {

    @Test
    fun handshakeTerminaEnReady() = runTest {
        val fake = FakeTransport(fakeNodeValue = 0x1234)
        val client = MeshProtocolClient(fake, backgroundScope)

        client.start()
        client.connect("fake")
        runCurrent()

        val state = assertIs<MeshState.Ready>(client.state.value)
        assertEquals(0x1234, state.myNodeNum)
    }

    @Test
    fun sendTextEnviaUnPaqueteDeTexto() = runTest {
        val fake = FakeTransport()
        val client = MeshProtocolClient(fake, backgroundScope)
        client.start()
        client.connect("fake")
        runCurrent()

        client.sendText("hola malla")

        val packet = fake.sent.last().packet!!
        assertEquals(PortNum.TEXT_MESSAGE_APP, packet.decoded!!.portnum)
        assertEquals("hola malla", packet.decoded!!.payload.utf8())
        assertEquals(MeshProtocolClient.BROADCAST, packet.to)
        assertTrue(packet.want_ack)
        // la config del nodo falso no fija saltos: se usa el default del firmware, nunca 0
        assertEquals(MeshProtocolClient.DEFAULT_HOP_LIMIT, packet.hop_limit)
    }

    @Test
    fun paqueteInvalidoNoCortaLaRecepcion() = runTest {
        val fake = FakeTransport()
        val client = MeshProtocolClient(fake, backgroundScope)
        val recibidos = mutableListOf<MeshPacket>()
        backgroundScope.launch { client.packets.collect { recibidos += it } }
        client.start()
        client.connect("fake")
        runCurrent()

        fake.pushRaw(byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()))
        fake.push(FromRadio(packet = MeshPacket(from = 0x5678, id = 1)))
        runCurrent()

        assertEquals(1, client.invalidPackets.value)
        assertEquals(1, recibidos.size)
    }

    @Test
    fun caidaDelEnlacePasaADesconectado() = runTest {
        val fake = FakeTransport()
        val client = MeshProtocolClient(fake, backgroundScope)
        client.start()
        client.connect("fake")
        runCurrent()

        fake.drop()
        runCurrent()

        assertEquals(MeshState.Disconnected, client.state.value)
    }

    @Test
    fun errorDelTransportePasaAFallido() = runTest {
        val fake = FakeTransport()
        val client = MeshProtocolClient(fake, backgroundScope)
        client.start()
        client.connect("fake")
        runCurrent()

        fake.drop(error = "Puerto USB no disponible")
        runCurrent()

        assertEquals(MeshState.Failed("Puerto USB no disponible"), client.state.value)
    }

    @Test
    fun noPoderConectarPasaAFallido() = runTest {
        val client = MeshProtocolClient(FakeTransport(connectError = "Bluetooth apagado"), backgroundScope)
        client.start()
        client.connect("fake")
        runCurrent()

        assertEquals(MeshState.Failed("Bluetooth apagado"), client.state.value)
    }

    @Test
    fun elHandshakeTraeNodosYVersionDeFirmware() = runTest {
        val fake = FakeTransport(fakeNodeValue = 0x1234, remoteNodeValue = 0x5678)
        val client = MeshProtocolClient(fake, backgroundScope)
        client.start()
        client.connect("fake")
        runCurrent()

        assertEquals(FakeTransport.FIRMWARE_VERSION, client.firmwareVersion.value)
        assertEquals(setOf(0x1234, 0x5678), client.nodes.value.keys)
        assertEquals("Nodo B", client.nodes.value.getValue(0x5678).longName)
        assertEquals(0, client.nodes.value.getValue(0x5678).hopsAway)
    }

    @Test
    fun sendTextUnicastVaAlDestino() = runTest {
        val fake = FakeTransport()
        val client = MeshProtocolClient(fake, backgroundScope)
        client.start()
        client.connect("fake")
        runCurrent()

        client.sendText("hola B", to = 0x5678)

        assertEquals(0x5678, fake.sent.last().packet!!.to)
        assertTrue(fake.sent.last().packet!!.want_ack)
    }

    @Test
    fun sinRespuestaAlHandshakeFallaPorTimeout() = runTest {
        val fake = FakeTransport(answerHandshake = false)
        val client = MeshProtocolClient(fake, backgroundScope, handshakeTimeoutMs = 5_000L)
        client.start()
        client.connect("fake")
        runCurrent()
        assertEquals(MeshState.Configuring, client.state.value)

        advanceTimeBy(5_001)
        runCurrent()

        assertIs<MeshState.Failed>(client.state.value)
        assertEquals(ConnectionState.Disconnected, fake.connectionState.value)
    }

    @Test
    fun handshakeCompletoNoDisparaElTimeout() = runTest {
        val client = MeshProtocolClient(FakeTransport(), backgroundScope, handshakeTimeoutMs = 5_000L)
        client.start()
        client.connect("fake")
        runCurrent()
        assertIs<MeshState.Ready>(client.state.value)

        advanceTimeBy(10_000)
        runCurrent()

        assertIs<MeshState.Ready>(client.state.value)
    }

    @Test
    fun siFallaElPedidoDeConfiguracionQuedaFallido() = runTest {
        val client = MeshProtocolClient(FakeTransport(sendError = "Puerto USB desconectado"), backgroundScope)
        client.start()
        client.connect("fake")
        runCurrent()

        assertEquals(MeshState.Failed("Puerto USB desconectado"), client.state.value)
    }

    @Test
    fun reconectarBorraLosDatosDelNodoAnterior() = runTest {
        val client = MeshProtocolClient(FakeTransport(), backgroundScope)
        client.start()
        client.connect("fake")
        runCurrent()
        assertEquals(FakeTransport.FIRMWARE_VERSION, client.firmwareVersion.value)
        assertNotNull(client.loraConfig.value)

        client.connect("fake")

        // el reset es sincrónico: antes de que llegue la respuesta del nuevo handshake
        assertNull(client.firmwareVersion.value)
        assertNull(client.loraConfig.value)
    }

    @Test
    fun conectarSacaDeReadyAlNodoAnteriorMientrasConecta() = runTest {
        val fake = FakeTransport()
        val client = MeshProtocolClient(fake, backgroundScope)
        client.start()
        client.connect("fake")
        runCurrent()
        assertIs<MeshState.Ready>(client.state.value)

        fake.holdConnect = CompletableDeferred()
        backgroundScope.launch { client.connect("otro") }
        runCurrent()

        // la UI no debe ver el Ready del nodo anterior mientras se conecta el nuevo
        assertEquals(MeshState.Disconnected, client.state.value)
    }

    @Test
    fun disconnectMientrasConectaNoArrancaElHandshake() = runTest {
        val fake = FakeTransport()
        val client = MeshProtocolClient(fake, backgroundScope)
        client.start()
        val espera = CompletableDeferred<Unit>()
        fake.holdConnect = espera
        backgroundScope.launch { client.connect("fake") }
        runCurrent()

        client.disconnect()
        espera.complete(Unit)
        runCurrent()

        assertEquals(MeshState.Disconnected, client.state.value)
        assertTrue(fake.sent.isEmpty(), "no debería salir el pedido de configuración")
        assertEquals(ConnectionState.Disconnected, fake.connectionState.value)
    }

    @Test
    fun siCortarElEnlaceFallaIgualQuedaDesconectado() = runTest {
        val fake = FakeTransport(disconnectError = "Puerto USB trabado")
        val client = MeshProtocolClient(fake, backgroundScope)
        client.start()
        client.connect("fake")
        runCurrent()
        assertIs<MeshState.Ready>(client.state.value)

        client.disconnect()

        assertEquals(MeshState.Disconnected, client.state.value)
    }

    @Test
    fun configCompleteDespuesDeUnFalloEsIgnorado() = runTest {
        val fake = FakeTransport(answerHandshake = false)
        val client = MeshProtocolClient(fake, backgroundScope, handshakeTimeoutMs = 5_000L)
        client.start()
        client.connect("fake")
        runCurrent()
        advanceTimeBy(5_001)
        runCurrent()
        assertIs<MeshState.Failed>(client.state.value)
        val id = assertNotNull(fake.sent.last().want_config_id)

        fake.push(FromRadio(my_info = MyNodeInfo(my_node_num = 0x1234)))
        fake.push(FromRadio(config_complete_id = id))
        runCurrent()

        assertIs<MeshState.Failed>(client.state.value)
    }

    @Test
    fun handshakeSinMyInfoQuedaFallido() = runTest {
        val fake = FakeTransport(answerHandshake = false)
        val client = MeshProtocolClient(fake, backgroundScope)
        client.start()
        client.connect("fake")
        runCurrent()
        val id = assertNotNull(fake.sent.last().want_config_id)

        fake.push(FromRadio(config_complete_id = id))
        runCurrent()

        val failed = assertIs<MeshState.Failed>(client.state.value)
        assertTrue("my_info" in failed.reason, failed.reason)
    }

    @Test
    fun paquetesDescartadosPorBufferLLenoSeRegistran() = runTest {
        val lineas = mutableListOf<String>()
        val sinkOriginal = MeshLog.sink
        MeshLog.sink = { lineas += it }
        try {
            val fake = FakeTransport()
            val client = MeshProtocolClient(fake, backgroundScope)
            // un coleccionista que no avanza: el buffer de paquetes se llena
            val traba = CompletableDeferred<Unit>()
            backgroundScope.launch { client.packets.collect { traba.await() } }
            client.start()
            client.connect("fake")
            runCurrent()

            repeat(200) { fake.push(FromRadio(packet = MeshPacket(from = 0x5678, id = it + 1))) }
            runCurrent()

            assertTrue(
                lineas.any { "[RX]" in it && "descartado" in it },
                "no se registró ningún descarte (${lineas.size} líneas)",
            )
        } finally {
            MeshLog.sink = sinkOriginal
        }
    }
}
