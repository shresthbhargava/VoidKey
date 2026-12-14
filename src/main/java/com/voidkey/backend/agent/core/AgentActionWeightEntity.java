package com.voidkey.backend.agent.core;

import jakarta.persistence.*;
import lombok.*;

import java.io.Serializable;
import java.time.Instant;

/** One learned confidence weight per (form, action type). Written only via an atomic upsert. */
@Entity
@Table(name = "agent_form_action_weights")
@IdClass(AgentActionWeightEntity.Key.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AgentActionWeightEntity {

    @Id
    @Column(name = "form_id")
    private Long formId;

    @Id
    @Enumerated(EnumType.STRING)
    @Column(name = "action_type")
    private AgentActionType actionType;

    private double weight;

    @Column(name = "updated_at")
    private Instant updatedAt;

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @EqualsAndHashCode
    public static class Key implements Serializable {
        private Long formId;
        private AgentActionType actionType;
    }
}
