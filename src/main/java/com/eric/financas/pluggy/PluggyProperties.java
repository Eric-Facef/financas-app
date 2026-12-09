package com.eric.financas.pluggy;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Locale;

/**
 * Configuração da integração com a Pluggy (Open Finance). Tudo vem de variáveis de ambiente
 * (ver application.yml e README); nenhum segredo vai no código nem no repositório.
 * Com enabled=false o app sobe normalmente, sem nenhuma chamada à Pluggy.
 */
@ConfigurationProperties(prefix = "app.pluggy")
public record PluggyProperties(
        boolean enabled,
        String baseUrl,
        String clientId,
        String clientSecret,
        /** itemId da conexão MeuPluggy (a conexão com o banco). */
        String itemId,
        /** id, na Pluggy, da conta corrente que será sincronizada. */
        String accountId,
        /** E-mail do usuário do app dono dessa conexão (só ele pode sincronizar). */
        String userEmail,
        /** Nome da conta corrente correspondente no app. */
        String checkingAccountName,
        /** Nome da poupança no app que recebe as transferências (Pix para/de quem tem o CPF abaixo). */
        String savingsAccountName,
        /** Nada anterior a esta data é importado (AAAA-MM-DD). */
        String cutoffDate,
        /** CPF (só dígitos) cujos Pix viram transferência para a poupança. Opcional. */
        String transferCpf,
        String syncCron
) {

    public PluggyProperties {
        baseUrl = isBlank(baseUrl) ? "https://api.pluggy.ai" : baseUrl.trim().replaceAll("/+$", "");
        userEmail = userEmail == null ? "" : userEmail.trim().toLowerCase(Locale.ROOT);
        checkingAccountName = isBlank(checkingAccountName) ? "Santander" : checkingAccountName.trim();
        savingsAccountName = isBlank(savingsAccountName) ? "Poupança BB" : savingsAccountName.trim();
        cutoffDate = cutoffDate == null ? "" : cutoffDate.trim();
        transferCpf = transferCpf == null ? "" : transferCpf.replaceAll("\\D", "");

        if (enabled) {
            requireNotBlank(clientId, "PLUGGY_CLIENT_ID");
            requireNotBlank(clientSecret, "PLUGGY_CLIENT_SECRET");
            requireNotBlank(itemId, "PLUGGY_ITEM_ID");
            requireNotBlank(accountId, "PLUGGY_ACCOUNT_ID");
            requireNotBlank(userEmail, "PLUGGY_USER_EMAIL");
            requireNotBlank(syncCron, "PLUGGY_SYNC_CRON");
            requireNotBlank(cutoffDate, "PLUGGY_CUTOFF_DATE");
            try {
                LocalDate.parse(cutoffDate);
            } catch (DateTimeParseException e) {
                throw new IllegalStateException("PLUGGY_CUTOFF_DATE inválido: use o formato AAAA-MM-DD (ex.: 2026-12-01)");
            }
        }
    }

    /** Data de corte já convertida (só chame com a integração ligada). */
    public LocalDate cutoff() {
        return LocalDate.parse(cutoffDate);
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static void requireNotBlank(String value, String envName) {
        if (isBlank(value)) {
            throw new IllegalStateException(envName + " é obrigatório quando PLUGGY_ENABLED=true");
        }
    }
}
