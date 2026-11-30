package com.example.meshviability.domain.entities

enum class MessageStatus {
    PENDING,
    // el destinatario confirmó (o, en broadcast, alguien lo retransmitió)
    DELIVERED,
    // no llegó la confirmación a tiempo (reintentos del nodo agotados o timeout de la app),
    // o el paquete no salió / fue rechazado (sin canal, muy grande, duty cycle, PKI…).
    // Si después llega el ACK del destinatario, pasa a DELIVERED.
    FAILED,
}

data class LinkQuality(
    val rssiDbm : Float, // señal
    val snrDb : Float,  // relacion señal ruido
    val hops : Int?, // saltos. Por cuantos nodos pasaron por la señal. Puede no haber
    val viaMqtt: Boolean = false,
)

data class Message (
    val id: Int,
    val fromNodeId: Int,
    val toNodeId: Int,
    val timeStampMs: Long,
    val content : String,
    val status: MessageStatus,
    val signalQuality : LinkQuality?
)

// confirmación de entrega de un mensaje enviado; fromNodeId = quién la generó
data class DeliveryUpdate(
    val messageId: Int,
    val status: MessageStatus,
    val fromNodeId: Int,
)