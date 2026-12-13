package com.voidkey.backend.form;

import java.util.Map;

/** A submission that doesn't fit the form. Carries one message per offending question id. */
public class InvalidSubmissionException extends RuntimeException {

    private final Map<String, String> errors;

    public InvalidSubmissionException(Map<String, String> errors) {
        super("Invalid submission: " + errors);
        this.errors = Map.copyOf(errors);
    }

    public Map<String, String> getErrors() {
        return errors;
    }
}
