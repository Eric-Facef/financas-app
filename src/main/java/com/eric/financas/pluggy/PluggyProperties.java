package com.eric.financas.pluggy;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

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
        /**
         * CPF(s) cujos Pix viram transferência para a poupança. Opcional. Pode ter mais de um, separados por vírgula
         * (ex.: o seu e o do titular da poupança, quando ela está no nome de outra pessoa).
         */
        String transferCpf,
        /**
         * Conta(s) da outra ponta cujos Pix viram transferência para a poupança (número da conta, sem agência;
         * traço e zeros à esquerda não importam). Serve quando o CPF não basta: poupança no nome de outra pessoa,
         * que também tem outra conta com o mesmo CPF. Opcional; vários, separados por vírgula.
         */
        String transferAccount,
        String syncCron
) {

    public PluggyProperties {
        baseUrl = isBlank(baseUrl) ? "https://api.pluggy.ai" : baseUrl.trim().replaceAll("/+$", "");
        userEmail = userEmail == null ? "" : userEmail.trim().toLowerCase(Locale.ROOT);
        checkingAccountName = isBlank(checkingAccountName) ? "Santander" : checkingAccountName.trim();
        savingsAccountName = isBlank(savingsAccountName) ? "Poupança BB" : savingsAccountName.trim();
        cutoffDate = cutoffDate == null ? "" : cutoffDate.trim();
        transferCpf = normalizeCpfs(transferCpf);
        transferAccount = normalizeAccounts(transferAccount);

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

    /** CPFs de transferência, só dígitos. */
    public List<String> transferCpfs() {
        return transferCpf.isEmpty() ? List.of() : Arrays.asList(transferCpf.split(","));
    }

    /** O CPF/CNPJ da outra ponta de um Pix é um dos configurados em PLUGGY_TRANSFER_CPF? */
    public boolean isTransferCpf(String document) {
        return document != null && !document.isEmpty() && transferCpfs().contains(document);
    }

    /** Contas de transferência, só dígitos e sem zeros à esquerda. */
    public List<String> transferAccounts() {
        return transferAccount.isEmpty() ? List.of() : Arrays.asList(transferAccount.split(","));
    }

    /**
     * A outra ponta de um Pix é a poupança? Se só há CPF configurado, basta o CPF; se só há conta, basta a conta;
     * se há os dois, precisa casar com os dois. Sem nada configurado, nunca.
     */
    public boolean isTransferCounterpart(String document, String account) {
        boolean byCpf = !transferCpf.isEmpty();
        boolean byAccount = !transferAccount.isEmpty();
        if (!byCpf && !byAccount) {
            return false;
        }
        if (byCpf && !isTransferCpf(document)) {
            return false;
        }
        return !byAccount || (account != null && transferAccounts().contains(account));
    }

    private static String normalizeAccounts(String raw) {
        if (raw == null) {
            return "";
        }
        return Arrays.stream(raw.split("[,;\\s]+"))
                .map(x -> x.replaceAll("\\D", "").replaceFirst("^0+", ""))
                .filter(x -> !x.isEmpty())
                .distinct()
                .collect(Collectors.joining(","));
    }

    private static String normalizeCpfs(String raw) {
        if (raw == null) {
            return "";
        }
        return Arrays.stream(raw.split("[,;\\s]+"))
                .map(x -> x.replaceAll("\\D", ""))
                .filter(x -> !x.isEmpty())
                .distinct()
                .collect(Collectors.joining(","));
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
