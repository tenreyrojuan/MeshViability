package com.example.meshviability.data.export

import com.example.meshviability.domain.entities.LinkQuality
import com.example.meshviability.domain.entities.Message
import com.example.meshviability.domain.entities.MessageStatus
import com.example.meshviability.domain.link.LinkParameters
import com.example.meshviability.domain.link.LinkThresholds
import com.example.meshviability.domain.link.ModemPreset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SessionCsvTest {

    private fun csv(vararg messages: Message, parameters: LinkParameters = LinkParameters(distanceKm = 1.0)) =
        SessionCsv.build(messages.toList(), parameters, LinkThresholds(), acceptUnknownHops = false) { "n$it" }
            .trimEnd().split("\r\n")

    private fun campos(linea: String) = linea.split(",").zip(SessionCsv.HEADER).associate { (v, k) -> k to v }

    private fun recibido(hops: Int?, texto: String = "hola") = Message(
        id = 7, fromNodeId = 2, toNodeId = 1, timeStampMs = 1000, content = texto,
        // la radio era un preset conocido: sin preset la medición se descarta (UNKNOWN_PRESET)
        status = MessageStatus.DELIVERED, signalQuality = LinkQuality(-95f, 4f, hops, preset = ModemPreset.LONG_FAST),
    )

    @Test
    fun encabezadoYUnaFilaPorMensaje() {
        val lines = csv(recibido(0), recibido(1))
        assertEquals(SessionCsv.HEADER.joinToString(","), lines[0])
        assertEquals(3, lines.size)
        lines.forEach { assertEquals(SessionCsv.HEADER.size, it.split(",").size) }
    }

    @Test
    fun medicionValidaTraeMargenesYNivel() {
        val f = csv(recibido(0))[1].split(",").zip(SessionCsv.HEADER).associate { (v, k) -> k to v }
        assertEquals("VALID", f["validez"])
        assertEquals("SOLID", f["nivel"])
        assertEquals(21.5, f.getValue("margen_peor_db").toDouble(), 0.1)
        assertEquals(23.3, f.getValue("perdida_extra_db").toDouble(), 0.1)
        assertEquals("1", f["distancia_km"])
        assertEquals("11", f["sf"])
        assertEquals("LONG_FAST", f["preset"])
    }

    @Test
    fun sinDistanciaLaColumnaQuedaVaciaYNoHayPerdidaExtra() {
        val f = campos(csv(recibido(0), parameters = LinkParameters())[1])
        assertEquals("", f["distancia_km"])
        assertEquals("", f["perdida_extra_db"])
        assertEquals("VALID", f["validez"])
    }

    // la medición de otro preset queda en el CSV con su preset, marcada y sin evaluar
    @Test
    fun medicionDeOtroPresetQuedaMarcada() {
        val m = recibido(0).copy(signalQuality = LinkQuality(-95f, 4f, 0, preset = ModemPreset.MEDIUM_FAST))
        val f = campos(csv(m)[1])
        assertEquals("MEDIUM_FAST", f["preset_medicion"])
        assertEquals("OTHER_PRESET", f["validez"])
        assertEquals("", f["margen_peor_db"])
        assertEquals("LONG_FAST", f["preset"])
    }

    @Test
    fun retransmitidoNoTraeMargenes() {
        val f = csv(recibido(2))[1].split(",").zip(SessionCsv.HEADER).associate { (v, k) -> k to v }
        assertEquals("RELAYED", f["validez"])
        assertEquals("", f["margen_peor_db"])
    }

    @Test
    fun mensajeDeOtroNodoNoTraeMargenes() {
        val lineas = SessionCsv.build(listOf(recibido(0)), LinkParameters(distanceKm = 1.0), LinkThresholds(), acceptUnknownHops = false, peerNodeNum = 99) { "n$it" }
            .trimEnd().split("\r\n")
        val f = lineas[1].split(",").zip(SessionCsv.HEADER).associate { (v, k) -> k to v }
        assertEquals("OTHER_NODE", f["validez"])
        assertEquals("", f["margen_peor_db"])
    }

    @Test
    fun enviadoTraeEstado() {
        val enviado = Message(9, 1, 2, 0, "ok", MessageStatus.FAILED, null)
        assertTrue(csv(enviado)[1].contains(",FAILED,"))
    }

    @Test
    fun textoConComasYComillasSeEscapa() {
        assertTrue(csv(recibido(0, texto = "hola, \"B\""))[1].contains("\"hola, \"\"B\"\"\""))
    }

    @Test
    fun textoConSaltoDeLineaSeEscapa() {
        assertTrue(csv(recibido(0, texto = "linea1\nlinea2"))[1].contains("\"linea1\nlinea2\""))
    }

    // un mensaje que empieza con = + - @ tab o CR se neutraliza con una comilla simple
    @Test
    fun celdasDeTextoConFormulaSeNeutralizan() {
        assertEquals("'=HYPERLINK(x)", campos(csv(recibido(0, texto = "=HYPERLINK(x)"))[1])["texto"])
        assertEquals("'@SUM(A1)", campos(csv(recibido(0, texto = "@SUM(A1)"))[1])["texto"])
        assertEquals("'-2+3", campos(csv(recibido(0, texto = "-2+3"))[1])["texto"])
        assertTrue(csv(recibido(0, texto = "\tcmd"))[1].contains(",'\tcmd,"))
    }

    @Test
    fun nombresDeNodoConFormulaSeNeutralizan() {
        val lineas = SessionCsv.build(listOf(recibido(0)), LinkParameters(distanceKm = 1.0), LinkThresholds(), acceptUnknownHops = false) { "+nodo" }
            .trimEnd().split("\r\n")
        val f = campos(lineas[1])
        assertEquals("'+nodo", f["origen"])
        assertEquals("'+nodo", f["destino"])
    }

    // los números negativos no llevan comilla: van por otro camino
    @Test
    fun losNumerosNegativosNoSeNeutralizan() {
        val f = campos(csv(recibido(0), parameters = LinkParameters(txPowerDbm = -10.0, distanceKm = 1.0))[1])
        assertEquals("-95", f["rssi_dbm"])
        assertEquals("-10", f["ptx_dbm"])
    }

    @Test
    fun distanciasYMargenesSinNotacionCientifica() {
        val linea = csv(recibido(0), parameters = LinkParameters(distanceKm = 0.0005))[1]
        assertEquals("0.0005", campos(linea)["distancia_km"])
        assertFalse(linea.contains("E-"))
        assertEquals("12345.678", campos(csv(recibido(0), parameters = LinkParameters(distanceKm = 12345.678))[1])["distancia_km"])
    }
}
