package com.eric.financas.pluggy;

import com.eric.financas.pluggy.dto.PluggyItem;
import com.eric.financas.pluggy.dto.PluggyPage;
import com.eric.financas.pluggy.dto.PluggyTransaction;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Cliente mínimo da API da Pluggy: autentica (apiKey dura ~2h), consulta o status da conexão e lê as
 * transações (GET /v2/transactions, paginação por cursor). Só leitura: o Meu Pluggy não aceita pedido de
 * atualização por API (HTTP 400 MEU_PLUGGY_ITEM_UPDATE_NOT_ALLOWED); ele se atualiza sozinho.
 */
@Slf4j
@Component
public class PluggyClient {

    private static final int MAX_PAGES = 40;
    private static final String KEY_HEADER = "X-API-KEY";

    private final PluggyProperties props;
    private final RestClient http;

    private String apiKey;
    private Instant apiKeyExpiresAt = Instant.EPOCH;

    public PluggyClient(PluggyProperties props) {
        this.props = props;
        // Cliente moderno do JDK (java.net.http), com HTTP/2 e timeouts
        var jdkClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        var factory = new JdkClientHttpRequestFactory(jdkClient);
        factory.setReadTimeout(Duration.ofSeconds(60));
        this.http = RestClient.builder().baseUrl(props.baseUrl()).requestFactory(factory).build();
    }

    /** Estado atual da conexão com o banco. */
    public PluggyItem fetchItem() {
        return call(() -> http.get().uri("/items/{id}", props.itemId())
                .header(KEY_HEADER, key())
                .retrieve().body(PluggyItem.class));
    }

    /** Todas as transações da conta desde dateFrom, seguindo o cursor até acabar. */
    public List<PluggyTransaction> fetchTransactions(Instant dateFrom) {
        List<PluggyTransaction> all = new ArrayList<>();
        String next = null;
        for (int page = 0; page < MAX_PAGES; page++) {
            final String cursor = next;
            PluggyPage result = call(() -> cursor == null
                    ? http.get().uri("/v2/transactions?accountId={a}&dateFrom={d}", props.accountId(), dateFrom.toString())
                            .header(KEY_HEADER, key()).retrieve().body(PluggyPage.class)
                    : http.get().uri(cursorUri(cursor))
                            .header(KEY_HEADER, key()).retrieve().body(PluggyPage.class));
            if (result == null) {
                break;
            }
            if (result.results() != null) {
                all.addAll(result.results());
            }
            next = result.next();
            if (next == null || next.isBlank()) {
                return all;
            }
        }
        log.warn("Pluggy: parei após {} páginas de transações (ainda havia mais)", MAX_PAGES);
        return all;
    }

    // ------------------------------------------------------------ internos

    /** O "next" da Pluggy é a query string pronta (começa com "?"): anexamos como veio, sem reescrever. */
    private URI cursorUri(String next) {
        if (!next.startsWith("?")) {
            throw new PluggyException(0, "Cursor de paginação inesperado vindo da Pluggy");
        }
        try {
            return URI.create(props.baseUrl() + "/v2/transactions" + next);
        } catch (IllegalArgumentException e) {
            throw new PluggyException(0, "Cursor de paginação inválido vindo da Pluggy");
        }
    }

    private synchronized String key() {
        if (apiKey == null || Instant.now().isAfter(apiKeyExpiresAt)) {
            AuthResponse res = http.post().uri("/auth")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("clientId", props.clientId(), "clientSecret", props.clientSecret()))
                    .retrieve().body(AuthResponse.class);
            if (res == null || res.apiKey() == null || res.apiKey().isBlank()) {
                throw new PluggyException(0, "A Pluggy não devolveu a chave de acesso");
            }
            apiKey = res.apiKey();
            apiKeyExpiresAt = Instant.now().plus(Duration.ofMinutes(110));
        }
        return apiKey;
    }

    private synchronized void invalidateKey() {
        apiKey = null;
        apiKeyExpiresAt = Instant.EPOCH;
    }

    /** Executa a chamada; em 401 renova a chave e tenta mais uma vez. Erros viram PluggyException sem segredos. */
    private <T> T call(Supplier<T> action) {
        for (int attempt = 1; ; attempt++) {
            try {
                return action.get();
            } catch (RestClientResponseException e) {
                int status = e.getStatusCode().value();
                if (status == 401 && attempt == 1) {
                    invalidateKey();
                    continue;
                }
                log.warn("Pluggy: HTTP {} ({})", status, abbreviate(e.getResponseBodyAsString()));
                throw new PluggyException(status, "A Pluggy respondeu HTTP " + status);
            } catch (ResourceAccessException e) {
                // A causa real (timeout, DNS, TLS...) fica só no log do servidor; nunca contém segredos
                Throwable cause = e.getMostSpecificCause();
                log.warn("Pluggy: sem resposta ({}: {})", cause.getClass().getSimpleName(), cause.getMessage());
                throw new PluggyException(0, "Sem resposta da Pluggy (rede ou tempo esgotado)");
            }
        }
    }

    private static String abbreviate(String body) {
        if (body == null) return "";
        String b = body.replaceAll("\\s+", " ").trim();
        return b.length() > 200 ? b.substring(0, 200) + "…" : b;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record AuthResponse(String apiKey) {
    }
}
