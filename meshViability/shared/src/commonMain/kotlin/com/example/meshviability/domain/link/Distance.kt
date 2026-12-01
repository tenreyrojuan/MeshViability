package com.example.meshviability.domain.link

import kotlin.math.roundToLong

// unidad en la que el usuario escribe la distancia; los cálculos usan km
enum class DistanceUnit(val symbol: String, val kmPerUnit: Double) {
    METERS("m", 0.001),
    KILOMETERS("km", 1.0);

    fun toKm(value: Double): Double = value * kmPerUnit

    // redondeado para que 0,3 km no se muestre como 299,99999999999994 m
    fun fromKm(km: Double): Double = (km / kmPerUnit * ROUNDING).roundToLong() / ROUNDING

    companion object {
        // más allá no hay enlace LoRa terrestre directo; casi seguro es un error de unidad
        const val MAX_KM = 1000.0
        private const val ROUNDING = 1e6
    }
}
