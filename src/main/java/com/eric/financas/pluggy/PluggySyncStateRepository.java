package com.eric.financas.pluggy;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface PluggySyncStateRepository extends JpaRepository<PluggySyncState, UUID> {
}
