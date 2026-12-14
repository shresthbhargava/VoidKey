package com.voidkey.backend.agent.core;

public class DecisionNotFoundException extends RuntimeException {
    public DecisionNotFoundException(Long decisionId) {
        super("Agent decision not found for this form: " + decisionId);
    }
}
