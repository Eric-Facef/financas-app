package com.eric.financas.pluggy.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * A conexão com o banco (itemId). "status": UPDATED, UPDATING, LOGIN_ERROR, OUTDATED, WAITING_USER_INPUT...
 * "lastUpdatedAt": quando a Pluggy buscou dados no banco pela última vez (ISO-8601, UTC).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PluggyItem(String id, String status, String executionStatus, String lastUpdatedAt) {
}
