package com.example.meshviability.data.log

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MeshLogTest {

    private val sinkOriginal = MeshLog.sink
    private val enabledOriginal = MeshLog.enabled
    private val lineas = mutableListOf<String>()

    @BeforeTest
    fun capturarLineas() {
        MeshLog.sink = { lineas += it }
        MeshLog.enabled = true
    }

    @AfterTest
    fun restaurar() {
        MeshLog.sink = sinkOriginal
        MeshLog.enabled = enabledOriginal
    }

    @Test
    fun nodeHexMuestraElNumeroComoMeshtastic() {
        assertEquals("!0a0a0a0a", nodeHex(0x0a0a0a0a))
        assertEquals("todos", nodeHex(-1))
        assertEquals("!00001234", nodeHex(0x1234))
    }

    @Test
    fun logEscribeHoraEtiquetaYMensaje() {
        MeshLog.log("RX", "hola")

        val linea = lineas.single()
        assertTrue(Regex("""\d{2}:\d{2}:\d{2}\.\d{3} \[RX\] hola""").matches(linea), linea)
    }
}
