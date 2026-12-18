package com.voidkey.backend.form;

/** A question the owner tried to save is not valid (for example, a choice question with no options). */
public class InvalidQuestionException extends RuntimeException {
    public InvalidQuestionException(String message) {
        super(message);
    }
}
