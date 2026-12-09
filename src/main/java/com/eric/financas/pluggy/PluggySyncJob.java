package com.eric.financas.pluggy;

import com.eric.financas.user.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Sincronização agendada (2x por dia por padrão). Só existe com PLUGGY_ENABLED=true. */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.pluggy", name = "enabled", havingValue = "true")
public class PluggySyncJob {

    private final PluggySyncService sync;
    private final PluggyProperties props;
    private final UserRepository users;

    @Scheduled(cron = "${app.pluggy.sync-cron}", zone = "America/Sao_Paulo")
    public void run() {
        users.findByEmail(props.userEmail()).ifPresentOrElse(user -> {
            try {
                var result = sync.sync(user.getId());
                log.info("Sincronização Pluggy agendada: {}", result.message());
            } catch (RuntimeException e) {
                // Falha aqui nunca derruba o app; o estado fica gravado e aparece na tela
                log.warn("Sincronização Pluggy agendada falhou: {}", e.getMessage());
            }
        }, () -> log.warn("PLUGGY_USER_EMAIL não corresponde a nenhum usuário do app; nada foi sincronizado"));
    }
}
