package com.eric.financas.pluggy;

import com.eric.financas.pluggy.dto.PluggyTransaction;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PluggyNormalizerTest {

    private static final ZoneId SP = ZoneId.of("America/Sao_Paulo");

    private static PluggyTransaction.Party party(String name, String cpf) {
        return new PluggyTransaction.Party(name, new PluggyTransaction.DocumentNumber("CPF", cpf));
    }

    private static PluggyTransaction tx(String desc, String amount, String date, String type, String status,
                                        PluggyTransaction.Party payer, PluggyTransaction.Party receiver) {
        return new PluggyTransaction("id-1", desc, desc, new BigDecimal(amount), date, "Transfer - PIX", null,
                status, type, "PIX", new PluggyTransaction.PaymentData(payer, receiver, "PIX"), null);
    }

    @Test
    void pixSentToPersonUsesReceiverDocumentAndName() {
        var n = PluggyNormalizer.normalize(tx("PIX ENVIADO   ", "-98.97", "2026-12-01T22:17:19.362Z", "DEBIT", "POSTED",
                party(null, ""), party("Fulana de Tal", "111.444.777-35")), SP).orElseThrow();

        assertEquals(new BigDecimal("98.97"), n.amount());
        assertFalse(n.credit());
        assertEquals("11144477735", n.counterpartDocument());
        assertEquals("PIX ENVIADO Fulana de Tal", n.description());
        assertEquals(LocalDate.of(2026, 12, 1), n.date());
    }

    @Test
    void pixReceivedUsesPayerDocument() {
        var n = PluggyNormalizer.normalize(tx("PIX RECEBIDO    ", "98.97", "2026-12-01T22:16:05.675Z", "CREDIT", "POSTED",
                party(null, "111.444.777-35"), party(null, "")), SP).orElseThrow();

        assertTrue(n.credit());
        assertEquals("11144477735", n.counterpartDocument());
        assertEquals("PIX RECEBIDO", n.description());
    }

    @Test
    void pixToCompanyKeepsNameOnceAndConvertsDate() {
        var n = PluggyNormalizer.normalize(tx("PIX ENVIADO   FF TECNOLOGIA LTDA", "-9.9", "2026-12-01T00:23:15.827Z",
                "DEBIT", "POSTED", party(null, ""),
                new PluggyTransaction.Party("FF TECNOLOGIA LTDA",
                        new PluggyTransaction.DocumentNumber("CNPJ", "63.400.101/0001-70"))), SP).orElseThrow();

        assertEquals("PIX ENVIADO FF TECNOLOGIA LTDA", n.description());
        assertEquals(new BigDecimal("9.90"), n.amount());
        assertEquals(LocalDate.of(2026, 11, 30), n.date());
        assertEquals("63400101000170", n.counterpartDocument());
    }

    @Test
    void emptyDocumentBecomesNull() {
        var n = PluggyNormalizer.normalize(tx("PIX ENVIADO", "-5", "2026-12-01T10:00:00Z", "DEBIT", "POSTED",
                party(null, ""), party(null, "")), SP).orElseThrow();
        assertNull(n.counterpartDocument());
    }

    @Test
    void pendingAndZeroAreIgnored() {
        assertTrue(PluggyNormalizer.normalize(tx("X", "-5", "2026-12-01T10:00:00Z", "DEBIT", "PENDING", null, null), SP).isEmpty());
        assertTrue(PluggyNormalizer.normalize(tx("X", "0", "2026-12-01T10:00:00Z", "DEBIT", "POSTED", null, null), SP).isEmpty());
    }

    @Test
    void missingTypeFallsBackToSignAndMissingStatusIsAccepted() {
        var t = new PluggyTransaction("s", "Compra", "Compra", new BigDecimal("-12.5"), "2026-12-01T10:00:00Z",
                "c", null, null, null, null, null, null);
        var n = PluggyNormalizer.normalize(t, SP).orElseThrow();
        assertFalse(n.credit());
        assertEquals(new BigDecimal("12.50"), n.amount());
    }

    @Test
    void longDescriptionIsTruncatedTo160() {
        var n = PluggyNormalizer.normalize(tx("X".repeat(300), "-1", "2026-12-01T10:00:00Z", "DEBIT", "POSTED", null, null), SP)
                .orElseThrow();
        assertEquals(160, n.description().length());
    }

    /** Garante que os DTOs leem o JSON real da Pluggy (campos extras são ignorados). */
    @Test
    void parsesRealPluggyJson() throws Exception {
        String json = """
                {"results":[{"id":"fc094f99","description":"PIX ENVIADO   FF TECNOLOGIA LTDA","descriptionRaw":"PIX ENVIADO",
                "currencyCode":"BRL","amount":-9.9,"date":"2026-12-01T00:23:15.827Z","category":"Services","categoryId":"07000000",
                "balance":null,"accountId":"acc","status":"POSTED","type":"DEBIT","operationType":"PIX","order":2,
                "paymentData":{"payer":{"name":null,"documentNumber":{"type":"CPF","value":""}},
                "receiver":{"name":"FF TECNOLOGIA LTDA","documentNumber":{"type":"CNPJ","value":"63.400.101/0001-70"},"routingNumber":"659"},
                "paymentMethod":"PIX","boletoMetadata":null},
                "merchant":{"cnae":"7490104","cnpj":"63400101000170","category":"Services","businessName":"FF TECNOLOGIA LTDA"}}],
                "next":"?accountId=acc&after=abc"}
                """;
        var page = new ObjectMapper().readValue(json, com.eric.financas.pluggy.dto.PluggyPage.class);

        assertEquals(1, page.results().size());
        assertEquals("?accountId=acc&after=abc", page.next());
        var n = PluggyNormalizer.normalize(page.results().get(0), SP).orElseThrow();
        assertEquals(new BigDecimal("9.90"), n.amount());
        assertEquals("63400101000170", n.counterpartDocument());
    }

    /** Pix da poupança (conta no nome de outra pessoa): a conta da outra ponta vem no payer, com zeros e traço. */
    @Test
    void counterpartAccountIsNormalizedFromPayer() throws Exception {
        String json = """
                {"results":[{"id":"p1","description":"PIX RECEBIDO   FULANA","amount":50,"date":"2026-12-14T10:08:01.273Z",
                "status":"POSTED","type":"CREDIT","operationType":"PIX",
                "paymentData":{"payer":{"accountNumber":"00000000000510005985-7","branchNumber":"6949",
                "documentNumber":{"type":"CPF","value":"111.444.777-35"},"routingNumber":"001"},
                "receiver":{"accountNumber":null,"documentNumber":{"type":"CPF","value":"529.982.247-25"}},
                "paymentMethod":"PIX"}}]}
                """;
        var page = new ObjectMapper().readValue(json, com.eric.financas.pluggy.dto.PluggyPage.class);
        var n = PluggyNormalizer.normalize(page.results().get(0), SP).orElseThrow();

        assertEquals("5100059857", n.counterpartAccount());
        assertEquals("11144477735", n.counterpartDocument());
    }

    @Test
    void missingAccountBecomesNull() {
        var n = PluggyNormalizer.normalize(tx("PIX ENVIADO", "-5", "2026-12-01T10:00:00Z", "DEBIT", "POSTED",
                party(null, ""), party(null, "111.444.777-35")), SP).orElseThrow();
        assertNull(n.counterpartAccount());
    }
}
