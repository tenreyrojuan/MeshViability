package com.example.meshviability.ui

import com.example.meshviability.domain.formatPlainDecimal
import kotlin.test.Test
import kotlin.test.assertEquals

class FormatTest {

    private val hora = 60 * 60 * 1000L
    private val minuto = 60 * 1000L

    @Test
    fun horaDeRelojEnUtc() {
        assertEquals("00:00", formatClockTime(0L, utcOffsetMs = 0L))
        assertEquals("14:30", formatClockTime(14 * hora + 30 * minuto, utcOffsetMs = 0L))
    }

    @Test
    fun losSegundosNoRedondeanParaArriba() {
        assertEquals("23:59", formatClockTime(24 * hora - 1, utcOffsetMs = 0L))
    }

    @Test
    fun laZonaHorariaCorreLaHora() {
        // 14:30 UTC son 11:30 en Argentina (UTC−3)
        assertEquals("11:30", formatClockTime(14 * hora + 30 * minuto, utcOffsetMs = -3 * hora))
    }

    @Test
    fun cruzarLaMedianocheDaLaHoraDelOtroDia() {
        // 01:00 UTC en Argentina son las 22:00 del día anterior; 23:00 UTC en UTC+2 es la 01:00 del siguiente
        assertEquals("22:00", formatClockTime(1 * hora, utcOffsetMs = -3 * hora))
        assertEquals("01:00", formatClockTime(23 * hora, utcOffsetMs = 2 * hora))
    }

    @Test
    fun formatElapsedSigueSiendoRelativoALaSesion() {
        assertEquals("+03:12", formatElapsed(fromMs = 10_000L, toMs = 10_000L + 192_000L))
    }

    @Test
    fun decimalPlanoSinNotacionCientifica() {
        assertEquals("0.0005", formatPlainDecimal(0.0005, 6))
        assertEquals("1.5", formatPlainDecimal(1.5, 6))
        assertEquals("12345.678", formatPlainDecimal(12345.678, 6))
        assertEquals("1500", formatPlainDecimal(1500.0, 6))
        assertEquals("-2.25", formatPlainDecimal(-2.25, 6))
        assertEquals("0.0000004", formatPlainDecimal(4e-7, 9))
    }

    @Test
    fun decimalPlanoNoMuestraCerosNiMenosCero() {
        assertEquals("0", formatPlainDecimal(0.0, 6))
        assertEquals("0", formatPlainDecimal(-0.0, 6))
        // bajo la precisión pedida: queda en cero y no en "-0"
        assertEquals("0", formatPlainDecimal(-1e-9, 6))
        assertEquals("0.3", formatPlainDecimal(0.1 + 0.2, 6))
    }

    @Test
    fun formatInputUsaPuntoYNoMuestraNotacionCientifica() {
        assertEquals("1.5", formatInput(1.5))
        assertEquals("1500", formatInput(1500.0))
        assertEquals("0.0005", formatInput(0.0005))
        assertEquals("12,5", formatInputComma(12.5))
    }
}
