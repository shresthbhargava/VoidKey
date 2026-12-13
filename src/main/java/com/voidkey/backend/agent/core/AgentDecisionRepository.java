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

    List<AgentDecisionEntity> findByFormIdAndStatusOrderByIdAsc(Long formId, AgentDecisionStatus status);

    Optional<AgentDecisionEntity> findByIdAndFormId(Long id, Long formId);

    /**
     * Inserts a PENDING decision unless an identical PENDING one already exists.
     * Backed by the partial unique index uq_agent_decisions_pending, so two concurrent
     * analyses cannot both insert it. A plain save() would throw on the conflict and, in
     * Postgres, abort the whole transaction; ON CONFLICT DO NOTHING just skips the row.
     */
    @Modifying
    @Query(value = """
            INSERT INTO agent_decisions (form_id, action_type, targets_json, raw_score, adjusted_score, status, created_at)
            VALUES (:formId, :actionType, CAST(:targetsJson AS jsonb), :rawScore, :adjustedScore, 'PENDING', :createdAt)
            ON CONFLICT DO NOTHING
            """, nativeQuery = true)
    int insertPendingIfAbsent(@Param("formId") Long formId,
                              @Param("actionType") String actionType,
                              @Param("targetsJson") String targetsJson,
                              @Param("rawScore") double rawScore,
                              @Param("adjustedScore") double adjustedScore,
                              @Param("createdAt") Instant createdAt);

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
