package com.example.meshviability.domain.entities

import com.example.meshviability.domain.link.ModemPreset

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
    // preset de la radio cuando llegó el paquete; null si no se conocía. Mediciones con presets
    // distintos no se comparan: el SF y el ancho de banda cambian la sensibilidad.
    val preset: ModemPreset? = null,
)

data class Message (
    val id: Int,
    val fromNodeId: Int,
    val toNodeId: Int,
    val timeStampMs: Long,
    val content : String,
    val status: MessageStatus,
    val signalQuality : LinkQuality?,
    // en un mensaje propio: señal con la que llegó el ACK del destinatario (también mide el enlace)
    val ackSignal: LinkQuality? = null,
)

// confirmación de entrega de un mensaje enviado; fromNodeId = quién la generó.
// signal: cómo llegó la confirmación por radio (null si no vino por radio)
data class DeliveryUpdate(
    val messageId: Int,
    val status: MessageStatus,
    val fromNodeId: Int,
    val signal: LinkQuality? = null,
)