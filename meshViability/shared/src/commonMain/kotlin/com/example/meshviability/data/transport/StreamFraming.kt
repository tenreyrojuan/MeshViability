package com.example.meshviability.data.transport

/**
 * Framing de la API por puerto serie de Meshtastic: 0x94 0xC3, largo en 2 bytes
 * (big endian) y el protobuf. Lo que llega fuera de un frame es el log de texto del firmware.
 */
object StreamFraming {
    const val START1: Byte = 0x94.toByte()
    const val START2: Byte = 0xC3.toByte()
    const val MAX_PAYLOAD = 512
    private const val BYTE_MASK = 0xFF
    private const val BITS_PER_BYTE = 8

    // se manda antes del primer frame para despertar la consola del nodo
    val WAKE: ByteArray = ByteArray(32) { START2 }

    fun frame(payload: ByteArray): ByteArray {
        require(payload.size <= MAX_PAYLOAD) { "Paquete demasiado grande: ${payload.size} bytes" }
        return byteArrayOf(
            START1,
            START2,
            (payload.size shr BITS_PER_BYTE).toByte(),
            (payload.size and BYTE_MASK).toByte(),
        ) + payload
    }

    fun header(msb: Byte, lsb: Byte): Int =
        ((msb.toInt() and BYTE_MASK) shl BITS_PER_BYTE) or (lsb.toInt() and BYTE_MASK)
}

/**
 * Separa los frames de un flujo de bytes que puede llegar cortado en cualquier punto.
 * Si una cabecera no es válida (largo > MAX_PAYLOAD) se descarta solo el primer 0x94 y se
 * vuelve a buscar desde el byte siguiente: el frame real puede empezar dentro de la cabecera falsa.
 */
class StreamDeframer {
    // bytes todavía sin resolver: basura de log, o el comienzo de un frame que espera más datos
    private val pending = ArrayDeque<Byte>()

    fun feed(bytes: ByteArray, count: Int = bytes.size): List<ByteArray> {
        for (i in 0 until count) pending.addLast(bytes[i])
        val frames = mutableListOf<ByteArray>()
        while (true) {
            frames += nextFrame() ?: break
        }
        return frames
    }

    // devuelve el próximo frame completo, o null si falta más flujo
    private fun nextFrame(): ByteArray? {
        while (true) {
            // lo que no empieza con 0x94 es log de texto del firmware
            while (pending.isNotEmpty() && pending.first() != StreamFraming.START1) pending.removeFirst()
            if (pending.size < 2) return null
            if (pending[1] != StreamFraming.START2) {
                pending.removeFirst()
                continue
            }
            if (pending.size < HEADER_SIZE) return null
            val length = StreamFraming.header(pending[2], pending[3])
            if (length > StreamFraming.MAX_PAYLOAD) {
                pending.removeFirst()
                continue
            }
            if (pending.size < HEADER_SIZE + length) return null
            repeat(HEADER_SIZE) { pending.removeFirst() }
            return ByteArray(length) { pending.removeFirst() }
        }
    }

    private companion object {
        const val HEADER_SIZE = 4
    }
}
