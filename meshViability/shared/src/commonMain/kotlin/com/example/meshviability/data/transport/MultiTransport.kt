package com.example.meshviability.data.transport

import com.example.meshviability.data.log.MeshLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlin.concurrent.Volatile

class RadioLink(val transport: RadioTransport, val discovery: DeviceDiscovery)

/** Reúne varios medios (Bluetooth, USB, simulado) y habla por el del nodo elegido. */
class MultiTransport(private val links: List<RadioLink>, scope: CoroutineScope) : RadioTransport, NodeScanner {

    private val owners = mutableMapOf<String, RadioLink>()
    @Volatile
    private var active: RadioLink? = null

    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    override val connectionState: StateFlow<ConnectionState> = _state.asStateFlow()

    // se colectan todos los medios para no frenarlos, pero solo pasa lo del activo;
    // lo que llega de un nodo anterior (ej. respuestas del simulado) se descarta
    override val incoming: Flow<ByteArray> = merge(
        *links.map { link ->
            link.transport.incoming.filter { bytes ->
                val activo = active === link
                if (!activo) {
                    MeshLog.log("TRANSPORTE", "descartado: ${bytes.size} bytes de un medio inactivo (${link.transport::class.simpleName})")
                }
                activo
            }
        }.toTypedArray(),
    )

    init {
        // solo cuenta el estado del medio activo
        links.forEach { link ->
            link.transport.connectionState
                .onEach { if (active === link) _state.value = it }
                .launchIn(scope)
        }
    }

    override suspend fun scan(): ScanResult {
        val devices = mutableListOf<RadioDevice>()
        val problems = mutableListOf<String>()
        for (link in links) {
            try {
                link.discovery.devices().forEach { device ->
                    owners[device.address] = link
                    devices += device
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                problems += e.message ?: "No se pudo buscar nodos"
            }
        }
        return ScanResult(devices, problems)
    }

    override suspend fun connect(address: String) {
        val link = owners[address] ?: throw RadioUnavailableException("Nodo desconocido: buscá los nodos de nuevo")
        val previous = active
        active = link
        MeshLog.log("TRANSPORTE", "medio activo: ${link.transport::class.simpleName} ($address)")
        if (previous != null && previous !== link) {
            try {
                previous.transport.disconnect()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // el nuevo medio ya es el activo: un corte fallido del anterior no debe impedir conectarlo
                MeshLog.log("TRANSPORTE", "no se pudo cortar ${previous.transport::class.simpleName}: ${e.message ?: "sin detalle"}; sigo con el nuevo")
            }
        }
        _state.value = ConnectionState.Connecting
        try {
            link.transport.connect(address)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // si el medio no llegó a actualizar su estado, no nos quedamos en Connecting
            _state.value = ConnectionState.ConnectionError(e.message ?: "No se pudo conectar")
            MeshLog.log("TRANSPORTE", "no se pudo conectar por ${link.transport::class.simpleName}: ${e.message ?: "sin detalle"}")
            throw e
        }
        _state.value = link.transport.connectionState.value
    }

    override suspend fun send(bytes: ByteArray) {
        val link = active ?: throw IllegalStateException("No hay ningún nodo conectado")
        link.transport.send(bytes)
    }

    override suspend fun disconnect() {
        active?.transport?.disconnect()
    }
}
