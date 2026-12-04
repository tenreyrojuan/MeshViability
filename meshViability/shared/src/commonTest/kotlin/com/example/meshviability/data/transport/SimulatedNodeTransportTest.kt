package com.example.meshviability.data.transport

import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class SimulatedNodeTransportTest {

    @Test
    fun unDisconnectDuranteLaConexionNoVuelveAConectar() = runTest {
        val sim = SimulatedNodeTransport(backgroundScope)
        val conexion = launch { sim.connect(SimulatedNodeTransport.ADDRESS) }
        runCurrent()

        sim.disconnect()
        advanceTimeBy(1_000)
        runCurrent()
        conexion.join()

        assertEquals(ConnectionState.Disconnected, sim.connectionState.value)
    }

    @Test
    fun conectarSinInterrupcionQuedaConectado() = runTest {
        val sim = SimulatedNodeTransport(backgroundScope)
        sim.connect(SimulatedNodeTransport.ADDRESS)

        assertEquals(ConnectionState.Connected, sim.connectionState.value)
    }
}
