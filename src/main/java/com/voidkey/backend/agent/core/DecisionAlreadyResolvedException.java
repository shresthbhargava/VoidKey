package com.voidkey.backend.agent.core;

public class DecisionAlreadyResolvedException extends RuntimeException {
    public DecisionAlreadyResolvedException(Long decisionId) {
        super("Feedback was already recorded for agent decision " + decisionId);
    }
}
