package com.eric.financas.pluggy.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;

/**
 * Transação como a Pluggy devolve em GET /v2/transactions. Só os campos que o app usa;
 * o resto é ignorado e nunca é gravado (o JSON cru traz CPF e nome de terceiros).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PluggyTransaction(
        String id,
        String description,
        String descriptionRaw,
        BigDecimal amount,
        /** ISO-8601 em UTC (ex.: 2026-12-01T22:17:19.362Z) ou só a data. */
        String date,
        String category,
        String categoryId,
        /** POSTED (confirmada) ou PENDING. */
        String status,
        /** DEBIT (saída) ou CREDIT (entrada). */
        String type,
        String operationType,
        PaymentData paymentData,
        Merchant merchant
) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PaymentData(Party payer, Party receiver, String paymentMethod) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Party(String name, DocumentNumber documentNumber, String accountNumber) {
        public Party(String name, DocumentNumber documentNumber) {
            this(name, documentNumber, null);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DocumentNumber(String type, String value) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Merchant(String businessName, String cnpj) {
    }
}
