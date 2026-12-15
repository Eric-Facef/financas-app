package com.eric.financas.pluggy;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PluggyCategoryMapperTest {

    private static BankTransaction tx(boolean credit, String description, String category) {
        return new BankTransaction("x", LocalDate.of(2026, 12, 1), BigDecimal.ONE, credit, description, category,
                null, null, null, null);
    }

    @Test
    void mapsKnownKeywords() {
        assertEquals("Alimentação", PluggyCategoryMapper.suggestedName(tx(false, "COMPRA MERCADO SAO JOAO", "Groceries")));
        assertEquals("Transporte", PluggyCategoryMapper.suggestedName(tx(false, "UBER *TRIP", "Taxi and ride-hailing")));
        assertEquals("Salário", PluggyCategoryMapper.suggestedName(tx(true, "SALARIO EMPRESA", "Salary")));
    }

    @Test
    void unknownFallsBackToDefaults() {
        assertEquals("Outros", PluggyCategoryMapper.suggestedName(tx(false, "PIX ENVIADO FF TECNOLOGIA LTDA", "Services")));
        assertEquals("Outros", PluggyCategoryMapper.suggestedName(tx(false, "PIX ENVIADO", "Transfer - PIX")));
        assertEquals("Outras receitas", PluggyCategoryMapper.suggestedName(tx(true, "PIX RECEBIDO", "Transfer - PIX")));
    }
}
