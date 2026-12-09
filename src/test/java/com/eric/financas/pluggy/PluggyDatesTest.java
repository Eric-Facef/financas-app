package com.eric.financas.pluggy;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PluggyDatesTest {

    private static final ZoneId SP = ZoneId.of("America/Sao_Paulo");

    @Test
    void utcEarlyMorningBecomesPreviousDayInSaoPaulo() {
        // 00:23 UTC de 01/12 = 21:23 de 30/11 em São Paulo
        assertEquals(LocalDate.of(2026, 11, 30), PluggyDates.toLocalDate("2026-12-01T00:23:15.827Z", SP));
    }

    @Test
    void utcEveningStaysOnSameDay() {
        assertEquals(LocalDate.of(2026, 12, 1), PluggyDates.toLocalDate("2026-12-01T22:17:19.362Z", SP));
    }

    @Test
    void utcMidnightIsTreatedAsDateOnly() {
        assertEquals(LocalDate.of(2026, 12, 1), PluggyDates.toLocalDate("2026-12-01T00:00:00.000Z", SP));
    }

    @Test
    void plainDateAndLocalDateTime() {
        assertEquals(LocalDate.of(2026, 12, 1), PluggyDates.toLocalDate("2026-12-01", SP));
        assertEquals(LocalDate.of(2026, 12, 1), PluggyDates.toLocalDate("2026-12-01T10:00:00", SP));
    }

    @Test
    void offsetIsConverted() {
        assertEquals(LocalDate.of(2026, 11, 30), PluggyDates.toLocalDate("2026-12-01T01:00:00+00:00", SP));
    }

    @Test
    void invalidDateThrows() {
        assertThrows(IllegalArgumentException.class, () -> PluggyDates.toLocalDate("lixo", SP));
        assertThrows(IllegalArgumentException.class, () -> PluggyDates.toLocalDate(" ", SP));
    }
}
