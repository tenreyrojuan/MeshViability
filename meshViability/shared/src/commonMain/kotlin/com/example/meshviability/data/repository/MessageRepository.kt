package com.example.meshviability.data.repository

import com.example.meshviability.data.log.MeshLog
import com.example.meshviability.data.log.nodeHex
import com.example.meshviability.data.mapper.toDeliveryUpdateOrNull
import com.example.meshviability.data.mapper.toLoraSettings
import com.example.meshviability.data.mapper.toMessageOrNull
import com.example.meshviability.data.protocol.MeshProtocolClient
import com.example.meshviability.data.protocol.MeshState
import com.example.meshviability.domain.entities.DeliveryUpdate
import com.example.meshviability.domain.entities.LinkQuality
import com.example.meshviability.domain.entities.LoraSettings
import com.example.meshviability.domain.entities.MeshNode
import com.example.meshviability.domain.entities.Message
import com.example.meshviability.domain.entities.MessageStatus
import com.example.meshviability.domain.link.MeasurementValidity
import com.example.meshviability.domain.link.ModemPreset
import com.example.meshviability.domain.link.validity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.meshtastic.proto.MeshPacket

/**
 * Única fuente de verdad para la pantalla. Guarda todo en memoria.
 * now devuelve la hora actual en milisegundos; se recibe como parámetro
 * para poder usar una hora fija en los tests.
 */
