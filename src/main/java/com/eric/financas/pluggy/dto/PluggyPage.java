package com.eric.financas.pluggy.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/** Página de GET /v2/transactions: "next" é a query string pronta (com "?") da próxima página, ou null. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PluggyPage(List<PluggyTransaction> results, String next) {
}
