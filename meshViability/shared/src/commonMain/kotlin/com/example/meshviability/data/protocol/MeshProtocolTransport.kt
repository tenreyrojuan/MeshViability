package com.example.meshviability.data.protocol

import com.example.meshviability.data.log.MeshLog
import com.example.meshviability.data.log.nodeHex
import com.example.meshviability.data.transport.ConnectionState
import com.example.meshviability.data.transport.RadioTransport
import com.example.meshviability.domain.entities.MeshNode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okio.ByteString.Companion.toByteString
import org.meshtastic.proto.Config
import org.meshtastic.proto.Data
import org.meshtastic.proto.FromRadio
import org.meshtastic.proto.MeshPacket
import org.meshtastic.proto.NodeInfo
import org.meshtastic.proto.PortNum
import org.meshtastic.proto.Routing
import org.meshtastic.proto.ToRadio
import kotlin.random.Random

// estados del protocolo (distinto del estado de la conexión física)
sealed interface MeshState {
    data object Disconnected : MeshState
    data object Configuring : MeshState            // handshake en curso
    data class Ready(val myNodeNum: Int) : MeshState  // listo para enviar
    data class Failed(val reason: String) : MeshState
}

/** Habla el protocolo Meshtastic sobre cualquier RadioTransport. */
class MeshProtocolClient(
    private val transport: RadioTransport,
    private val scope: CoroutineScope,
    private val handshakeTimeoutMs: Long = HANDSHAKE_TIMEOUT_MS,
) {
    private val _state = MutableStateFlow<MeshState>(MeshState.Disconnected)
    val state = _state.asStateFlow()

    // paquetes recibidos de la malla
    private val _packets = MutableSharedFlow<MeshPacket>(extraBufferCapacity = 64)
    val packets = _packets.asSharedFlow()

    // configuración LoRa del nodo (llega durante el handshake)
    private val _loraConfig = MutableStateFlow<Config.LoRaConfig?>(null)
    val loraConfig = _loraConfig.asStateFlow()

    // nodos que conoce el nuestro, incluido él mismo
    private val _nodes = MutableStateFlow<Map<Int, MeshNode>>(emptyMap())
    val nodes = _nodes.asStateFlow()

    private val _firmwareVersion = MutableStateFlow<String?>(null)
    val firmwareVersion = _firmwareVersion.asStateFlow()

    // mensajes del nodo que no se pudieron decodificar
    private val _invalidPackets = MutableStateFlow(0)
    val invalidPackets = _invalidPackets.asStateFlow()

    private var configId = 0
    private var myNodeNum: Int? = null
    private var handshakeJob: Job? = null

    /** Empieza a escuchar al nodo. Llamar una vez, antes de connect(). */
    fun start() {
        transport.incoming
            .mapNotNull(::decodeOrNull)              // bytes -> FromRadio
            .onEach(::handle)                        // procesar cada mensaje
            .launchIn(scope)

        transport.connectionState
            .onEach(::onConnectionChanged)
            .launchIn(scope)
    }

    /** Conecta y arranca el handshake pidiendo la configuración. */
    suspend fun connect(address: String) {
        MeshLog.log("CONEXION", "conectando a $address")
        // no quedan datos del nodo anterior
        _nodes.value = emptyMap()
        _loraConfig.value = null
        _firmwareVersion.value = null
        myNodeNum = null
        try {
            transport.connect(address)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            MeshLog.log("CONEXION", "no se pudo conectar: ${e.message ?: "sin detalle"}")
            _state.value = MeshState.Failed(e.message ?: "No se pudo conectar con el nodo")
            return
        }
        _state.value = MeshState.Configuring
        configId = Random.nextInt(1, Int.MAX_VALUE)
        val id = configId
        try {
            transport.send(ToRadio(want_config_id = id).encode())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            MeshLog.log("CONEXION", "no se pudo pedir la configuración: ${e.message ?: "sin detalle"}")
            _state.value = MeshState.Failed(e.message ?: "No se pudo pedir la configuración al nodo")
            return
        }
        MeshLog.log("CONEXION", "handshake iniciado (config id $id)")
        vigilarHandshake(id)
    }

    // si el nodo no contesta a tiempo, cortamos en vez de quedar colgados en Configuring
    private fun vigilarHandshake(id: Int) {
        handshakeJob?.cancel()
        handshakeJob = scope.launch {
            delay(handshakeTimeoutMs)
            if (_state.value is MeshState.Configuring && configId == id) {
                val motivo = "El nodo no respondió en ${handshakeTimeoutMs / 1000} s. ¿Elegiste un nodo Meshtastic?"
                _state.value = MeshState.Failed(motivo)
                MeshLog.log("CONEXION", motivo)
                try {
                    transport.disconnect()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    MeshLog.log("CONEXION", "error al cortar el enlace: ${e.message ?: "sin detalle"}")
                }
            }
        }
    }

    suspend fun disconnect() {
        handshakeJob?.cancel()
        handshakeJob = null
        transport.disconnect()
        _state.value = MeshState.Disconnected
        MeshLog.log("CONEXION", "desconectado por el usuario")
    }

    private fun decodeOrNull(bytes: ByteArray): FromRadio? =
        try {
            FromRadio.ADAPTER.decode(bytes)
        } catch (e: Exception) {
            _invalidPackets.update { it + 1 }
            MeshLog.log("RX", "paquete inválido descartado (${bytes.size} bytes)")
            null
        }

    private fun onConnectionChanged(connection: ConnectionState) {
        when (connection) {
            is ConnectionState.ConnectionError -> {
                MeshLog.log("CONEXION", "error de enlace: ${connection.message}")
                _state.value = MeshState.Failed(connection.message)
            }
            ConnectionState.Disconnected -> {
                MeshLog.log("CONEXION", "enlace desconectado")
                if (_state.value is MeshState.Configuring || _state.value is MeshState.Ready) {
                    _state.value = MeshState.Disconnected
                }
            }
            else -> Unit
        }
    }

    private fun handle(msg: FromRadio) {
        // info de nuestro nodo
        msg.my_info?.let {
            myNodeNum = it.my_node_num
            MeshLog.log("CONEXION", "mi nodo es ${nodeHex(it.my_node_num)}")
        }
        // fin del handshake
        msg.config_complete_id?.let { id ->
            if (id == configId) {
                handshakeJob?.cancel()
                handshakeJob = null
                _state.value = MeshState.Ready(myNodeNum ?: 0)
                MeshLog.log("CONEXION", "handshake completo, listo (nodo ${nodeHex(myNodeNum ?: 0)})")
            }
        }
        // mensaje que llegó por la malla
        msg.packet?.let { packet ->
            _packets.tryEmit(packet)
            MeshLog.log("RX", describirRecibido(packet))
        }

        // configuración de radio
        msg.config?.lora?.let {
            _loraConfig.value = it
            MeshLog.log("CONEXION", "config LoRa: preset ${it.modem_preset}, hop_limit ${it.hop_limit}")
        }

        msg.node_info?.toMeshNodeOrNull()?.let { node ->
            _nodes.update { it + (node.num to node) }
            MeshLog.log("CONEXION", "nodo conocido ${nodeHex(node.num)} ${node.longName}")
        }
        msg.metadata?.let {
            _firmwareVersion.value = it.firmware_version
            MeshLog.log("CONEXION", "firmware ${it.firmware_version}")
        }
    }

    // una línea por paquete que llega de la malla, con lo necesario para diagnosticarlo
    private fun describirRecibido(packet: MeshPacket): String {
        val cabecera = "${nodeHex(packet.from)} → ${nodeHex(packet.to)} id ${packet.id}"
        val data = packet.decoded ?: return "$cabecera (sin datos)"
        return when (data.portnum) {
            PortNum.TEXT_MESSAGE_APP ->
                "$cabecera TEXT_MESSAGE_APP \"${data.payload.utf8().recortar(40)}\" " +
                    "rssi ${packet.rx_rssi} snr ${packet.rx_snr} saltos ${packet.hop_start}/${packet.hop_limit} " +
                    "via_mqtt ${packet.via_mqtt}"
            PortNum.ROUTING_APP -> {
                val motivo = try {
                    Routing.ADAPTER.decode(data.payload).error_reason?.name ?: "sin motivo"
                } catch (e: Exception) {
                    "routing ilegible"
                }
                "$cabecera ROUTING_APP (confirma id ${data.request_id}): $motivo " +
                    "rssi ${packet.rx_rssi} snr ${packet.rx_snr} saltos ${packet.hop_start}/${packet.hop_limit}"
            }
            else -> "$cabecera ${data.portnum}"
        }
    }

    private fun NodeInfo.toMeshNodeOrNull(): MeshNode? {
        val u = user ?: return null
        return MeshNode(num = num, longName = u.long_name, shortName = u.short_name, hopsAway = hops_away)
    }

    /** ID para un paquete nuevo; el ACK/NAK que lo confirme lo trae como request_id. */
    fun newPacketId(): Int = Random.nextInt(1, Int.MAX_VALUE)

    /**
     * Envía un texto y devuelve el ID del paquete. Por defecto a todos (broadcast) en el canal 0.
     * Quien necesite registrar el mensaje antes de que salga pide el ID con newPacketId() y lo pasa acá.
     */
    suspend fun sendText(text: String, to: Int = BROADCAST, channel: Int = 0, id: Int = newPacketId()): Int {
        check(_state.value is MeshState.Ready) { "El nodo todavía no terminó el handshake" }
        val packet = MeshPacket(
            to = to,
            channel = channel,
            want_ack = true,
            id = id,
            // Los saltos los pone el cliente (así lo hacen las apps oficiales). Con 0 nadie lo
            // retransmite y en broadcast el ACK implícito (escuchar que otro lo repite) no llega nunca.
            hop_limit = _loraConfig.value?.hop_limit?.takeIf { it > 0 } ?: DEFAULT_HOP_LIMIT,
            decoded = Data(
                portnum = PortNum.TEXT_MESSAGE_APP,
                payload = text.encodeToByteArray().toByteString(),
            ),
        )
        MeshLog.log("TX", "texto id $id → ${nodeHex(to)} (canal $channel, hop_limit ${packet.hop_limit}, want_ack) \"${text.recortar(40)}\"")
        transport.send(ToRadio(packet = packet).encode())

        return id
    }

    companion object {
        const val BROADCAST = -1   // 0xFFFFFFFF como Int con signo
        const val DEFAULT_HOP_LIMIT = 3   // el default del firmware cuando la config dice 0
        // por Bluetooth un nodo con muchos nodos conocidos tarda varios segundos
        const val HANDSHAKE_TIMEOUT_MS = 30_000L
    }
}

// acorta un texto para que la línea del log no se haga enorme
private fun String.recortar(max: Int): String = if (length > max) take(max) + "..." else this
