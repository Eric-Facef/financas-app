package com.eric.financas.pluggy;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;

/**
 * Converte a data da Pluggy para a data local do lançamento.
 * <p>
 * A Pluggy manda instantes em UTC. Um Pix das 21h23 de 30/11 em São Paulo chega como
 * 2026-12-01T00:23Z e cairia no dia errado se usássemos a data UTC direto.
 * Exceção: instante exatamente à meia-noite UTC (00:00:00.000Z) é a forma como alguns
 * conectores mandam uma data sem hora; nesse caso a data vale como está.
 */
public final class PluggyDates {

    private PluggyDates() {
    }

    public static LocalDate toLocalDate(String raw, ZoneId zone) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Data ausente");
        }
        String s = raw.trim();
        try {
            if (s.length() == 10) {
                return LocalDate.parse(s);
            }
            if (hasOffset(s)) {
                OffsetDateTime odt = OffsetDateTime.parse(s);
                Instant instant = odt.toInstant();
                if (isUtcMidnight(instant)) {
                    return instant.atOffset(ZoneOffset.UTC).toLocalDate();
                }
                return instant.atZone(zone).toLocalDate();
            }
            // sem fuso informado: já é horário local
            return LocalDateTime.parse(s).toLocalDate();
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Data inválida: " + raw, e);
        }
    }

    private static boolean hasOffset(String s) {
        return s.endsWith("Z") || s.endsWith("z") || s.matches(".*[+-]\\d{2}:?\\d{2}$");
    }

    private static boolean isUtcMidnight(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC).toLocalTime().equals(java.time.LocalTime.MIDNIGHT);
    }
}
