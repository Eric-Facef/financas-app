package com.eric.financas.pluggy;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Transação do banco já normalizada para o que o app precisa.
 *
 * @param amount               sempre positivo, 2 casas
 * @param credit               true = entrada, false = saída
 * @param counterpartDocument  CPF/CNPJ (só dígitos) da outra ponta: destinatário numa saída, pagador numa entrada
 */
public record BankTransaction(
        String id,
        LocalDate date,
        BigDecimal amount,
        boolean credit,
        String description,
        String pluggyCategory,
        String operationType,
        String counterpartDocument,
        String counterpartName
) {
}
