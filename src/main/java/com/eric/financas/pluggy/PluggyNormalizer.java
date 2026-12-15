package com.eric.financas.pluggy;

import com.eric.financas.pluggy.dto.PluggyTransaction;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.ZoneId;
import java.util.Optional;

/** PluggyTransaction -> BankTransaction. Devolve vazio para o que não deve ser importado. */
public final class PluggyNormalizer {

    static final int MAX_DESCRIPTION = 160;

    private PluggyNormalizer() {
    }

    public static Optional<BankTransaction> normalize(PluggyTransaction t, ZoneId zone) {
        if (t == null || t.id() == null || t.id().isBlank() || t.amount() == null || t.date() == null) {
            return Optional.empty();
        }
        // Só o que o banco já confirmou: pendentes mudam de valor/data e duplicariam.
        if (t.status() != null && !"POSTED".equalsIgnoreCase(t.status())) {
            return Optional.empty();
        }
        if (t.amount().signum() == 0) {
            return Optional.empty();
        }

        boolean credit = isCredit(t);
        BigDecimal amount = t.amount().abs().setScale(2, RoundingMode.HALF_UP);

        PluggyTransaction.Party counterpart = null;
        if (t.paymentData() != null) {
            counterpart = credit ? t.paymentData().payer() : t.paymentData().receiver();
        }
        String doc = counterpart != null && counterpart.documentNumber() != null
                ? digitsOnly(counterpart.documentNumber().value()) : "";
        String name = counterpart != null ? blankToNull(counterpart.name()) : null;
        String account = counterpart != null ? normalizeAccount(counterpart.accountNumber()) : null;

        return Optional.of(new BankTransaction(
                t.id().trim(),
                PluggyDates.toLocalDate(t.date(), zone),
                amount,
                credit,
                buildDescription(t, name),
                t.category(),
                t.operationType(),
                doc.isEmpty() ? null : doc,
                name,
                account));
    }

    /** Só dígitos e sem zeros à esquerda: "00000000000510005985-7" vira "5100059857". Vazio vira null. */
    static String normalizeAccount(String raw) {
        if (raw == null) {
            return null;
        }
        String digits = raw.replaceAll("\\D", "").replaceFirst("^0+", "");
        return digits.isEmpty() ? null : digits;
    }

    private static boolean isCredit(PluggyTransaction t) {
        if ("CREDIT".equalsIgnoreCase(t.type())) return true;
        if ("DEBIT".equalsIgnoreCase(t.type())) return false;
        return t.amount().signum() > 0;   // sem "type": o sinal manda
    }

    static String buildDescription(PluggyTransaction t, String counterpartName) {
        String base = clean(t.description());
        if (base.isEmpty()) base = clean(t.descriptionRaw());
        if (base.isEmpty()) base = "Lançamento bancário";

        // "PIX ENVIADO" sozinho: se o banco mandou o nome da outra ponta, acrescenta
        if (counterpartName != null && !base.toUpperCase().contains(counterpartName.toUpperCase())) {
            String up = base.toUpperCase();
            if (up.equals("PIX ENVIADO") || up.equals("PIX RECEBIDO")) {
                base = base + " " + clean(counterpartName);
            }
        }
        return base.length() > MAX_DESCRIPTION ? base.substring(0, MAX_DESCRIPTION).trim() : base;
    }

    static String digitsOnly(String s) {
        return s == null ? "" : s.replaceAll("\\D", "");
    }

    private static String clean(String s) {
        return s == null ? "" : s.trim().replaceAll("\\s+", " ");
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
