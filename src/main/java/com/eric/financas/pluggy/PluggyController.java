package com.eric.financas.pluggy;

import com.eric.financas.common.security.AuthenticatedUser;
import com.eric.financas.pluggy.dto.PluggyStatus;
import com.eric.financas.pluggy.dto.SyncResult;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Pluggy")
@RestController
@RequestMapping("/api/v1/pluggy")
@RequiredArgsConstructor
public class PluggyController {

    private final PluggySyncService service;
    private final PluggyProperties props;

    /** available=false esconde o card na tela (integração desligada ou usuário que não é o dono da conexão). */
    @GetMapping("/status")
    public PluggyStatus status(@AuthenticationPrincipal AuthenticatedUser user) {
        return isOwner(user) ? service.status(user.id()) : PluggyStatus.unavailable();
    }

    @PostMapping("/sync")
    public SyncResult sync(@AuthenticationPrincipal AuthenticatedUser user) {
        if (!isOwner(user)) {
            throw new AccessDeniedException("Integração indisponível para este usuário");
        }
        return service.sync(user.id());
    }

    private boolean isOwner(AuthenticatedUser user) {
        return props.enabled() && user.email() != null && props.userEmail().equalsIgnoreCase(user.email().trim());
    }
}
