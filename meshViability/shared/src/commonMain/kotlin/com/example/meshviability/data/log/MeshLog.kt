package com.example.meshviability.data.log

import com.example.meshviability.data.protocol.MeshProtocolClient
import com.example.meshviability.ui.localUtcOffsetMs
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/** Registro de lo que pasa con el nodo; sale por consola (la terminal de gradle run, o logcat en Android). */
object MeshLog {
    var enabled: Boolean = true
    var sink: (String) -> Unit = ::println      // reemplazable en tests
    var clock: () -> Long = ::ahoraMs           // epoch ms

    fun log(tag: String, message: String) {
        if (!enabled) return
        sink("${horaLocal(clock())} [$tag] $message")
    }
}

@OptIn(ExperimentalTime::class)
private fun ahoraMs(): Long = Clock.System.now().toEpochMilliseconds()

// "!0a0a0a0a" es como Meshtastic muestra un número de nodo; el broadcast se muestra como "todos"
fun nodeHex(num: Int): String =
    if (num == MeshProtocolClient.BROADCAST) "todos" else "!" + num.toUInt().toString(16).padStart(8, '0')

// hora local "HH:mm:ss.SSS" de un instante (epoch en ms)
private fun horaLocal(epochMs: Long): String {
    val msDelDia = (epochMs + localUtcOffsetMs(epochMs)).mod(DIA_MS)
    val horas = msDelDia.floorDiv(HORA_MS)
    val minutos = msDelDia.floorDiv(MINUTO_MS).mod(60L)
    val segundos = msDelDia.floorDiv(1_000L).mod(60L)
    val milisegundos = msDelDia.mod(1_000L)
    return "${horas.pad(2)}:${minutos.pad(2)}:${segundos.pad(2)}.${milisegundos.pad(3)}"
}

private fun Long.pad(largo: Int): String = toString().padStart(largo, '0')

private const val MINUTO_MS = 60_000L
private const val HORA_MS = 60 * MINUTO_MS
private const val DIA_MS = 24 * HORA_MS
