package com.voidkey.backend.agent.core;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface AgentActionWeightRepository
        extends JpaRepository<AgentActionWeightEntity, AgentActionWeightEntity.Key> {

    List<AgentActionWeightEntity> findByFormId(Long formId);

    /**
     * Applies one accept/reject to a form's weight in a single statement.
     *
     * A read-modify-write in Java (find, multiply, save) loses updates: two concurrent
     * feedback calls both read 0.5 and both write 0.55. Here Postgres takes the row lock
     * and computes from the current value, so concurrent calls serialise correctly, and
     * ON CONFLICT covers the "no row yet" case without a check-then-insert race.
     */
    @Modifying
    @Query(value = """
            INSERT INTO agent_form_action_weights (form_id, action_type, weight, updated_at)
            VALUES (:formId, :actionType, LEAST(:max, GREATEST(:min, :defaultWeight * :multiplier)), now())
            ON CONFLICT (form_id, action_type) DO UPDATE
            SET weight = LEAST(:max, GREATEST(:min, agent_form_action_weights.weight * :multiplier)),
                updated_at = now()
            """, nativeQuery = true)
    void applyFeedback(@Param("formId") Long formId,
                       @Param("actionType") String actionType,
                       @Param("multiplier") double multiplier,
                       @Param("defaultWeight") double defaultWeight,
                       @Param("min") double min,
                       @Param("max") double max);
}
