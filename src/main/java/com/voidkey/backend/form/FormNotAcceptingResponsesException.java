package com.voidkey.backend.form;

public class FormNotAcceptingResponsesException extends RuntimeException {
    public FormNotAcceptingResponsesException(Long formId) {
        super("Form " + formId + " is not accepting responses");
    }
}
