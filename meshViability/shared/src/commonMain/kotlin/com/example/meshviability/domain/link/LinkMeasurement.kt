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
    // llegó con otro preset: otra sensibilidad, no se mezcla con las del preset actual
    OTHER_PRESET,
    // la radio no era un preset que la app conoce: no hay sensibilidad con qué compararla
    UNKNOWN_PRESET,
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

// validez de un mensaje como medición del enlace con peerNodeNum (null = no se filtra por nodo),
// con la radio en currentPreset (null = no se filtra por preset). Una medición cuya radio la app no
// conocía (measuredWith null) no se mezcla con las que sí: no se sabe con qué sensibilidad se recibió
fun Message.measurementValidity(
    peerNodeNum: Int?,
    acceptUnknownHops: Boolean = false,
    currentPreset: ModemPreset? = null,
): MeasurementValidity? =
    linkSample()?.let { s ->
        val measuredWith = s.quality.preset
        when {
            peerNodeNum != null && s.nodeNum != peerNodeNum -> MeasurementValidity.OTHER_NODE
            currentPreset != null && measuredWith == null -> MeasurementValidity.UNKNOWN_PRESET
            currentPreset != null && measuredWith != currentPreset -> MeasurementValidity.OTHER_PRESET
            else -> s.quality.validity(acceptUnknownHops)
        }
    }

// el nodo B: el que eligió el usuario si sigue en la lista, si no el primero conocido
fun effectivePeer(selected: Int?, remoteNodeNums: List<Int>): Int? = selected?.takeIf { it in remoteNodeNums } ?: remoteNodeNums.firstOrNull()

object MeasurementLimits {
    // por encima de esto los nodos están muy cerca: el SNR del SX126x se satura (≈ +10 dB)
    const val STRONG_SIGNAL_DBM = -50.0
    // tolerancia de medición: una pérdida extra menor que −3 dB no tiene explicación física
    const val FREE_SPACE_TOLERANCE_DB = 3.0
}

data class LinkEvaluation(
    val margin: LinkMargin,
    val level: LinkLevel,
    // null si no se ingresó la distancia real: sin distancia no hay con qué comparar
    val expectedRssiDbm: Double?,
    // positiva: el enlace real pierde más que el espacio libre
    val extraLossDb: Double?,
    // RSSI muy alto: el margen por SNR no dice nada del alcance
    val strongSignal: Boolean,
) {
    // llegó más señal que en espacio libre: casi seguro la distancia o las ganancias están mal
    val betterThanFreeSpace: Boolean
        get() = extraLossDb != null && extraLossDb < -MeasurementLimits.FREE_SPACE_TOLERANCE_DB
}

fun LinkQuality.evaluate(
    parameters: LinkParameters,
    thresholds: LinkThresholds = LinkThresholds(),
): LinkEvaluation {
    // con el preset con el que llegó el paquete, si se conoce: SF y ancho de banda fijan la sensibilidad
    val p = preset?.let { parameters.copy(preset = it) } ?: parameters
    val margin = margin(p)
    val expected = p.expectedRssiDbm
    return LinkEvaluation(
        margin = margin,
        level = margin.level(thresholds),
        expectedRssiDbm = expected,
        extraLossDb = expected?.let { it - rssiDbm },
        strongSignal = rssiDbm > MeasurementLimits.STRONG_SIGNAL_DBM,
    )
}
