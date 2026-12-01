package com.example.meshviability.domain.link

import com.example.meshviability.domain.entities.LinkQuality
import com.example.meshviability.domain.entities.Message

// Solo un paquete directo (0 saltos) mide el enlace A–B. En uno retransmitido,
// RSSI y SNR son del último salto.
enum class MeasurementValidity {
    VALID,
    RELAYED,
    UNKNOWN_HOPS,
    VIA_MQTT,
    // llegó de un nodo que no es el B del enlace que se mide
    OTHER_NODE,
}

fun LinkQuality.validity(acceptUnknownHops: Boolean = false): MeasurementValidity = when {
    viaMqtt -> MeasurementValidity.VIA_MQTT
    hops == null -> if (acceptUnknownHops) MeasurementValidity.VALID else MeasurementValidity.UNKNOWN_HOPS
    hops > 0 -> MeasurementValidity.RELAYED
    else -> MeasurementValidity.VALID
}

// una medición del enlace: la señal con la que llegó un paquete del nodo nodeNum
data class LinkSample(val nodeNum: Int, val quality: LinkQuality, val fromAck: Boolean)

// lo que un mensaje aporta a la medición: un texto recibido mide con su propia señal; uno propio,
// con la del ACK del destinatario (así se mide aunque el otro nodo solo confirme y no conteste)
fun Message.linkSample(): LinkSample? =
    signalQuality?.let { LinkSample(fromNodeId, it, fromAck = false) }
        ?: ackSignal?.let { LinkSample(toNodeId, it, fromAck = true) }

// validez de un mensaje como medición del enlace con peerNodeNum (null = no se filtra por nodo)
fun Message.measurementValidity(peerNodeNum: Int?, acceptUnknownHops: Boolean = false): MeasurementValidity? =
    linkSample()?.let { s ->
        if (peerNodeNum != null && s.nodeNum != peerNodeNum) MeasurementValidity.OTHER_NODE else s.quality.validity(acceptUnknownHops)
    }

// el nodo B: el que eligió el usuario si sigue en la lista, si no el primero conocido
fun effectivePeer(selected: Int?, remoteNodeNums: List<Int>): Int? = selected?.takeIf { it in remoteNodeNums } ?: remoteNodeNums.firstOrNull()

data class LinkEvaluation(
    val margin: LinkMargin,
    val level: LinkLevel,
    val expectedRssiDbm: Double,
    // positiva: el enlace real pierde más que el espacio libre
    val extraLossDb: Double,
)

fun LinkQuality.evaluate(
    parameters: LinkParameters,
    thresholds: LinkThresholds = LinkThresholds(),
): LinkEvaluation {
    val margin = margin(parameters)
    val expected = parameters.predict().rxPowerDbm
    return LinkEvaluation(
        margin = margin,
        level = margin.level(thresholds),
        expectedRssiDbm = expected,
        extraLossDb = expected - rssiDbm,
    )
}
