package com.voidkey.backend.agent.core;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface AgentDecisionRepository extends JpaRepository<AgentDecisionEntity, Long> {

    List<AgentDecisionEntity> findByFormId(Long formId);

    Optional<AgentDecisionEntity> findByIdAndFormId(Long id, Long formId);

    /**
     * Resolves a decision only if it belongs to this form and is still PENDING.
     * Returns 0 when it doesn't, so feedback can't be applied twice (two concurrent
     * calls both pass a Java-side status check; only one of them wins this UPDATE).
     */
    @Modifying(clearAutomatically = true)
    @Query("""
            UPDATE AgentDecisionEntity d
            SET d.status = :status, d.resolvedAt = :resolvedAt
            WHERE d.id = :id AND d.formId = :formId
              AND d.status = com.voidkey.backend.agent.core.AgentDecisionStatus.PENDING
            """)
    int resolveIfPending(@Param("id") Long id,
                         @Param("formId") Long formId,
                         @Param("status") AgentDecisionStatus status,
                         @Param("resolvedAt") Instant resolvedAt);
}