class MeshRepository(
    private val client: MeshProtocolClient,
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val ackTimeoutMs: Long = ACK_TIMEOUT_MS,
) {

    val state: StateFlow<MeshState> = client.state

    // solo con el nodo conectado: desconectado, la config que quedó ya no manda (se puede editar a mano)
    val loraSettings: StateFlow<LoraSettings?> = combine(client.loraConfig, client.state) { config, state ->
        if (state is MeshState.Ready) config?.toLoraSettings() else null
    }.stateIn(scope, SharingStarted.Eagerly, null)

    // preset de la radio en este momento, para guardarlo con cada medición
    private fun currentPreset(): ModemPreset? = client.loraConfig.value?.toLoraSettings()?.preset

    // los demás nodos, sin el nuestro
    val remoteNodes: StateFlow<List<MeshNode>> = combine(client.nodes, client.state) { nodes, state ->
        val me = (state as? MeshState.Ready)?.myNodeNum
        nodes.values.filter { it.num != me }.sortedBy { it.longName }
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    val firmwareVersion: StateFlow<String?> = client.firmwareVersion
    val invalidPackets: StateFlow<Int> = client.invalidPackets

    private val _messages = MutableStateFlow<List<Message>>(emptyList())
    val messages: StateFlow<List<Message>> = _messages.asStateFlow()

    // último nodo con el que se completó el handshake; para detectar un cambio de nodo
    private var ultimoNodoNum: Int? = null

    init {
        client.start()
        client.packets
            .onEach(::handlePacket)
            .launchIn(scope)

        client.state
            .onEach { state ->
                when (state) {
                    is MeshState.Disconnected, is MeshState.Failed -> {
                        // sin conexión no llegan ACK ni NAK: queda fallido. Si después llega el ACK
                        // del destinatario igual pasa a entregado (ver appliesTo).
                        setStatus(MessageStatus.FAILED, "conexión perdida") { it.status == MessageStatus.PENDING }
                    }
                    is MeshState.Ready -> {
                        // mezclar sesiones de nodos distintos ensucia las mediciones y el "yo";
                        // al cambiar de nodo se descarta el historial. Reconectar al mismo lo conserva.
                        val anterior = ultimoNodoNum
                        if (anterior != null && anterior != state.myNodeNum) {
                            MeshLog.log("MENSAJE", "cambio de nodo ${nodeHex(anterior)} → ${nodeHex(state.myNodeNum)}: historial borrado")
                            _messages.update { emptyList() }
                        }
                        ultimoNodoNum = state.myNodeNum
                    }
                    else -> Unit
                }
            }
            .launchIn(scope)
    }

    private fun handlePacket(packet: MeshPacket) {
        // ¿es un mensaje de texto? → agregarlo a la lista. Si ya lo tenemos (mismo id y mismo origen),
        // no se duplica: solo una copia directa reemplaza la señal de una retransmitida.
        packet.toMessageOrNull(receivedAt = now())?.let { recibido ->
            val msg = recibido.copy(signalQuality = recibido.signalQuality?.copy(preset = currentPreset()))
            var resultado = ""
            _messages.update { list ->
                // update puede reintentar la lambda: por eso el resultado se recalcula en cada intento
                val previo = list.firstOrNull { it.id == msg.id && it.fromNodeId == msg.fromNodeId }
                resultado = when {
                    previo == null -> "nuevo"
                    msg.signalQuality.esDirecta() && !previo.signalQuality.esDirecta() -> "directa"
                    else -> "repetido"
                }
                when (resultado) {
                    "nuevo" -> list + msg
                    "directa" -> list.map { m ->
                        if (m.id == msg.id && m.fromNodeId == msg.fromNodeId) m.copy(signalQuality = msg.signalQuality) else m
                    }
                    else -> list
                }
            }
            when (resultado) {
                "nuevo" -> MeshLog.log("MENSAJE", "texto de ${nodeHex(msg.fromNodeId)}: \"${msg.content}\"")
                "directa" -> MeshLog.log("MENSAJE", "id ${msg.id}: copia directa de ${nodeHex(msg.fromNodeId)} reemplaza la retransmitida")
                else -> MeshLog.log("MENSAJE", "texto repetido de ${nodeHex(msg.fromNodeId)} id ${msg.id}: ignorado")
            }
        }

        // ¿es una confirmación? → actualizar el estado del mensaje original
        packet.toDeliveryUpdateOrNull()?.let { update ->
            val tipo = if (update.status == MessageStatus.DELIVERED) "ACK de" else "NAK de"
            val aplicada = setStatus(update.status, "$tipo ${nodeHex(update.fromNodeId)}") { update.appliesTo(it) }
            guardarSenalDelAck(update)
            if (!aplicada) {
                val original = _messages.value.firstOrNull { it.id == update.messageId }
                val porque = when {
                    original == null -> "id desconocido"
                    original.status != MessageStatus.PENDING &&
                        (update.status != MessageStatus.DELIVERED || original.status == MessageStatus.DELIVERED) ->
                        "ya estaba ${original.status}"
                    else -> "no es el destinatario"     // ACK de nuestro nodo o de un repetidor
                }
                MeshLog.log("MENSAJE", "confirmación de ${nodeHex(update.fromNodeId)} para id ${update.messageId} ignorada ($porque)")
            }
        }
    }

    // el ACK que manda el destinatario cruzó el enlace B → A: su RSSI/SNR es una medición más.
    // solo del destinatario de un unicast. Se guarda el primero, salvo que llegue después una copia
    // directa y el guardado sea retransmitido: la directa es la medición que vale.
    private fun guardarSenalDelAck(update: DeliveryUpdate) {
        val signal = update.signal?.copy(preset = currentPreset()) ?: return
        if (update.status != MessageStatus.DELIVERED) return
        var guardada = false
        _messages.update { list ->
            guardada = false
            list.map { msg ->
                if (msg.id == update.messageId && msg.toNodeId != MeshProtocolClient.BROADCAST &&
                    msg.toNodeId == update.fromNodeId &&
                    (msg.ackSignal == null || (signal.esDirecta() && !msg.ackSignal.esDirecta()))
                ) {
                    guardada = true
                    msg.copy(ackSignal = signal)
                } else {
                    msg
                }
            }
        }
        if (guardada) {
            MeshLog.log("MENSAJE", "id ${update.messageId}: señal del ACK rssi ${signal.rssiDbm} snr ${signal.snrDb} saltos ${signal.hops ?: "?"}")
        }
    }

    // cambia el estado de los mensajes que cumplen onlyIf y deja en el log cada cambio con su motivo.
    // devuelve si cambió alguno.
    private fun setStatus(newStatus: MessageStatus, reason: String, onlyIf: (Message) -> Boolean): Boolean {
        var cambiados = emptyList<Message>()    // mensajes antes del cambio
        _messages.update { list ->
            // update puede reintentar la lambda: por eso la lista de cambios se reinicia en cada intento
            cambiados = emptyList()
            list.map { msg ->
                if (onlyIf(msg) && msg.status != newStatus) {
                    cambiados = cambiados + msg
                    msg.copy(status = newStatus)
                } else {
                    msg
                }
            }
        }
        // se loguea después del update, así cada cambio sale una sola vez
        cambiados.forEach { MeshLog.log("MENSAJE", "id ${it.id}: ${it.status} → $newStatus ($reason)") }
        return cambiados.isNotEmpty()
    }

    // directa = 0 saltos y no por MQTT: la única señal que mide el enlace (ver LinkMeasurement)
    private fun LinkQuality?.esDirecta(): Boolean = this?.validity() == MeasurementValidity.VALID

    // Cada confirmación es evidencia de distinta fuerza, y no siempre llegan en orden: el NAK del
    // firmware o el timeout de la app pueden llegar antes que un ACK tardío del destinatario.
    // Ese ACK igual gana, porque es prueba de entrega.
    private fun DeliveryUpdate.appliesTo(msg: Message): Boolean {
        if (msg.id != messageId) return false
        return when (status) {
            // Prueba de entrega: gana siempre, aunque antes hayamos dado el mensaje por fallido.
            // En unicast solo vale el ACK del destinatario; el de otro nodo (el nuestro o un
            // repetidor) solo dice que el paquete salió a la malla.
            MessageStatus.DELIVERED -> msg.status != MessageStatus.DELIVERED &&
                (msg.toNodeId == MeshProtocolClient.BROADCAST || fromNodeId == msg.toNodeId)
            // Un error nunca pisa una entrega ya confirmada ni otro error anterior.
            else -> msg.status == MessageStatus.PENDING
        }
    }

    suspend fun connect(address: String) = client.connect(address)

    suspend fun disconnect() = client.disconnect()

    suspend fun sendText(text: String, to: Int = MeshProtocolClient.BROADCAST) {
        val myNodeId = (client.state.value as? MeshState.Ready)?.myNodeNum
            ?: error("El nodo todavía no terminó el handshake")
        val id = client.newPacketId()
        // Se registra ANTES de transmitir: mientras send() está suspendido escribiendo al nodo
        // ya se pueden procesar paquetes entrantes, y una confirmación que llega antes que su
        // mensaje no encuentra a quién aplicarse y se pierde.
        val mine = Message(
            id = id,
            fromNodeId = myNodeId,
            toNodeId = to,
            content = text,
            timeStampMs = now(),
            status = MessageStatus.PENDING,
            signalQuality = null,             // los mensajes propios no se miden
        )
        _messages.update { it + mine }
        MeshLog.log("MENSAJE", "id $id pendiente → ${nodeHex(to)}")
        // si no llega ningún ACK ni NAK, pasado el timeout se da por fallido
        scope.launch {
            delay(ackTimeoutMs)
            setStatus(MessageStatus.FAILED, "timeout de la app (${ackTimeoutMs / 1000} s)") {
                it.id == id && it.status == MessageStatus.PENDING
            }
        }
        try {
            client.sendText(text, to, id = id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // no llegó al nodo: no va a haber ni ACK ni NAK. Si el ACK del destinatario llegó durante
            // el envío, el mensaje ya está entregado y un error no lo pisa.
            setStatus(MessageStatus.FAILED, "no se pudo escribir al nodo: ${e.message ?: "error desconocido"}") {
                it.id == id && it.status == MessageStatus.PENDING
            }
            throw e
        }
    }

    companion object {
        // más que los reintentos del firmware (~3), así su NAK suele llegar primero.
        // este timeout es el respaldo para cuando no llega nada.
        const val ACK_TIMEOUT_MS = 60_000L
    }
}
