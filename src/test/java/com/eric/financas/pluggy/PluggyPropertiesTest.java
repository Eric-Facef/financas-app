package com.eric.financas.pluggy;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PluggyPropertiesTest {

    private static PluggyProperties withCpf(String cpf) {
        return new PluggyProperties(false, null, null, null, null, null, null, null, null, null, cpf, null, null);
    }

    private static PluggyProperties with(String cpf, String account) {
        return new PluggyProperties(false, null, null, null, null, null, null, null, null, null, cpf, account, null);
    }

    @Test
    void emptyConfigurationMatchesNothing() {
        PluggyProperties p = withCpf("");
        assertEquals(List.of(), p.transferCpfs());
        assertFalse(p.isTransferCpf("12345678900"));
        assertFalse(p.isTransferCpf(""));
        assertFalse(p.isTransferCpf(null));
    }

    @Test
    void singleCpfWithPunctuationStillWorks() {
        PluggyProperties p = withCpf("123.456.789-00");
        assertEquals(List.of("12345678900"), p.transferCpfs());
        assertTrue(p.isTransferCpf("12345678900"));
        assertFalse(p.isTransferCpf("99999999999"));
    }

    @Test
    void severalCpfsSeparatedByCommaOrSpace() {
        PluggyProperties p = withCpf("123.456.789-00, 98765432100 ; 11122233344,12345678900");
        assertEquals(List.of("12345678900", "98765432100", "11122233344"), p.transferCpfs());
        assertTrue(p.isTransferCpf("98765432100"));
        assertTrue(p.isTransferCpf("11122233344"));
        assertFalse(p.isTransferCpf("00000000000"));
    }

    @Test
    void accountIgnoresDashAndLeadingZeros() {
        PluggyProperties p = with("", "00000000000510005985-7");
        assertEquals(List.of("5100059857"), p.transferAccounts());
        assertTrue(p.isTransferCounterpart(null, "5100059857"));
        assertFalse(p.isTransferCounterpart(null, "6420604995"));   // outra conta da mesma pessoa
        assertFalse(p.isTransferCounterpart(null, null));           // banco não informou a conta
    }

    @Test
    void cpfAndAccountTogetherNeedBoth() {
        PluggyProperties p = with("111.444.777-35", "5100059857");
        assertTrue(p.isTransferCounterpart("11144477735", "5100059857"));
        assertFalse(p.isTransferCounterpart("11144477735", "1"));
        assertFalse(p.isTransferCounterpart("99999999999", "5100059857"));
    }

    @Test
    void nothingConfiguredNeverMatches() {
        assertFalse(with("", "").isTransferCounterpart("11144477735", "5100059857"));
    }
}
