package com.example.meshviability.ui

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
}
